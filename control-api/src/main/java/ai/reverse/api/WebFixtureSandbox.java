package ai.reverse.api;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.springframework.stereotype.Component;

/** Fixed browser, schema and offline advisory tools for the owned fixture. */
@Component
class WebFixtureSandbox {
    static final Set<String> ATTEMPTS=Set.of("WEB_1","WEB_2","WEB_CONTROL","SCHEMA_1","SCHEMA_2","SCHEMA_CONTROL","DEPENDENCIES");
    private final FixtureSandbox docker;private final ObjectMapper json;
    WebFixtureSandbox(FixtureSandbox docker,ObjectMapper json){this.docker=docker;this.json=json;}
    Map<String,Object> run(UUID tenant,UUID scan,String attempt,RuntimeFixturePolicy.Manifest manifest,BooleanSupplier cancelled) throws Exception {
        if(!ATTEMPTS.contains(attempt))throw new IllegalArgumentException("ATTEMPT_DENIED");
        if(!docker.acquire())throw new IllegalStateException("FIXTURE_WORKER_BUSY");
        boolean web=attempt.startsWith("WEB_"),dependencies=attempt.equals("DEPENDENCIES");
        String lease=scan+"-"+attempt.toLowerCase(Locale.ROOT),prefix="reverse-fixture-"+lease,server=prefix+"-app",probe=prefix+"-probe",network=prefix+"-net";
        String tool=dependencies?manifest.advisoryImageId():web?manifest.browserImageId():manifest.imageId();
        long started=System.nanoTime(),deadline=started+Duration.ofSeconds(dependencies?120:web?75:60).toNanos();
        try {
            docker.validateImage(manifest.imageId(),"booking-v1",manifest.sourceCommit(),deadline,cancelled);
            docker.validateImage(tool,dependencies?"booking-advisory-v1":web?"booking-browser-v1":"booking-v1",web?null:manifest.sourceCommit(),deadline,cancelled);
            docker.cleanup(server,probe,network,lease);
            String address=null;
            if(!dependencies){
                docker.command(List.of("network","create","--internal","--label","ai.reverse.runtime="+lease,network),deadline,cancelled);
                var app=docker.container(server,network,lease,tenant,manifest.imageId(),true);
                app.addAll(List.of("--server.address=0.0.0.0","--fixture.validation.enabled="+attempt.endsWith("CONTROL")));
                docker.command(app,deadline,cancelled);
                var inspected=json.readTree(docker.command(List.of("container","inspect",server),deadline,cancelled)).get(0);
                address=inspected.path("NetworkSettings").path("Networks").path(network).path("IPAddress").asText();
                if(!address.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw new IllegalStateException("FIXTURE_NETWORK_UNAVAILABLE");
            }
            var arguments=docker.container(probe,dependencies?"none":network,lease,tenant,tool,false);
            arguments.removeLast();
            arguments.set(arguments.indexOf("--memory")+1,web||dependencies?"512m":"256m");
            if(web){
                arguments.set(arguments.indexOf("--pids-limit")+1,"256");
                arguments.set(arguments.indexOf("--tmpfs")+1,"/tmp:rw,nosuid,nodev,size=128m,uid=10001,gid=10001");
                arguments.addAll(List.of("--shm-size","128m","--env","FIXTURE_IPV4="+address));
            }
            arguments.add(tool);if(!web && !dependencies)arguments.add("schema");
            docker.command(arguments,deadline,cancelled);
            String exit=docker.command(List.of("wait",probe),deadline,cancelled).strip();
            String output=docker.command(List.of("logs",probe),deadline,cancelled,dependencies?1048576:65536);
            if(!exit.equals("0"))throw new FixtureSandbox.ProbeFailure(Map.of("status","TOOL_ERROR","attempt",attempt,"exitCode",exit,"toolOutputHash",FixtureSandbox.hash(output),"imageId",tool,"commit",manifest.sourceCommit()));
            JsonNode observed;
            if(dependencies){
                JsonNode database=block(output,"REVERSE_DB_METADATA:","REVERSE_SBOM_METADATA:");
                JsonNode sbom=block(output,"REVERSE_SBOM_METADATA:","REVERSE_DEPENDENCY_RESULT:");
                JsonNode report=block(output,"REVERSE_DEPENDENCY_RESULT:",null);
                if(!sbom.path("components").isArray() || !"CycloneDX".equals(sbom.path("bomFormat").asText()) || !report.path("SchemaVersion").isInt() || !database.has("UpdatedAt"))throw new IllegalStateException("INVALID_DEPENDENCY_RESULT");
                String version=output.lines().filter(line->line.startsWith("REVERSE_TRIVY_VERSION:")).findFirst().orElseThrow().substring("REVERSE_TRIVY_VERSION:".length()).strip();
                if(version.length()>100)throw new IllegalStateException("INVALID_TOOL_VERSION");
                ObjectNode value=json.createObjectNode();value.put("adapter",version);value.set("database",database);value.put("componentCount",sbom.path("components").size());value.set("sbom",sbom);value.set("report",report);observed=value;
            }else{
                String marker=web?"REVERSE_WEB_RESULT:":"REVERSE_SCHEMA_RESULT:";
                var lines=output.lines().filter(line->line.startsWith(marker)).toList();if(lines.size()!=1)throw new IllegalStateException("INVALID_TOOL_RESULT");
                observed=json.readTree(lines.get(0).substring(marker.length()));
                if(web)validateWeb(observed);else validateSchema(observed);
            }
            return Map.of("attempt",attempt,"observation",observed,"imageId",manifest.imageId(),"toolImageId",tool,"commit",manifest.sourceCommit(),"toolOutputHash",FixtureSandbox.hash(output),"milliseconds",(System.nanoTime()-started)/1000000,"sandboxProfile","TRUSTED_WEB","hostExecution",false);
        }finally{try{docker.cleanup(server,probe,network,lease);}finally{docker.release();}}
    }
    private JsonNode block(String output,String marker,String next) throws Exception {
        int start=output.indexOf(marker);if(start<0)throw new IllegalStateException("EMPTY_TOOL_RESULT");start+=marker.length();
        int end=next==null?output.length():output.indexOf("\n"+next,start);if(end<start)throw new IllegalStateException("INVALID_TOOL_RESULT");
        return json.readTree(output.substring(start,end));
    }
    private void validateSchema(JsonNode observed) {
        boolean valid=observed.path("actualBody").isObject() && observed.path("actualBody").size()==1 && observed.path("actualBody").path("available").isIntegralNumber() && observed.path("actualBody").path("available").bigIntegerValue().signum()>=0;
        if(!"booking.state-schema.v1".equals(observed.path("oracleId").asText()) || !"1".equals(observed.path("oracleVersion").asText()) || !"rest-assured-json-schema/7.0.1".equals(observed.path("adapter").asText())
            || observed.path("actualStatus").asInt()!=200 || !observed.path("schemaHash").asText().matches("[0-9a-f]{64}") || !observed.path("schemaMatches").isBoolean()
            || observed.path("schemaMatches").asBoolean()!=valid || !(valid?"PASSED":"VIOLATION").equals(observed.path("verdict").asText()))throw new IllegalStateException("INVALID_SCHEMA_RESULT");
    }
    private void validateWeb(JsonNode observed) {
        var navigation=observed.path("navigation");boolean passed=navigation.path("actualStatus").asInt()==200 && "/booking".equals(navigation.path("actualPath").asText());
        if(!"booking.web.v1".equals(observed.path("oracleId").asText()) || !"1".equals(observed.path("oracleVersion").asText()) || !"playwright/1.66.1".equals(observed.path("adapter").asText())
            || !observed.path("contractHash").asText().matches("[0-9a-f]{64}") || !"/booking".equals(navigation.path("expectedPath").asText()) || navigation.path("expectedStatus").asInt()!=200
            || !(passed?"PASSED":"VIOLATION").equals(navigation.path("verdict").asText()) || !observed.path("accessibility").path("violations").isArray() || observed.path("accessibility").path("violations").size()>10
            || observed.path("passive").path("observation").path("observedStatus").asInt()!=200 || !"URL_OUT_OF_SCOPE".equals(observed.path("passive").path("unauthorized").path("reason").asText())
            || !"REDIRECT_NOT_PERMITTED".equals(observed.path("passive").path("redirect").path("reason").asText()) || !observed.path("network").path("scopeProbeBlocked").asBoolean())throw new IllegalStateException("INVALID_WEB_RESULT");
    }
}
