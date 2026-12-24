package ai.reverse.api;

import com.fasterxml.jackson.databind.*;
import java.time.Duration;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.springframework.stereotype.Component;

/** Only the built-in QA image and pinned proxy, on a fresh private network for each attempt. */
@Component
class QaFixtureSandbox {
    private final FixtureSandbox docker;private final ObjectMapper json;
    QaFixtureSandbox(FixtureSandbox docker,ObjectMapper json){this.docker=docker;this.json=json;}
    Map<String,Object> run(UUID tenant,UUID scan,String attempt,QaFixturePolicy.Manifest manifest,BooleanSupplier cancelled)throws Exception {
        if(!Set.of("QA_1","QA_2").contains(attempt))throw new IllegalArgumentException("ATTEMPT_DENIED");
        if(!docker.acquire())throw new IllegalStateException("FIXTURE_WORKER_BUSY");
        String lease=scan+"-"+attempt.toLowerCase(Locale.ROOT),prefix="reverse-fixture-"+lease;
        String app=prefix+"-app",proxy=prefix+"-proxy",probe=prefix+"-probe",network=prefix+"-net";
        long start=System.nanoTime(),deadline=start+Duration.ofSeconds(105).toNanos();
        try {
            docker.validateImage(manifest.imageId(),"booking-qa-v1",manifest.sourceCommit(),deadline,cancelled);
            var image=json.readTree(docker.command(List.of("image","inspect",manifest.proxyImageId()),deadline,cancelled)).get(0);
            if(!manifest.proxyImageId().equals(image.path("Id").asText()))throw new IllegalStateException("QA_PROXY_IMAGE_CHANGED");
            cleanup(app,proxy,probe,network,lease);
            docker.command(List.of("network","create","--internal","--label","ai.reverse.runtime="+lease,network),deadline,cancelled);
            var server=arguments(app,network,lease,tenant,manifest.imageId(),true);
            server.removeLast();server.addAll(List.of("--env","JAVA_TOOL_OPTIONS=-javaagent:/app/jacocoagent.jar=output=tcpserver,address=0.0.0.0,port=6300,includes=ai.reverse.fixture.SeatLedger",manifest.imageId(),"--server.address=0.0.0.0"));
            docker.command(server,deadline,cancelled);
            var proxyArgs=arguments(proxy,network,lease,tenant,manifest.proxyImageId(),false);
            proxyArgs.removeLast();proxyArgs.set(proxyArgs.indexOf("--memory")+1,"64m");proxyArgs.addAll(List.of("--network-alias","proxy",manifest.proxyImageId()));
            docker.command(proxyArgs,deadline,cancelled);
            var tool=arguments(probe,network,lease,tenant,manifest.imageId(),false);
            tool.removeLast();tool.addAll(List.of("--entrypoint","/bin/sh",manifest.imageId(),"/probe/run.sh"));docker.command(tool,deadline,cancelled);
            String exit=docker.command(List.of("wait",probe),deadline,cancelled).strip();
            String output=docker.command(List.of("logs",probe),deadline,cancelled,1048576);
            if(!exit.equals("0"))throw new FixtureSandbox.ProbeFailure(Map.of("status","TOOL_ERROR","attempt",attempt,"exitCode",exit,"toolOutputHash",FixtureSandbox.hash(output),"imageId",manifest.imageId(),"commit",manifest.sourceCommit()));
            var lines=output.lines().filter(line->line.startsWith("REVERSE_QA_RESULT:")).toList();if(lines.size()!=1)throw new IllegalStateException("INVALID_QA_OUTPUT");
            JsonNode observed=json.readTree(lines.get(0).substring("REVERSE_QA_RESULT:".length()));
            return Map.of("attempt",attempt,"observation",observed,"imageId",manifest.imageId(),"proxyImageId",manifest.proxyImageId(),"commit",manifest.sourceCommit(),"toolOutputHash",FixtureSandbox.hash(output),"milliseconds",(System.nanoTime()-start)/1000000,"sandboxProfile","TRUSTED_QA","hostExecution",false);
        }finally{try{cleanup(app,proxy,probe,network,lease);}finally{docker.release();}}
    }
    private ArrayList<String> arguments(String name,String network,String lease,UUID tenant,String image,boolean server){
        var arguments=docker.container(name,network,lease,tenant,image,server);
        arguments.set(arguments.indexOf("--memory")+1,"512m");arguments.set(arguments.indexOf("--tmpfs")+1,"/tmp:rw,nosuid,nodev,size=64m,uid=10001,gid=10001");return arguments;
    }
    private void cleanup(String app,String proxy,String probe,String network,String lease)throws Exception {
        docker.removeOwned("container",proxy,lease);docker.cleanup(app,probe,network,lease);
    }
}
