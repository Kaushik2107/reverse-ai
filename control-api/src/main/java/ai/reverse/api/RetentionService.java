package ai.reverse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.scheduling.annotation.Scheduled;

/** Explicit terminal-snapshot purge; storage/history cleanup remains durably pending until verified. */
@Component
class RetentionService {
    private final JdbcTemplate db;private final ObjectMapper json;private final ArtifactRepository artifacts;private final SecurityAudit audit;private final TransactionTemplate tx;private final ObjectProvider<io.temporal.client.WorkflowClient> temporal;private final boolean processing;
    RetentionService(JdbcTemplate db,ObjectMapper json,ArtifactRepository artifacts,SecurityAudit audit,org.springframework.transaction.PlatformTransactionManager manager,ObjectProvider<io.temporal.client.WorkflowClient> temporal,@Value("${app.retention.processing-enabled:true}")boolean processing){this.db=db;this.json=json;this.artifacts=artifacts;this.audit=audit;this.temporal=temporal;this.processing=processing;tx=new TransactionTemplate(manager);}
    private String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception failed){throw new IllegalStateException("RETENTION_ENCODING");}}
    Map<String,Object> request(UUID tenant,UUID scan,String actor){return tx.execute(transaction->{
        var previous=db.queryForList("select id,state,error_code from scan_deletions where tenant_id=? and scan_id=?",tenant,scan);if(!previous.isEmpty())return previous.getFirst();
        var rows=db.queryForList("select status,project_id,idempotency_key from scans where tenant_id=? and id=? for update",tenant,scan);
        if(rows.isEmpty())throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        if(!Set.of("COMPLETED","PARTIAL","FAILED","CANCELLED").contains(rows.getFirst().get("status")))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT);
        if(db.queryForObject("select count(*) from agent_plans where tenant_id=? and scan_id=? and execution_status in ('QUEUED','RUNNING','CANCEL_REQUESTED')",Integer.class,tenant,scan)>0)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT);
        var stores=new TreeSet<String>(db.queryForList("select storage_id from evidence_artifacts where tenant_id=? and scan_id=? union select storage_id from artifact_write_intents where tenant_id=? and scan_id=?",String.class,tenant,scan,tenant,scan));
        // An unacknowledged dispatch may already have started or closed in Temporal.
        boolean scanWorkflow=db.queryForObject("select count(*) from scan_dispatch_outbox where tenant_id=? and scan_id=?",Integer.class,tenant,scan)>0;
        UUID id=UUID.nameUUIDFromBytes((tenant+":"+scan+":retention").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        db.update("insert into scan_deletions(id,tenant_id,scan_id,storage_ids,project_id,request_key_hash) values (?,?,?,?::jsonb,?,?)",id,tenant,scan,encode(stores),rows.getFirst().get("project_id"),FixtureSandbox.hash((String)rows.getFirst().get("idempotency_key")));
        if(scanWorkflow)db.update("insert into retention_workflows(job_id,workflow_id) values (?,?)",id,"scan-"+scan);
        int planWorkflows=db.update("insert into retention_workflows(job_id,workflow_id) select ?,'plan-'||id::text from agent_plans where tenant_id=? and scan_id=? and execution_status<>'NOT_EXECUTED'",id,tenant,scan);
        audit.record(tenant,actor,"SCAN_DELETE_REQUESTED",scan,Map.of("jobId",id.toString(),"workflowCount",planWorkflows+(scanWorkflow?1:0)));
        db.update("delete from agent_tasks where tenant_id=? and plan_id in(select id from agent_plans where tenant_id=? and scan_id=?)",tenant,tenant,scan);
        db.update("delete from agent_plans where tenant_id=? and scan_id=?",tenant,scan);
        if(Boolean.TRUE.equals(db.queryForObject("select to_regclass('chunk_vectors') is not null",Boolean.class)))db.update("delete from chunk_vectors where tenant_id=? and chunk_id in(select id from code_chunks where tenant_id=? and scan_id=?)",tenant,tenant,scan);
        for(String table:List.of("evidence_artifacts","runtime_regressions","runtime_attempts","code_graph_edges","code_graph_nodes","code_chunks","scan_events","findings","scan_files","scan_dispatch_outbox"))db.update("delete from "+table+" where tenant_id=? and scan_id=?",tenant,scan);
        db.update("update scan_index_state set base_scan_id=null,metrics=(metrics-'deleted'-'changed'-'affected')||'{\"baseScanAvailable\":false,\"dependencyScope\":\"Base snapshot purged; comparative impact evidence removed\"}'::jsonb where tenant_id=? and base_scan_id=?",tenant,scan);
        db.update("delete from scan_index_state where tenant_id=? and scan_id=?",tenant,scan);
        db.update("delete from source_analysis_cache where tenant_id=? and project_id=?",tenant,rows.getFirst().get("project_id"));
        db.update("delete from scans where tenant_id=? and id=?",tenant,scan);
        return Map.of("id",id,"state","PENDING");
    });}
    private void purgeHistory(String id){
        var client=temporal.getIfAvailable();if(client==null)throw new IllegalStateException("TEMPORAL_UNAVAILABLE");
        var stub=client.getWorkflowServiceStubs().blockingStub().withDeadlineAfter(5,TimeUnit.SECONDS);
        var execution=io.temporal.api.common.v1.WorkflowExecution.newBuilder().setWorkflowId(id).build();String namespace=client.getOptions().getNamespace();
        try{
            var description=stub.describeWorkflowExecution(io.temporal.api.workflowservice.v1.DescribeWorkflowExecutionRequest.newBuilder().setNamespace(namespace).setExecution(execution).build());
            var status=description.getWorkflowExecutionInfo().getStatus();
            if(status==io.temporal.api.enums.v1.WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_RUNNING || status==io.temporal.api.enums.v1.WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_UNSPECIFIED)throw new IllegalStateException("TEMPORAL_NOT_CLOSED");
            stub.deleteWorkflowExecution(io.temporal.api.workflowservice.v1.DeleteWorkflowExecutionRequest.newBuilder().setNamespace(namespace).setWorkflowExecution(execution).build());
        }catch(io.grpc.StatusRuntimeException missing){if(missing.getStatus().getCode()!=io.grpc.Status.Code.NOT_FOUND)throw new IllegalStateException("TEMPORAL_DELETE_PENDING");}
    }
    void processPending(){
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
        for(var candidate:db.queryForList("select id from scan_deletions where state='PENDING' order by created_at limit 20")){
          if(System.nanoTime()>deadline)break;
          tx.executeWithoutResult(transaction->{
            var jobs=db.queryForList("select * from scan_deletions where id=? and state='PENDING' for update skip locked",candidate.get("id"));if(jobs.isEmpty())return;var row=jobs.getFirst();UUID id=(UUID)row.get("id"),tenant=(UUID)row.get("tenant_id"),scan=(UUID)row.get("scan_id");
            try{
                var stores=new ArrayList<String>();for(var value:json.readTree(row.get("storage_ids").toString()))stores.add(value.asText());artifacts.deleteFiles(tenant,scan,stores);
                for(String workflow:db.queryForList("select workflow_id from retention_workflows where job_id=? and state='PENDING' order by workflow_id limit 20",String.class,id)){
                    if(System.nanoTime()>deadline)break;purgeHistory(workflow);db.update("update retention_workflows set state='COMPLETED' where job_id=? and workflow_id=?",id,workflow);
                }
                if(db.queryForObject("select count(*) from retention_workflows where job_id=? and state='PENDING'",Integer.class,id)>0){db.update("update scan_deletions set attempts=attempts+1,error_code='TEMPORAL_DELETE_PENDING' where id=?",id);return;}
                db.update("delete from artifact_write_intents where tenant_id=? and scan_id=?",tenant,scan);
                db.update("update scan_deletions set state='COMPLETED',completed_at=now(),error_code=null,attempts=attempts+1 where id=?",id);
                audit.record(tenant,"retention-worker","SCAN_DELETED",scan,Map.of("jobId",id.toString(),"scope","Logical application/database/filesystem/history purge; backups require their own retention policy"));
            }catch(Exception failed){
                String safe=failed.getMessage()!=null&&Set.of("ARTIFACT_STORAGE_CHANGED","ARTIFACT_STORAGE_DELETE_PENDING","TEMPORAL_UNAVAILABLE","TEMPORAL_NOT_CLOSED","TEMPORAL_DELETE_PENDING").contains(failed.getMessage())?failed.getMessage():"RETENTION_CLEANUP_PENDING";
                db.update("update scan_deletions set attempts=attempts+1,error_code=? where id=?",safe,id);
            }
          });
        }
    }
    @Scheduled(fixedDelay=5000) void scheduled(){if(processing)processPending();}
}
