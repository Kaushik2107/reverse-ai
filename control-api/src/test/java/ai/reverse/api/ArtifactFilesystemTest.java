package ai.reverse.api;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ArtifactFilesystemTest extends FoundationTest {
    static final Path ROOT;
    static{try{ROOT=Files.createTempDirectory("reverse-artifact-store-");}catch(Exception failed){throw new ExceptionInInitializerError(failed);}}
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry){registry.add("app.artifacts.mode",()->"FILESYSTEM");registry.add("app.artifacts.root",ROOT::toString);registry.add("app.retention.processing-enabled",()->false);}
    @Autowired ArtifactRepository artifacts;
    @Autowired RetentionService retention;
    @Autowired SecurityAudit audit;
    @Autowired PlatformTransactionManager manager;
    @Autowired ObjectProvider<io.temporal.client.WorkflowClient> temporal;
    @Test void rolledBackMetadataKeepsItsWriteJournalAndDeletionCannotLieAboutChangedStorage(){
        UUID scan=scan();var artifact=new AtomicReference<UUID>();
        new TransactionTemplate(manager).executeWithoutResult(transaction->{artifact.set(artifacts.save(first,scan,"application/json","{\"observed\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));transaction.setRollbackOnly();});
        assertEquals(0,db.queryForObject("select count(*) from evidence_artifacts where scan_id=?",Integer.class,scan));
        assertEquals("PENDING",db.queryForObject("select state from artifact_write_intents where artifact_id=?",String.class,artifact.get()));
        Path file=ROOT.resolve(first.toString()).resolve(scan.toString()).resolve(artifact.get()+".bin");assertTrue(Files.isRegularFile(file));
        db.update("update scans set status='COMPLETED' where id=?",scan);var job=retention.request(first,scan,"synthetic-admin");
        assertTrue(Files.exists(file));assertEquals("PENDING",job.get("state"));
        var other=new ArtifactRepository(db,"FILESYSTEM",ROOT.resolve("another-root").toString(),manager);
        new RetentionService(db,new ObjectMapper(),other,audit,manager,temporal,false).processPending();
        assertEquals("ARTIFACT_STORAGE_CHANGED",db.queryForObject("select error_code from scan_deletions where id=?",String.class,job.get("id")));assertTrue(Files.exists(file));
        retention.processPending();assertFalse(Files.exists(file));
        assertEquals("COMPLETED",db.queryForObject("select state from scan_deletions where id=?",String.class,job.get("id")));
        assertEquals(0,db.queryForObject("select count(*) from artifact_write_intents where scan_id=?",Integer.class,scan));
        assertEquals(job.get("id"),retention.request(first,scan,"synthetic-admin").get("id"));
    }
    @Test void filesystemReadsKeepTenantAndIntegrityChecks()throws Exception {
        UUID scan=scan();UUID id=artifacts.save(first,scan,"application/json","{\"observed\":1}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(get("/api/v1/scans/"+scan+"/artifacts/"+id).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk()).andExpect(jsonPath("$.observed").value(1));
        mvc.perform(get("/api/v1/scans/"+scan+"/artifacts/"+id).with(httpBasic("beta","test-only-beta"))).andExpect(status().isNotFound());
        Path file=ROOT.resolve(first.toString()).resolve(scan.toString()).resolve(id+".bin");Files.writeString(file,"{\"observed\":2}");
        mvc.perform(get("/api/v1/scans/"+scan+"/artifacts/"+id).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isInternalServerError());
        Files.writeString(file,"{\"observed\":1}");
        Path backup=Files.createTempFile("reverse-artifact-backup-",".bin");
        try{
            Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING);Files.delete(file);
            mvc.perform(get("/api/v1/scans/"+scan+"/artifacts/"+id).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isInternalServerError());
            Files.copy(backup,file);
            mvc.perform(get("/api/v1/scans/"+scan+"/artifacts/"+id).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk()).andExpect(jsonPath("$.observed").value(1));
        }finally{Files.deleteIfExists(backup);}
    }
    @Test void actualSymlinkOrWindowsJunctionCannotRedirectArtifactWrites()throws Exception {
        UUID scan=scan();Path outside=Files.createTempDirectory("reverse-link-negative-");Path link=ROOT.resolve(first.toString());
        try{
            if(System.getProperty("os.name").startsWith("Windows")){
                var process=new ProcessBuilder("cmd.exe","/c","mklink","/J",link.toString(),outside.toString()).redirectErrorStream(true).start();
                assertTrue(process.waitFor(10,java.util.concurrent.TimeUnit.SECONDS));assertEquals(0,process.exitValue(),new String(process.getInputStream().readAllBytes()));
            }else Files.createSymbolicLink(link,outside);
            assertThrows(IllegalStateException.class,()->artifacts.save(first,scan,"application/json","{}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            try(var children=Files.list(outside)){assertEquals(0,children.count());}
        }finally{Files.deleteIfExists(link);Files.deleteIfExists(outside);}
    }
    private UUID scan(){UUID grant=UUID.randomUUID(),scan=UUID.randomUUID();db.update("insert into scope_grants(id,tenant_id,project_id,proof_reference,state,expires_at,fixture,commit_sha) values (?,?,?,'OWNED_ARTIFACT','APPROVED',now()+interval '1 hour','fixture',?)",grant,first,project,"a".repeat(40));db.update("insert into scans(id,tenant_id,project_id,scope_grant_id,idempotency_key,status) values (?,?,?,?,?,'EXECUTING')",scan,first,project,grant,scan.toString());return scan;}
}
