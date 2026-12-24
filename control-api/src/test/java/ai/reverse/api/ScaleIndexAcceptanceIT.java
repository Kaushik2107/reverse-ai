package ai.reverse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit measured benchmark on the disposable test DB; creates only benign source data. */
class ScaleIndexAcceptanceIT extends FoundationTest {
    static final Path ROOT;
    static{try{ROOT=Files.createTempDirectory("reverse-scale-");}catch(Exception failed){throw new ExceptionInInitializerError(failed);}}
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry){registry.add("app.fixture-root",ROOT::toString);}
    @Autowired StaticScanActivities activity;
    final ObjectMapper json=new ObjectMapper();
    private String path(int index){return "bench/p"+String.format("%03d",index/1000)+"/C"+String.format("%06d",index)+".java";}
    private String source(int index,int count,int value){int next=(index+1)%(count-1);return "package bench.p"+String.format("%03d",index/1000)+"; import bench.p"+String.format("%03d",next/1000)+".C"+String.format("%06d",next)+"; public class C"+String.format("%06d",index)+" { public int value(){return "+value+";} }";}
    @Test void benchmarkFullIncrementalAndFreshReindexHaveIdenticalCurrentEvidence()throws Exception {
        int count=Integer.parseInt(Objects.requireNonNull(System.getProperty("scale.files"),"Supply 1000,10000 or 50000"));
        assertTrue(Set.of(1000,10000,50000).contains(count));Path directory=Files.createDirectories(ROOT.resolve("scale"));var runs=new ArrayList<Map<String,Object>>();
        try(var git=Git.init().setDirectory(directory.toFile()).call()){
            var writes=new TreeMap<String,String>();for(int index=0;index<count;index++)writes.put(path(index),source(index,count,1));
            String initial=commit(directory,null,writes,List.of(),Map.of());runs.add(measure("full",initial,count));
            int changes=count/100;
            writes.clear();for(int index=0;index<changes;index++)writes.put(path(index),source(index,count,2));writes.put("Added.java","class Added { int value(){return 3;} }");
            String changed=commit(directory,initial,writes,List.of(path(count-1)),Map.of(path(count-2),"relocated/"+path(count-2)));var incremental=measure("incremental",changed,count);runs.add(incremental);
            UUID incrementalScan=UUID.fromString((String)incremental.get("scanId"));
            assertEquals(changes+1,((Number)incremental.get("analyzedFiles")).intValue());assertEquals(count-changes-1,((Number)incremental.get("reusedFiles")).intValue());
            assertEquals(0,db.queryForObject("select count(*) from scan_files where scan_id=? and path in (?,?)",Integer.class,incrementalScan,path(count-1),path(count-2)));
            db.update("delete from source_analysis_cache where tenant_id=? and project_id=?",first,project);
            var fresh=measure("fresh-reindex",changed,count);runs.add(fresh);assertEquals(incremental.get("manifestHash"),fresh.get("manifestHash"));
            assertEquals(count,((Number)fresh.get("analyzedFiles")).intValue());assertEquals(0,((Number)fresh.get("reusedFiles")).intValue());
            UUID freshScan=UUID.fromString((String)fresh.get("scanId"));
            assertEquals(0,db.queryForObject("select count(*) from ((select path,evidence from scan_files where scan_id=?) except (select path,evidence from scan_files where scan_id=?)) mismatch",Integer.class,incrementalScan,freshScan));
            Path output=Path.of(Objects.requireNonNull(System.getProperty("scale.output")));Files.createDirectories(output.getParent());
            var report=new LinkedHashMap<String,Object>(Map.of("files",count,"runs",runs,"peakProcessRssBytes",peakRss(),"rssScope","Lifetime high-water RSS of this benchmark JVM; not an isolated per-run peak","maxHeapBytes",Runtime.getRuntime().maxMemory(),"java",System.getProperty("java.version"),"os",System.getProperty("os.name"),"logicalProcessors",Runtime.getRuntime().availableProcessors(),"targetExecution",false));
            var hashes=new TreeMap<String,String>();for(Class<?> type:List.of(SourceIndexService.class,ai.reverse.intelligence.PinnedSourceReader.class,ai.reverse.intelligence.SourceImpact.class))try(var stream=type.getResourceAsStream(type.getSimpleName()+".class")){hashes.put(type.getName(),FixtureSandbox.hash(stream.readAllBytes()));}
            report.put("analyzerClassHashes",hashes);Files.writeString(output,json.writerWithDefaultPrettyPrinter().writeValueAsString(report));
        }
    }
    private Map<String,Object> measure(String kind,String commit,int count){
        UUID id=scan(commit);long start=System.nanoTime();activity.inspect(id.toString());activity.finish(id.toString(),"COMPLETED");long milliseconds=(System.nanoTime()-start)/1000000;
        assertEquals("COMPLETED",db.queryForObject("select status from scans where id=?",String.class,id));assertEquals(count,db.queryForObject("select count(*) from scan_files where scan_id=?",Integer.class,id));
        var state=db.queryForMap("select analyzed_files,reused_files,persisted_files,metrics::text as metrics from scan_index_state where scan_id=?",id);
        return Map.of("kind",kind,"scanId",id.toString(),"commit",commit,"manifestHash",db.queryForObject("select manifest_hash from scans where id=?",String.class,id),"milliseconds",milliseconds,"filesPerSecond",count*1000d/Math.max(1,milliseconds),"analyzedFiles",state.get("analyzed_files"),"reusedFiles",state.get("reused_files"),"indexMetrics",state.get("metrics"),"testDatabaseBytes",db.queryForObject("select pg_database_size(current_database())",Long.class));
    }
    private long peakRss()throws Exception {
        if(System.getProperty("os.name").startsWith("Windows")){
            var process=new ProcessBuilder("powershell.exe","-NoProfile","-Command","(Get-Process -Id "+ProcessHandle.current().pid()+").PeakWorkingSet64").start();
            if(!process.waitFor(10,java.util.concurrent.TimeUnit.SECONDS)){process.destroyForcibly();throw new IllegalStateException("RSS_MEASUREMENT_TIMEOUT");}
            return Long.parseLong(new String(process.getInputStream().readAllBytes()).strip());
        }
        return Long.parseLong(Files.readAllLines(Path.of("/proc/self/status")).stream().filter(line->line.startsWith("VmHWM:")).findFirst().orElseThrow().replaceAll("[^0-9]",""))*1024;
    }
    private String commit(Path directory,String parent,Map<String,String> writes,List<String> deleted,Map<String,String> renamed)throws Exception{
        // Write a packed synthetic Git snapshot directly. No checkout, build, target scripts or hooks.
        var process=new ProcessBuilder("git","-C",directory.toString(),"fast-import","--quiet").redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try(var output=process.outputWriter(java.nio.charset.StandardCharsets.UTF_8)){
            output.write("commit refs/heads/benchmark\ncommitter Fixture <fixture@example.invalid> "+java.time.Instant.now().getEpochSecond()+" +0000\ndata 5\nowned\n");
            if(parent!=null)output.write("from "+parent+"\n");
            for(var entry:writes.entrySet()){output.write("M 100644 inline "+entry.getKey()+"\ndata "+entry.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8).length+"\n"+entry.getValue()+"\n");}
            for(String path:deleted)output.write("D "+path+"\n");
            for(var entry:renamed.entrySet())output.write("R "+entry.getKey()+" "+entry.getValue()+"\n");output.write("\ndone\n");
        }
        if(!process.waitFor(60,java.util.concurrent.TimeUnit.SECONDS)){process.destroyForcibly();throw new IllegalStateException("FIXTURE_GIT_TIMEOUT");}assertEquals(0,process.exitValue());
        var ref=new ProcessBuilder("git","-C",directory.toString(),"rev-parse","refs/heads/benchmark").start();assertTrue(ref.waitFor(10,java.util.concurrent.TimeUnit.SECONDS));assertEquals(0,ref.exitValue());return new String(ref.getInputStream().readAllBytes()).strip();
    }
    private UUID scan(String commit){UUID grant=UUID.randomUUID(),id=UUID.randomUUID();db.update("insert into scope_grants(id,tenant_id,project_id,proof_reference,state,expires_at,fixture,commit_sha) values (?,?,?,'OWNED_SCALE','APPROVED',now()+interval '2 hours','scale',?)",grant,first,project,commit);db.update("insert into scans(id,tenant_id,project_id,scope_grant_id,idempotency_key,status) values (?,?,?,?,?,'QUEUED')",id,first,project,grant,id.toString());return id;}
}
