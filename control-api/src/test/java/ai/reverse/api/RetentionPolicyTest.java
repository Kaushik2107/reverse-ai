package ai.reverse.api;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestPropertySource(properties="app.retention.processing-enabled=false")
class RetentionPolicyTest extends FoundationTest {
    @Autowired RetentionService retention;
    @Autowired ArtifactRepository artifacts;
    @Test void terminalPurgeRemovesDerivedRowsAndCacheButKeepsAContentFreeAudit()throws Exception {
        UUID scan=scan(),chunk=UUID.randomUUID(),fileNode=UUID.randomUUID();
        db.update("insert into scan_files(tenant_id,scan_id,path,evidence) values (?,?, 'A.java','{}')",first,scan);
        db.update("insert into code_chunks(id,tenant_id,scan_id,path,symbol,start_line,end_line,content_hash,content,truncated) values (?,?,?,'A.java','value',1,1,?,'value',false)",chunk,first,scan,FixtureSandbox.hash("value"));
        db.update("insert into code_graph_nodes(id,tenant_id,scan_id,kind,label,path) values (?,?,?,'FILE','A.java','A.java')",fileNode,first,scan);
        db.update("insert into source_analysis_cache(tenant_id,project_id,object_id,extension,parser_version,evidence) values (?,?,?,'.java','test-only','{}')",first,project,"a".repeat(40));
        artifacts.save(first,scan,"application/json","{\"owned\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        db.update("update scans set status='COMPLETED' where id=?",scan);
        mvc.perform(post("/api/v1/scans/"+scan+"/retention").with(httpBasic("beta","test-only-beta")).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/scans/"+scan+"/retention").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isForbidden());
        var job=retention.request(first,scan,"synthetic-admin");
        mvc.perform(get("/api/v1/scans/"+scan).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isNotFound());
        for(String table:List.of("scan_files","code_chunks","code_graph_nodes","evidence_artifacts"))assertEquals(0,db.queryForObject("select count(*) from "+table+" where tenant_id=? and scan_id=?",Integer.class,first,scan));
        assertEquals(0,db.queryForObject("select count(*) from source_analysis_cache where tenant_id=? and project_id=?",Integer.class,first,project));
        retention.processPending();assertEquals("COMPLETED",db.queryForObject("select state from scan_deletions where id=?",String.class,job.get("id")));
        assertEquals(1,db.queryForObject("select count(*) from security_audit where resource_id=? and action='SCAN_DELETED'",Integer.class,scan));
        assertEquals(job.get("id"),retention.request(first,scan,"synthetic-admin").get("id"));
        assertEquals(FixtureSandbox.hash(scan.toString()),db.queryForObject("select request_key_hash from scan_deletions where id=?",String.class,job.get("id")));
    }
    @Test void activeInvestigationsAndUnavailableTemporalHistoryPreventAFalseCompletion(){
        UUID scan=scan(),plan=UUID.randomUUID();db.update("update scans set status='COMPLETED' where id=?",scan);
        db.update("insert into agent_plans(id,tenant_id,scan_id,provider,model,plan,execution_status) values (?,?,?,'test-only','test-only','{}','RUNNING')",plan,first,scan);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->retention.request(first,scan,"synthetic-admin"));
        db.update("update agent_plans set execution_status='COMPLETED' where id=?",plan);
        // Delivery acknowledgement can be lost even after workflow completion.
        db.update("insert into scan_dispatch_outbox(tenant_id,scan_id,state,lease_until) values (?,?,'DISPATCHING',now()-interval '1 second')",first,scan);
        var job=retention.request(first,scan,"synthetic-admin");retention.processPending();
        assertEquals(1,db.queryForObject("select count(*) from retention_workflows where job_id=? and workflow_id=?",Integer.class,job.get("id"),"scan-"+scan));
        assertEquals("PENDING",db.queryForObject("select state from scan_deletions where id=?",String.class,job.get("id")));
        assertEquals("TEMPORAL_UNAVAILABLE",db.queryForObject("select error_code from scan_deletions where id=?",String.class,job.get("id")));
    }
    private UUID scan(){UUID grant=UUID.randomUUID(),scan=UUID.randomUUID();db.update("insert into scope_grants(id,tenant_id,project_id,proof_reference,state,expires_at,fixture,commit_sha) values (?,?,?,'OWNED_RETENTION','APPROVED',now()+interval '1 hour','fixture',?)",grant,first,project,"a".repeat(40));db.update("insert into scans(id,tenant_id,project_id,scope_grant_id,idempotency_key,status) values (?,?,?,?,?,'EXECUTING')",scan,first,project,grant,scan.toString());return scan;}
}
