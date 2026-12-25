package ai.reverse.api;

import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"LLM_ENABLED=false","app.retention.processing-enabled=false"})
@AutoConfigureMockMvc
@org.springframework.test.context.ContextConfiguration(initializers=TestDatabaseGuard.class)
class FoundationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired PasswordEncoder passwords;
    @Autowired ModelQuota modelQuota;
    UUID first, second, project;
    @BeforeEach void seed() {
        if (!"reverse_ai_test".equals(db.queryForObject("select current_database()",String.class)))
            throw new IllegalStateException("Tests require disposable database reverse_ai_test");
        db.update("delete from model_quota");
        db.update("delete from model_provider_state");
        db.update("delete from agent_tasks");db.update("delete from agent_plans");
        db.update("delete from evidence_artifacts");db.update("delete from runtime_regressions");db.update("delete from runtime_attempts");
        if(Boolean.TRUE.equals(db.queryForObject("select to_regclass('chunk_vectors') is not null",Boolean.class)))db.update("delete from chunk_vectors");
        db.update("delete from code_graph_edges"); db.update("delete from code_graph_nodes"); db.update("delete from code_chunks");
        db.update("delete from scan_dispatch_outbox");db.update("delete from tenant_dispatch_state");db.update("delete from security_audit");
        db.update("delete from artifact_write_intents");db.update("delete from retention_workflows");db.update("delete from scan_deletions");
        db.update("delete from scan_index_state");db.update("delete from source_analysis_cache");
        db.update("delete from scan_events"); db.update("delete from findings"); db.update("delete from scan_files"); db.update("delete from scans");
        db.update("delete from scope_grants"); db.update("delete from projects");
        db.update("delete from users"); db.update("delete from tenants");
        first=UUID.randomUUID(); second=UUID.randomUUID(); project=UUID.randomUUID();
        for (UUID tenant : new UUID[]{first,second}) db.update("insert into tenants(id,name) values (?,?)",tenant,"Synthetic tenant");
        db.update("insert into users(id,tenant_id,username,password_hash,role) values (?,?,?,?,'ADMIN')",UUID.randomUUID(),first,"alpha",passwords.encode("test-only-alpha"));
        db.update("insert into users(id,tenant_id,username,password_hash,role) values (?,?,?,?,'READER')",UUID.randomUUID(),second,"beta",passwords.encode("test-only-beta"));
        db.update("insert into projects(id,tenant_id,name,mode,model_data_consent) values (?,?,?,'REPOSITORY','LOCAL_ONLY')",project,first,"Synthetic project");
    }
    @Test void authenticationAndReadiness() throws Exception {
        mvc.perform(get("/api/v1/health/ready")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/projects")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/projects").with(httpBasic("alpha","wrong"))).andExpect(status().isUnauthorized());
    }
    @Test void tenantIsolation() throws Exception {
        mvc.perform(get("/api/v1/projects/"+project).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(project.toString()));
        mvc.perform(get("/api/v1/projects/"+project).with(httpBasic("beta","test-only-beta"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/projects").with(httpBasic("beta","test-only-beta"))).andExpect(content().json("[]"));
    }
    @Test void csrfRoleAndValidation() throws Exception {
        mvc.perform(post("/api/v1/projects").header("Idempotency-Key","test-create").with(httpBasic("alpha","test-only-alpha")).contentType("application/json").content("{\"name\":\"New\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/projects").header("Idempotency-Key","test-create").with(csrf()).with(httpBasic("beta","test-only-beta")).contentType("application/json").content("{\"name\":\"New\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/projects").header("Idempotency-Key","test-create").with(csrf()).with(httpBasic("alpha","test-only-alpha")).contentType("application/json").content("{\"name\":\" \"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/projects").header("Idempotency-Key","test-create").with(csrf()).with(httpBasic("alpha","test-only-alpha")).contentType("application/json").content("{\"name\":\"New\"}")).andExpect(status().isCreated());
    }
    @Test void compositeForeignKeyRejectsCrossTenantScope() {
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> db.update("insert into scope_grants(id,tenant_id,project_id,proof_reference,state,expires_at) values (?,?,?,'synthetic','REQUESTED',now()+interval '1 hour')",UUID.randomUUID(),second,project));
    }
    @Test void realSessionCsrfAndIdempotency() throws Exception {
        var session=mvc.perform(get("/api/v1/session").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk()).andReturn();
        var json=new com.fasterxml.jackson.databind.ObjectMapper().readTree(session.getResponse().getContentAsString());
        String token=json.at("/csrf/token").asText(), header=json.at("/csrf/headerName").asText();
        var httpSession=(org.springframework.mock.web.MockHttpSession)session.getRequest().getSession(false);
        assertNotNull(httpSession);
        var created=mvc.perform(post("/api/v1/projects").session(httpSession).header(header,token).header("Idempotency-Key","replay")
            .with(httpBasic("alpha","test-only-alpha")).contentType("application/json").content("{\"name\":\"Replay\"}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/v1/projects").session(httpSession).header(header,token).header("Idempotency-Key","replay")
            .with(httpBasic("alpha","test-only-alpha")).contentType("application/json").content("{\"name\":\"Replay\"}"))
            .andExpect(status().isCreated()).andExpect(content().json(created));
        mvc.perform(post("/api/v1/projects").with(csrf()).header("Idempotency-Key","replay").with(httpBasic("alpha","test-only-alpha"))
            .contentType("application/json").content("{\"name\":\"Different\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REQUEST_REJECTED"));
        mvc.perform(get("/api/v1/projects?limit=101").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/projects?limit=1&cursor="+project).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk());
    }
    @Test void operatorBootstrapIsOneTimeAndPasswordIsHashed() {
        db.update("delete from users");
        var env=new org.springframework.mock.env.MockEnvironment().withProperty("APP_BOOTSTRAP_USERNAME","local-operator")
            .withProperty("APP_BOOTSTRAP_PASSWORD",UUID.randomUUID().toString());
        var bootstrap=new Bootstrap(env,db,passwords,new org.springframework.jdbc.support.JdbcTransactionManager(db.getDataSource()));
        bootstrap.run(null); bootstrap.run(null);
        assertEquals(1,db.queryForObject("select count(*) from users",Integer.class));
        assertTrue(passwords.matches(env.getProperty("APP_BOOTSTRAP_PASSWORD"),db.queryForObject("select password_hash from users",String.class)));
    }
    @Test void atomicQuotaAndProviderDisabledAreFailClosed() throws Exception {
        var executor=java.util.concurrent.Executors.newFixedThreadPool(8);
        try {
            var futures=new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
            for(int i=0;i<10;i++)futures.add(executor.submit(()->modelQuota.reserve("gemini",100,3,3,10000)));
            int accepted=0;for(var future:futures)if(future.get())accepted++;
            assertEquals(3,accepted);
            assertFalse(modelQuota.reserve("unknown",100,3,3,10000));
            assertFalse(modelQuota.reserve("groq",100,0,3,10000));
            modelQuota.failed("groq","PROVIDER_HTTP_429");
            assertFalse(modelQuota.reserve("groq",100,100,100,10000));
        } finally {executor.shutdownNow();}
        mvc.perform(post("/api/v1/models/diagnostic").with(csrf()).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isServiceUnavailable());
        mvc.perform(get("/api/v1/models/status").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
    }
}

