package ai.reverse.api;

import java.nio.file.*;
import java.util.*;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.*;

class IndexRecoveryTest extends FoundationTest {
    static final Path ROOT;
    static{try{ROOT=Files.createTempDirectory("reverse-index-recovery-");}catch(Exception failed){throw new ExceptionInInitializerError(failed);}}
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry){registry.add("app.fixture-root",ROOT::toString);}
    @Autowired StaticScanActivities activity;
    @Autowired SourceParsers parsers;
    @Test void changedFrozenSourcePolicyCannotStartIndexing()throws Exception {
        Path source=Files.createDirectories(ROOT.resolve("config"));String commit;
        try(var git=Git.init().setDirectory(source.toFile()).call()){
            Files.writeString(source.resolve("Value.java"),"class Value {int value(){return 1;}}");git.add().addFilepattern(".").call();commit=git.commit().setMessage("Owned policy fixture").setAuthor("Fixture","fixture@example.invalid").call().name();
        }
        UUID grant=UUID.randomUUID(),scan=UUID.randomUUID();var configuration=new HashMap<String,Object>(parsers.configuration());configuration.put("sourceFileLimit",50001);
        db.update("insert into scope_grants(id,tenant_id,project_id,proof_reference,state,expires_at,fixture,commit_sha) values (?,?,?,'OWNED_POLICY','APPROVED',now()+interval '1 hour','config',?)",grant,first,project,commit);
        db.update("insert into scans(id,tenant_id,project_id,scope_grant_id,idempotency_key,status,configuration) values (?,?,?,?,?,'QUEUED',?::jsonb)",scan,first,project,grant,scan.toString(),new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(configuration));
        assertThrows(io.temporal.failure.ApplicationFailure.class,()->activity.inspect(scan.toString()));
        assertEquals("SOURCE_ANALYZER_CHANGED",db.queryForObject("select error_code from scans where id=?",String.class,scan));
        assertEquals(0,db.queryForObject("select count(*) from scan_files where scan_id=?",Integer.class,scan));
    }
    @Test void committedBatchSurvivesARealDatabaseFailureAndResumesWithoutDuplicateEvidence()throws Exception {
        Path source=Files.createDirectories(ROOT.resolve("recovery"));String commit;
        try(var git=Git.init().setDirectory(source.toFile()).call()){
            for(int index=0;index<500;index++)Files.writeString(source.resolve(String.format("C%04d.java",index)),"class C"+index+" {int value(){return 1;}}");
            git.add().addFilepattern(".").call();commit=git.commit().setMessage("Owned recovery fixture").setAuthor("Fixture","fixture@example.invalid").call().name();
        }
        UUID grant=UUID.randomUUID(),scan=UUID.randomUUID();
        db.update("insert into scope_grants(id,tenant_id,project_id,proof_reference,state,expires_at,fixture,commit_sha) values (?,?,?,'OWNED_RECOVERY','APPROVED',now()+interval '1 hour','recovery',?)",grant,first,project,commit);
        db.update("insert into scans(id,tenant_id,project_id,scope_grant_id,idempotency_key,status) values (?,?,?,?,?,'QUEUED')",scan,first,project,grant,scan.toString());
        db.execute("create function test_index_failure() returns trigger language plpgsql as $$begin if new.path='C0200.java' then raise exception 'synthetic storage interruption' using errcode='40001'; end if; return new; end$$");
        db.execute("create trigger synthetic_index_failure before insert on scan_files for each row execute function test_index_failure()");
        try{
            assertThrows(io.temporal.failure.ApplicationFailure.class,()->activity.inspect(scan.toString()));
            assertEquals(200,db.queryForObject("select persisted_files from scan_index_state where scan_id=?",Integer.class,scan));
            assertEquals(200,db.queryForObject("select count(*) from scan_files where scan_id=?",Integer.class,scan));
            assertNull(db.queryForObject("select manifest_hash from scans where id=?",String.class,scan));
        }finally{db.execute("drop trigger synthetic_index_failure on scan_files");db.execute("drop function test_index_failure()");}
        activity.inspect(scan.toString());activity.finish(scan.toString(),"COMPLETED");
        assertEquals(500,db.queryForObject("select count(*) from scan_files where scan_id=?",Integer.class,scan));
        assertEquals(500,db.queryForObject("select reused_files from scan_index_state where scan_id=?",Integer.class,scan));
        assertEquals(0,db.queryForObject("select analyzed_files from scan_index_state where scan_id=?",Integer.class,scan));
        assertEquals(500,db.queryForObject("select count(*) from code_chunks where scan_id=?",Integer.class,scan));
        assertEquals("COMPLETED",db.queryForObject("select status from scans where id=?",String.class,scan));
        assertNull(db.queryForObject("select error_code from scans where id=?",String.class,scan));
    }
}
