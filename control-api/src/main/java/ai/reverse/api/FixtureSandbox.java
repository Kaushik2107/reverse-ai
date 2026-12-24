package ai.reverse.api;

import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.springframework.stereotype.Component;

/** Fixed Docker operations for one owned fixture only. No shell, target scripts or model commands. */
@Component
class FixtureSandbox {
    private final ObjectMapper json;private final Semaphore active=new Semaphore(1);
    FixtureSandbox(ObjectMapper json){this.json=json;}
    Map<String,Object> run(UUID tenant,UUID scan,String attempt,RuntimeFixturePolicy.Manifest manifest,BooleanSupplier cancelled) throws Exception {
        if(!Set.of("REPRODUCE_1","REPRODUCE_2","CLEAN_CONTROL").contains(attempt))throw new IllegalArgumentException("ATTEMPT_DENIED");
        if(!active.tryAcquire())throw new IllegalStateException("FIXTURE_WORKER_BUSY");
        String lease=scan.toString()+"-"+attempt.toLowerCase(Locale.ROOT),prefix="reverse-fixture-"+lease;
        String server=prefix+"-app",probe=prefix+"-probe",network=prefix+"-net";
        long deadline=System.nanoTime()+Duration.ofSeconds(60).toNanos();
        try {
            var image=json.readTree(command(List.of("image","inspect",manifest.imageId()),deadline,cancelled)).get(0);
            if(!manifest.imageId().equals(image.path("Id").asText()) || !"booking-v1".equals(image.path("Config").path("Labels").path("ai.reverse.fixture").asText())
                || !manifest.sourceCommit().equals(image.path("Config").path("Labels").path("ai.reverse.source-commit").asText()))throw new IllegalStateException("FIXTURE_IMAGE_NOT_APPROVED");
            cleanup(server,probe,network,lease);
            command(List.of("network","create","--internal","--label","ai.reverse.runtime="+lease,network),deadline,cancelled);
            var serverArgs=container(server,network,lease,tenant,manifest.imageId(),true);
            serverArgs.addAll(List.of("--server.address=0.0.0.0","--fixture.validation.enabled="+attempt.equals("CLEAN_CONTROL")));
            command(serverArgs,deadline,cancelled);
            var probeArgs=container(probe,network,lease,tenant,manifest.imageId(),false);probeArgs.add("probe");
            command(probeArgs,deadline,cancelled);
            String exit=command(List.of("wait",probe),deadline,cancelled).strip();
            String output=command(List.of("logs",probe),deadline,cancelled);
            if(!exit.equals("0")){
                var types=new LinkedHashSet<String>();var missing=new LinkedHashSet<String>();
                var errors=java.util.regex.Pattern.compile("(?:java|javax|jakarta|org|io|groovy|com)\\.[A-Za-z0-9_.$]*(?:Exception|Error)").matcher(output);
                while(errors.find() && types.size()<8)types.add(errors.group());
                var classes=java.util.regex.Pattern.compile("NoClassDefFoundError: ((?:java|javax|jakarta|org|io|groovy|com)[./][A-Za-z0-9_/.$]+)").matcher(output);
                while(classes.find() && missing.size()<8)missing.add(classes.group(1));
                throw new ProbeFailure(Map.of("status","TOOL_ERROR","attempt",attempt,"failureTypes",types,"missingClasses",missing,"toolOutputHash",hash(output),"imageId",manifest.imageId(),"commit",manifest.sourceCommit()));
            }
            String line=output.lines().filter(value->value.startsWith("REVERSE_RESULT:")).reduce((left,right)->{throw new IllegalStateException("DUPLICATE_TOOL_RESULT");}).orElseThrow(()->new IllegalStateException("EMPTY_TOOL_RESULT"));
            JsonNode observed=json.readTree(line.substring("REVERSE_RESULT:".length()));
            if(!"booking.quantity.v1".equals(observed.path("oracleId").asText()) || !"1".equals(observed.path("oracleVersion").asText())
                || !"rest-assured/7.0.1".equals(observed.path("adapter").asText()) || !"DOCUMENTED_CONTRACT".equals(observed.path("oracleQuality").asText())
                || observed.path("expectedStatus").asInt()!=400 || observed.path("beforeAvailable").asInt()!=10 || !observed.path("actualStatus").isInt() || !observed.path("afterAvailable").isInt())throw new IllegalStateException("INVALID_TOOL_RESULT");
            boolean passed=observed.path("actualStatus").asInt()==400 && observed.path("beforeAvailable").asInt()==observed.path("afterAvailable").asInt();
            if(!(passed?"PASSED":"VIOLATION").equals(observed.path("verdict").asText()))throw new IllegalStateException("INCONSISTENT_TOOL_RESULT");
            return Map.of("attempt",attempt,"observation",observed,"imageId",manifest.imageId(),"commit",manifest.sourceCommit(),"toolOutputHash",hash(line),"sandboxProfile","TRUSTED_FIXTURE_V1","hostExecution",false);
        }finally {
            try{cleanup(server,probe,network,lease);}finally{active.release();}
        }
    }
    ArrayList<String> container(String name,String network,String lease,UUID tenant,String image,boolean server) {
        var args=new ArrayList<>(List.of("run","-d","--name",name,"--label","ai.reverse.runtime="+lease,"--label","ai.reverse.tenant="+tenant,
            "--network",network,"--user","10001:10001","--read-only","--cap-drop","ALL","--security-opt","no-new-privileges:true","--memory",server?"384m":"256m","--cpus","1","--pids-limit","128",
            "--stop-timeout","2","--tmpfs","/tmp:rw,nosuid,nodev,size=32m,uid=10001,gid=10001"));
        if(server)args.addAll(List.of("--network-alias","fixture"));args.add(image);return args;
    }
    void cleanup(String server,String probe,String network,String lease) throws Exception {
        for(String name:List.of(probe,server))removeOwned("container",name,lease);
        removeOwned("network",network,lease);
    }
    void cleanupScan(UUID scan) throws Exception {
        removeOwned("container","reverse-parser-"+scan,scan+"-parser");
        for(String attempt:List.of("REPRODUCE_1","REPRODUCE_2","CLEAN_CONTROL","WEB_1","WEB_2","WEB_CONTROL","SCHEMA_1","SCHEMA_2","SCHEMA_CONTROL","DEPENDENCIES","QA_1","QA_2")){
            String lease=scan+"-"+attempt.toLowerCase(Locale.ROOT),prefix="reverse-fixture-"+lease;
            if(attempt.startsWith("QA_"))removeOwned("container",prefix+"-proxy",lease);
            cleanup(prefix+"-app",prefix+"-probe",prefix+"-net",lease);
        }
    }
    void removeOwned(String kind,String name,String lease) throws Exception {
        String owner;
        try{
            var object=json.readTree(command(List.of(kind,"inspect",name),System.nanoTime()+Duration.ofSeconds(5).toNanos(),()->false)).get(0);
            owner=(kind.equals("network")?object.path("Labels"):object.path("Config").path("Labels")).path("ai.reverse.runtime").asText();
        }
        catch(CommandFailed missing){if(missing.output.contains("No such container") || missing.output.contains("No such network") || missing.output.contains("network "+name+" not found"))return;throw missing;}
        if(!lease.equals(owner))throw new IllegalStateException("REFUSE_UNOWNED_CLEANUP");
        command(kind.equals("network")?List.of("network","rm",name):List.of("container","rm","-f",name),System.nanoTime()+Duration.ofSeconds(5).toNanos(),()->false);
    }
    private static class CommandFailed extends IOException {final String output;CommandFailed(String output){super("DOCKER_OPERATION_FAILED");this.output=output;}}
    static class ProbeFailure extends IOException {final Map<String,Object> evidence;ProbeFailure(Map<String,Object> evidence){super("FIXTURE_PROBE_FAILED");this.evidence=evidence;}}
    boolean acquire(){return active.tryAcquire();}
    void release(){active.release();}
    void validateImage(String imageId,String fixture,String commit,long deadline,BooleanSupplier cancelled) throws Exception {
        var image=json.readTree(command(List.of("image","inspect",imageId),deadline,cancelled)).get(0);
        if(!imageId.equals(image.path("Id").asText()) || !fixture.equals(image.path("Config").path("Labels").path("ai.reverse.fixture").asText())
            || commit!=null && !commit.equals(image.path("Config").path("Labels").path("ai.reverse.source-commit").asText()))throw new IllegalStateException("FIXTURE_IMAGE_NOT_APPROVED");
    }
    String command(List<String> arguments,long deadline,BooleanSupplier cancelled) throws Exception {return command(arguments,deadline,cancelled,65536);}
    String command(List<String> arguments,long deadline,BooleanSupplier cancelled,int budget) throws Exception {
        if(budget<1 || budget>1048576)throw new IllegalArgumentException("TOOL_OUTPUT_BUDGET");
        if(cancelled.getAsBoolean())throw new CancellationException();
        if(System.nanoTime()>deadline)throw new TimeoutException("FIXTURE_DEADLINE");
        var command=new ArrayList<String>();command.add("docker");command.addAll(arguments);
        Process process=new ProcessBuilder(command).redirectErrorStream(true).start();
        var readers=Executors.newVirtualThreadPerTaskExecutor();
        try {
            Future<byte[]> output=readers.submit(()->{byte[] bytes=process.getInputStream().readNBytes(budget+1);if(bytes.length>budget){process.destroyForcibly();throw new IOException("TOOL_OUTPUT_BUDGET");}return bytes;});
            while(!process.waitFor(100,TimeUnit.MILLISECONDS)) {
                if(cancelled.getAsBoolean())throw new CancellationException();
                if(System.nanoTime()>deadline)throw new TimeoutException("FIXTURE_DEADLINE");
            }
            if(cancelled.getAsBoolean())throw new CancellationException();
            String value=new String(output.get(2,TimeUnit.SECONDS),StandardCharsets.UTF_8);
            if(process.exitValue()!=0)throw new CommandFailed(value);return value;
        }finally {if(process.isAlive())process.destroyForcibly();readers.shutdownNow();readers.close();}
    }
    static String hash(String value) {
        return hash(value.getBytes(StandardCharsets.UTF_8));
    }
    static String hash(byte[] value) {
        try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value));}
        catch(java.security.NoSuchAlgorithmException unavailable){throw new IllegalStateException(unavailable);}
    }
}
