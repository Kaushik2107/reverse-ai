package ai.reverse.api;
import io.temporal.client.*;
import io.temporal.serviceclient.*;
import io.temporal.worker.*;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name="app.temporal.enabled",havingValue="true")
class TemporalRuntime {
    @Bean(destroyMethod="shutdown") WorkflowServiceStubs service(@Value("${TEMPORAL_ADDRESS:localhost:7233}") String address) {
        return WorkflowServiceStubs.newServiceStubs(WorkflowServiceStubsOptions.newBuilder().setTarget(address).build());
    }
    @Bean WorkflowClient client(WorkflowServiceStubs service) { return WorkflowClient.newInstance(service); }
    @Bean(destroyMethod="shutdown") WorkerFactory workers(WorkflowClient client,StaticScanActivities activities,AgentActivities agents,RuntimeActivities runtime,WebActivities web,QaActivities qa) {
        var factory=WorkerFactory.newInstance(client);
        var worker=factory.newWorker("reverse-ai-static-v1",WorkerOptions.newBuilder().setMaxConcurrentActivityExecutionSize(2).build());
        worker.registerWorkflowImplementationTypes(ScanWorkflow.Implementation.class);
        worker.registerWorkflowImplementationTypes(AgentWorkflow.Implementation.class);
        worker.registerWorkflowImplementationTypes(RuntimeScanWorkflow.Implementation.class);
        worker.registerWorkflowImplementationTypes(WebScanWorkflow.Implementation.class);
        worker.registerWorkflowImplementationTypes(QaScanWorkflow.Implementation.class);
        worker.registerActivitiesImplementations(activities,agents);
        var sandbox=factory.newWorker("reverse-ai-runtime-v1",WorkerOptions.newBuilder().setMaxConcurrentActivityExecutionSize(1).build());
        sandbox.registerActivitiesImplementations(runtime,web,qa);factory.start(); return factory;
    }
    @Bean Reconcile reconcile(WorkflowClient client,JdbcTemplate db,@Value("${app.dispatch.max-active:4}")int maxActive) { return new Reconcile(client,db,maxActive); }
    static class Reconcile {
        private final WorkflowClient client; private final JdbcTemplate db;private final ScanDispatch dispatch;
        Reconcile(WorkflowClient client,JdbcTemplate db) {this(client,db,4);}
        Reconcile(WorkflowClient client,JdbcTemplate db,int maxActive) {this.client=client;this.db=db;dispatch=new ScanDispatch(db,maxActive);}
        private void expireDeadlines(){
            var tx=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.support.JdbcTransactionManager(db.getDataSource()));
            var expired=tx.execute(transaction->{
                var rows=db.queryForList("with due as(select id from scans where deadline_at<=now() and status not in ('CANCEL_REQUESTED','CANCELLED','COMPLETED','PARTIAL','FAILED') order by deadline_at,id for update skip locked limit 100) update scans s set status='CANCEL_REQUESTED',error_code='DEADLINE_EXCEEDED' from due where s.id=due.id returning s.id,s.tenant_id");
                for(var row:rows)db.update("insert into security_audit(tenant_id,actor_hash,action,resource_id,metadata) values (?,?,'SCAN_DEADLINE',?,'{\"reason\":\"DEADLINE_EXCEEDED\"}')",row.get("tenant_id"),FixtureSandbox.hash(row.get("tenant_id")+":deadline-reconciler"),row.get("id"));
                return rows;
            });
            for(var row:expired)try{client.newUntypedWorkflowStub("scan-"+row.get("id")).signal("cancel");}catch(RuntimeException retryLater){/* persisted cancellation is authoritative */}
        }
        private void startScan(UUID id){
            String profile=db.queryForObject("select configuration->>'profile' from scans where id=?",String.class,id);
            var options=WorkflowOptions.newBuilder().setWorkflowId("scan-"+id).setWorkflowIdReusePolicy(io.temporal.api.enums.v1.WorkflowIdReusePolicy.WORKFLOW_ID_REUSE_POLICY_REJECT_DUPLICATE).setTaskQueue("reverse-ai-static-v1").build();
            if("TRUSTED_QA".equals(profile)){var flow=client.newWorkflowStub(QaScanWorkflow.class,options);WorkflowClient.start(flow::run,id.toString());}
            else if("TRUSTED_WEB".equals(profile)){var flow=client.newWorkflowStub(WebScanWorkflow.class,options);WorkflowClient.start(flow::run,id.toString());}
            else if("TRUSTED_FIXTURE".equals(profile)){var flow=client.newWorkflowStub(RuntimeScanWorkflow.class,options);WorkflowClient.start(flow::run,id.toString());}
            else{var flow=client.newWorkflowStub(ScanWorkflow.class,options);WorkflowClient.start(flow::run,id.toString());}
        }
        @Scheduled(fixedDelay=5000) public void starts() {
            expireDeadlines();dispatch.reconcileIntents();
            for(int batch=0;batch<20;batch++){
                UUID id=dispatch.claim();if(id==null)break;
                try{startScan(id);dispatch.sent(id);}
                catch(WorkflowExecutionAlreadyStarted duplicate){dispatch.sent(id);}
                catch(RuntimeException unavailable){dispatch.retry(id);break;}
            }
            for(UUID id:db.query("select id from agent_plans where execution_status in ('QUEUED','CANCEL_REQUESTED') order by created_at limit 20",(rs,n)->rs.getObject(1,UUID.class))) {
                try {
                    var flow=client.newWorkflowStub(AgentWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("plan-"+id).setWorkflowIdReusePolicy(io.temporal.api.enums.v1.WorkflowIdReusePolicy.WORKFLOW_ID_REUSE_POLICY_REJECT_DUPLICATE).setTaskQueue("reverse-ai-static-v1").build());
                    WorkflowClient.start(flow::execute,id.toString());
                }catch(WorkflowExecutionAlreadyStarted duplicate){ }
                catch(RuntimeException unavailable){return;}
            }
        }
    }
}
