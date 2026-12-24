package ai.reverse.api;

import java.util.UUID;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ArtifactAccessTest extends FoundationTest {
    @Test void artifactAccessRequiresTenantScanAndIntactContent() throws Exception {
        UUID grant=UUID.randomUUID(),scan=UUID.randomUUID(),artifact=UUID.randomUUID();
        db.update("insert into scope_grants(id,tenant_id,project_id,proof_reference,state,expires_at) values (?,?,?,'EXPLICIT_TEST_ONLY','APPROVED',now()+interval '1 hour')",grant,first,project);
        db.update("insert into scans(id,tenant_id,project_id,scope_grant_id,idempotency_key,status) values (?,?,?,?,?,'COMPLETED')",scan,first,project,grant,"test-only-artifact");
        byte[] bytes="{\"testOnly\":true}".getBytes(StandardCharsets.UTF_8);
        db.update("insert into evidence_artifacts(id,tenant_id,scan_id,mime,content_hash,data) values (?,?,?,'application/json',?,?)",artifact,first,scan,FixtureSandbox.hash(bytes),bytes);
        mvc.perform(get("/api/v1/scans/"+scan+"/artifacts/"+artifact).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk()).andExpect(content().bytes(bytes)).andExpect(header().string("X-Content-Type-Options","nosniff"));
        mvc.perform(get("/api/v1/scans/"+scan+"/artifacts/"+artifact).with(httpBasic("beta","test-only-beta"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/scans/"+UUID.randomUUID()+"/artifacts/"+artifact).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isNotFound());
        db.update("update evidence_artifacts set data=? where id=?","corrupted test-only data".getBytes(StandardCharsets.UTF_8),artifact);
        mvc.perform(get("/api/v1/scans/"+scan+"/artifacts/"+artifact).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isInternalServerError());
    }
}
