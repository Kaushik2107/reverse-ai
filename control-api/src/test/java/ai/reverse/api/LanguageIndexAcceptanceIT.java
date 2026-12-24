package ai.reverse.api;

import java.nio.file.*;
import java.util.*;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit real-Docker parser acceptance. Target source is never executed. */
class LanguageIndexAcceptanceIT extends FoundationTest {
    static final Path ROOT;
    static{try{ROOT=Files.createTempDirectory("reverse-language-fixtures-");}catch(Exception failed){throw new ExceptionInInitializerError(failed);}}
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry){
        registry.add("app.fixture-root",ROOT::toString);registry.add("app.languages.enabled",()->true);
        registry.add("app.languages.manifest",()->Objects.requireNonNull(System.getProperty("parser.manifest"),"Supply the built parser manifest explicitly"));
    }
    @Autowired StaticScanActivities activity;
    @Test void actualLanguagesIncrementalDeletionRenameAndImportImpactStayScoped()throws Exception {
        Path directory=Files.createDirectories(ROOT.resolve("languages"));
        try(var git=Git.init().setDirectory(directory.toFile()).call()){
            Files.writeString(directory.resolve("main.ts"),"import {helper} from './helper'; export function crash(): bigint { const key='unit-secret-do-not-retrieve'; return 7n / 0n; }");
            Files.writeString(directory.resolve("helper.ts"),"export function helper(){return 1;}");
            Files.writeString(directory.resolve("script.js"),"export function crashJs(){return 9n % 0n;}");
            Files.writeString(directory.resolve("service.py"),"def charge():\n    return 7 / 0\n");
            String initial=commit(git);UUID firstScan=scan(initial);activity.inspect(firstScan.toString());activity.finish(firstScan.toString(),"COMPLETED");
            assertEquals(3,db.queryForObject("select count(*) from findings where scan_id=?",Integer.class,firstScan));
            assertEquals(4,db.queryForObject("select count(*) from scan_files where scan_id=? and evidence->>'status'='PARSED'",Integer.class,firstScan));
            assertEquals(1,db.queryForObject("select count(*) from code_graph_edges where scan_id=? and kind='DEPENDS_ON'",Integer.class,firstScan));
            assertEquals(0,db.queryForObject("select count(*) from code_chunks where scan_id=? and content like '%unit-secret-do-not-retrieve%'",Integer.class,firstScan));
            Files.writeString(directory.resolve("helper.ts"),"export function helper(){return 2;}");Files.delete(directory.resolve("service.py"));Files.move(directory.resolve("script.js"),directory.resolve("renamed.js"));
            String changed=commit(git);UUID secondScan=scan(changed);activity.inspect(secondScan.toString());activity.finish(secondScan.toString(),"COMPLETED");
            assertEquals(2,db.queryForObject("select reused_files from scan_index_state where scan_id=?",Integer.class,secondScan));
            assertEquals(1,db.queryForObject("select analyzed_files from scan_index_state where scan_id=?",Integer.class,secondScan));
            assertEquals(0,db.queryForObject("select count(*) from code_chunks where scan_id=? and path in ('service.py','script.js')",Integer.class,secondScan));
            String metrics=db.queryForObject("select metrics::text from scan_index_state where scan_id=?",String.class,secondScan);
            assertTrue(metrics.contains("main.ts"));assertTrue(metrics.contains("service.py"));
            assertEquals(0,db.queryForObject("select count(*) from source_analysis_cache where tenant_id=?",Integer.class,second));
            assertEquals(2,db.queryForObject("select count(*) from findings where scan_id=?",Integer.class,secondScan));
            // A clean version has no literal rule findings; source strings resembling code are data.
            Files.writeString(directory.resolve("main.ts"),"export function clean(){return 7n / 1n;}");Files.writeString(directory.resolve("renamed.js"),"export function cleanJs(){return 1 / 0;}");
            UUID clean=scan(commit(git));activity.inspect(clean.toString());activity.finish(clean.toString(),"COMPLETED");
            assertEquals(0,db.queryForObject("select count(*) from findings where scan_id=?",Integer.class,clean));
            assertEquals("COMPLETED",db.queryForObject("select status from scans where id=?",String.class,clean));
        }
    }
    private String commit(Git git)throws Exception{git.add().addFilepattern(".").call();git.add().setUpdate(true).addFilepattern(".").call();return git.commit().setMessage("Owned language snapshot").setAuthor("Fixture","fixture@example.invalid").call().name();}
    private UUID scan(String commit){
        UUID grant=UUID.randomUUID(),scan=UUID.randomUUID();
        db.update("insert into scope_grants(id,tenant_id,project_id,proof_reference,state,expires_at,fixture,commit_sha) values (?,?,?,'OWNED_SYNTHETIC','APPROVED',now()+interval '1 hour','languages',?)",grant,first,project,commit);
        db.update("insert into scans(id,tenant_id,project_id,scope_grant_id,idempotency_key,status) values (?,?,?,?,?,'QUEUED')",scan,first,project,grant,scan.toString());return scan;
    }
}
