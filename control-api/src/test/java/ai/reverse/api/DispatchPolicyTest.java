package ai.reverse.api;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DispatchPolicyTest extends FoundationTest {
    @Test void oversizedRequestIsRejectedBeforeBindingOrCreatingAProject()throws Exception {
        int before=db.queryForObject("select count(*) from projects",Integer.class);
        mvc.perform(post("/api/v1/projects").header("Idempotency-Key","body-bound").with(httpBasic("alpha","test-only-alpha")).with(csrf()).contentType("application/json").content("{\"name\":\""+"x".repeat(20000)+"\"}"))
            .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("REQUEST_TOO_LARGE"));
        assertEquals(before,db.queryForObject("select count(*) from projects",Integer.class));assertEquals(10,db.getQueryTimeout());
    }
    @Test void leastRecentlyServedTenantGetsNextSlotAndExpiredLeaseCanBeReclaimedAtCapacity(){
        UUID a=scan(first,project),another=scan(first,project);UUID secondProject=UUID.randomUUID();
        db.update("insert into projects(id,tenant_id,name,mode,model_data_consent) values (?,?,'Other tenant fixture','REPOSITORY','LOCAL_ONLY')",secondProject,second);
        UUID b=scan(second,secondProject);var dispatcher=new ScanDispatch(db,2);dispatcher.reconcileIntents();
        UUID firstClaim=dispatcher.claim();assertEquals(a,firstClaim);dispatcher.sent(a);
        assertEquals(b,dispatcher.claim());assertNull(dispatcher.claim());
        db.update("update scan_dispatch_outbox set lease_until=now()-interval '1 second' where scan_id=?",b);
        assertEquals(b,dispatcher.claim());dispatcher.sent(b);assertNull(dispatcher.claim());
        db.update("update scans set status='COMPLETED' where id=?",a);assertEquals(another,dispatcher.claim());
        assertEquals(2,db.queryForObject("select attempts from scan_dispatch_outbox where scan_id=?",Integer.class,b));
    }
    @Test void revokeIsTenantScopedCsrfProtectedAndAudited()throws Exception {
        UUID scan=scan(first,project);UUID grant=db.queryForObject("select scope_grant_id from scans where id=?",UUID.class,scan);
        mvc.perform(post("/api/v1/projects/"+project+"/scope-grants/"+grant+"/revoke").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/projects/"+project+"/scope-grants/"+grant+"/revoke").with(httpBasic("beta","test-only-beta")).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/projects/"+project+"/scope-grants/"+grant+"/revoke").with(httpBasic("alpha","test-only-alpha")).with(csrf())).andExpect(status().isOk());
        assertEquals("CANCEL_REQUESTED",db.queryForObject("select status from scans where id=?",String.class,scan));
        assertEquals("REVOKED",db.queryForObject("select state from scope_grants where id=?",String.class,grant));
        mvc.perform(get("/api/v1/audit").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].action").value("SCOPE_REVOKED"));
        mvc.perform(get("/api/v1/audit").with(httpBasic("beta","test-only-beta"))).andExpect(status().isForbidden());
        assertNotEquals("alpha",db.queryForObject("select actor_hash from security_audit where tenant_id=?",String.class,first));
    }
    @Test void cancelledIntentsDoNotWaitForAnActiveGlobalSlot(){
        UUID active=scan(first,project),cancelled=scan(first,project);var dispatcher=new ScanDispatch(db,1);dispatcher.reconcileIntents();assertEquals(active,dispatcher.claim());dispatcher.sent(active);
        db.update("update scans set status='CANCEL_REQUESTED' where id=?",cancelled);assertEquals(cancelled,dispatcher.claim());
    }
    private UUID scan(UUID tenant,UUID project){UUID grant=UUID.randomUUID(),scan=UUID.randomUUID();
        db.update("insert into scope_grants(id,tenant_id,project_id,proof_reference,state,expires_at,fixture,commit_sha) values (?,?,?,'OWNED_DISPATCH','APPROVED',now()+interval '1 hour','fixture',?)",grant,tenant,project,"a".repeat(40));
        db.update("insert into scans(id,tenant_id,project_id,scope_grant_id,idempotency_key,status) values (?,?,?,?,?,'QUEUED')",scan,tenant,project,grant,scan.toString());return scan;}
}
