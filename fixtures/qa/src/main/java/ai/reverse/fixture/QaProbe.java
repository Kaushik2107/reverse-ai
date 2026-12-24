package ai.reverse.fixture;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.opentelemetry.api.trace.*;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** Fixed operations against three Docker aliases on the owned, internal-only QA network. */
final class QaProbe {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).followRedirects(HttpClient.Redirect.NEVER).build();
    private static final class BoundedExporter implements SpanExporter {
        final List<Map<String,Object>> spans=new ArrayList<>();int dropped;
        @Override public synchronized CompletableResultCode export(Collection<SpanData> batch){
            for(var span:batch){
                if(spans.size()>=128){dropped++;continue;}
                spans.add(Map.of("name",span.getName(),"traceId",span.getTraceId(),"spanId",span.getSpanId(),"parentSpanId",span.getParentSpanId(),
                    "durationNanoseconds",span.getEndEpochNanos()-span.getStartEpochNanos(),"status",span.getStatus().getStatusCode().name()));
            }
            return CompletableResultCode.ofSuccess();
        }
        @Override public CompletableResultCode flush(){return CompletableResultCode.ofSuccess();}
        @Override public CompletableResultCode shutdown(){return CompletableResultCode.ofSuccess();}
    }
    private static HttpResponse<String> request(String endpoint,String method,String body,int timeoutMilliseconds,Tracer tracer,Context parent) throws Exception {
        // Every possible endpoint is an exact constant, never caller/model supplied.
        if(!Set.of("http://fixture:8080/state","http://fixture:8080/reservations","http://proxy:8474/version","http://proxy:8474/proxies",
            "http://proxy:8474/proxies/booking","http://proxy:8474/proxies/booking/toxics","http://proxy:8474/proxies/booking/toxics/latency",
            "http://proxy:8666/state").contains(endpoint))throw new IllegalArgumentException("ENDPOINT_DENIED");
        var span=tracer.spanBuilder(method+" "+URI.create(endpoint).getPath()).setSpanKind(SpanKind.CLIENT).setParent(parent).startSpan();
        try {
            var builder=HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofMillis(timeoutMilliseconds)).header("Content-Type","application/json")
                .header("traceparent","00-"+span.getSpanContext().getTraceId()+"-"+span.getSpanContext().getSpanId()+"-01");
            var response=HTTP.send(builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
            if(response.body().length()>65536)throw new IllegalStateException("RESPONSE_BUDGET");
            if(response.statusCode()>=500)span.setStatus(StatusCode.ERROR);
            return response;
        } catch(Exception failure){span.setStatus(StatusCode.ERROR);throw failure;}finally{span.end();}
    }
    private static void status(HttpResponse<String> response,int expected){if(response.statusCode()!=expected)throw new IllegalStateException("QA_PREREQUISITE_STATUS");}
    static void run() throws Exception {
        var exporter=new BoundedExporter();
        try(var provider=SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(exporter)).build()) {
            var tracer=provider.get("reverse.owned-qa","1");
            // Readiness calls are deliberately outside the measured client-trace scope.
            boolean ready=false;
            for(int attempt=0;attempt<60;attempt++){
                try{if(HTTP.send(HttpRequest.newBuilder(URI.create("http://fixture:8080/state")).timeout(Duration.ofSeconds(1)).GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode()==200){ready=true;break;}}catch(Exception unavailable){}
                Thread.sleep(250);
            }
            if(!ready)throw new IllegalStateException("QA_NOT_READY");
            var root=tracer.spanBuilder("owned-qa-experiment").startSpan();Context parent=Context.root().with(root);
            try {
                var initial=request("http://fixture:8080/state","GET",null,2000,tracer,parent);status(initial,200);
                if(JSON.readTree(initial.body()).path("available").asInt(-1)!=10)throw new IllegalStateException("QA_INITIAL_STATE");
                var outcomes=new TreeMap<Integer,Integer>();
                try(var workers=Executors.newFixedThreadPool(4)) {
                    var tasks=new ArrayList<Future<Integer>>();
                    for(int index=0;index<20;index++)tasks.add(workers.submit(()->request("http://fixture:8080/reservations","POST","{\"quantity\":1}",2000,tracer,parent).statusCode()));
                    for(var task:tasks)outcomes.merge(task.get(10,TimeUnit.SECONDS),1,Integer::sum);
                }
                var after=request("http://fixture:8080/state","GET",null,2000,tracer,parent);status(after,200);
                int remaining=JSON.readTree(after.body()).path("available").asInt(-1);
                boolean invariant=outcomes.getOrDefault(200,0)==10 && outcomes.getOrDefault(409,0)==10 && outcomes.size()==2 && remaining==0;
                var invalidStatuses=new TreeMap<String,Integer>();
                for(int quantity:new int[]{0,-1,Integer.MAX_VALUE})invalidStatuses.put(Integer.toString(quantity),request("http://fixture:8080/reservations","POST","{\"quantity\":"+quantity+"}",2000,tracer,parent).statusCode());
                var version=request("http://proxy:8474/version","GET",null,2000,tracer,parent);status(version,200);
                status(request("http://proxy:8474/proxies","POST","{\"name\":\"booking\",\"listen\":\"0.0.0.0:8666\",\"upstream\":\"fixture:8080\",\"enabled\":true}",2000,tracer,parent),201);
                boolean timedOut=false;double faultMilliseconds,recoveryMilliseconds;int recoveredStatus;
                try {
                    status(request("http://proxy:8666/state","GET",null,2000,tracer,parent),200);
                    status(request("http://proxy:8474/proxies/booking/toxics","POST","{\"name\":\"latency\",\"type\":\"latency\",\"stream\":\"downstream\",\"toxicity\":1,\"attributes\":{\"latency\":5000,\"jitter\":0}}",2000,tracer,parent),200);
                    long start=System.nanoTime();
                    try{request("http://proxy:8666/state","GET",null,200,tracer,parent);}catch(HttpTimeoutException expected){timedOut=true;}
                    finally{faultMilliseconds=(System.nanoTime()-start)/1_000_000d;status(request("http://proxy:8474/proxies/booking/toxics/latency","DELETE",null,2000,tracer,parent),204);}
                    start=System.nanoTime();var recovered=request("http://proxy:8666/state","GET",null,2000,tracer,parent);
                    recoveryMilliseconds=(System.nanoTime()-start)/1_000_000d;recoveredStatus=recovered.statusCode();
                    if(JSON.readTree(recovered.body()).path("available").asInt(-1)!=remaining)throw new IllegalStateException("RECOVERY_STATE_CHANGED");
                } finally {status(request("http://proxy:8474/proxies/booking","DELETE",null,2000,tracer,parent),204);}
                var concurrency=Map.of("requests",20,"parallelism",4,"initialAvailable",10,"remainingAvailable",remaining,"statuses",outcomes,"invariantMet",invariant,"invalidQuantityStatuses",invalidStatuses);
                var resilience=Map.of("toolVersionResponse",JSON.readTree(version.body()),"injectedLatencyMilliseconds",5000,"timeoutMilliseconds",200,"timeoutObserved",timedOut,
                    "faultRequestMilliseconds",faultMilliseconds,"recoveryMilliseconds",recoveryMilliseconds,"recoveredStatus",recoveredStatus,"recoveryObjectiveMet",timedOut && recoveredStatus==200 && recoveryMilliseconds<2000);
                Files.writeString(Path.of("/tmp/observations.json"),JSON.writeValueAsString(Map.of("concurrency",concurrency,"resilience",resilience)));
            }finally{root.end();}
            provider.forceFlush().join(5,TimeUnit.SECONDS);
            Files.writeString(Path.of("/tmp/traces.json"),JSON.writeValueAsString(Map.of("sdk","opentelemetry/1.49.0","scope","explicit QA client spans only","spans",exporter.spans,"dropped",exporter.dropped)));
        }
    }
    private static String artifact(String path) throws Exception {
        Path file=Path.of(path);if(Files.size(file)<=0 || Files.size(file)>1048576)throw new IllegalStateException("QA_ARTIFACT_BUDGET");return Files.readString(file);
    }
    static void report() throws Exception {
        var result=new LinkedHashMap<String,Object>();
        byte[] oracle=QaProbe.class.getResourceAsStream("/qa-contract.json").readAllBytes();
        result.put("oracle",JSON.readTree(oracle));
        result.put("oracleHash",HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(oracle)));
        result.put("observations",JSON.readTree(artifact("/tmp/observations.json")));
        result.put("traces",JSON.readTree(artifact("/tmp/traces.json")));
        result.put("load",JSON.readTree(artifact("/tmp/k6-summary.json")));
        result.put("loadExitCode",Integer.parseInt(artifact("/tmp/k6-exit.txt")));
        result.put("coverageXml",artifact("/tmp/coverage.xml"));
        result.put("mutationsXml",artifact("/app/mutations.xml"));
        result.put("coverageCollector","jacoco/0.8.16");result.put("mutationTool","pitest/1.31.1");
        System.out.println("REVERSE_QA_RESULT:"+JSON.writeValueAsString(result));
    }
}
