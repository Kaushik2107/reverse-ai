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

@SpringBootTest
@AutoConfigureMockMvc
class FoundationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired PasswordEncoder passwords;
    UUID first, second, project;
    @BeforeEach void seed() {
        if (!"reverse_ai_test".equals(db.queryForObject("select current_database()",String.class)))
            throw new IllegalStateException("Tests require disposable database reverse_ai_test");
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
        mvc.perform(post("/api/v1/projects").with(httpBasic("alpha","test-only-alpha")).contentType("application/json").content("{\"name\":\"New\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/projects").with(csrf()).with(httpBasic("beta","test-only-beta")).contentType("application/json").content("{\"name\":\"New\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/projects").with(csrf()).with(httpBasic("alpha","test-only-alpha")).contentType("application/json").content("{\"name\":\" \"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/projects").with(csrf()).with(httpBasic("alpha","test-only-alpha")).contentType("application/json").content("{\"name\":\"New\"}")).andExpect(status().isCreated());
    }
    @Test void compositeForeignKeyRejectsCrossTenantScope() {
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> db.update("insert into scope_grants(id,tenant_id,project_id,proof_reference,state,expires_at) values (?,?,?,'synthetic','REQUESTED',now()+interval '1 hour')",UUID.randomUUID(),second,project));
    }
}
