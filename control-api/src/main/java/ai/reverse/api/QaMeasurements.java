package ai.reverse.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Normalizes real reports. Passing an experiment is not a claim that the target has no defects. */
final class QaMeasurements {
    private QaMeasurements(){}
    static Map<String,Object> parse(JsonNode result){
        if(!"booking.qa.v1".equals(result.path("oracle").path("id").asText()) || !"1".equals(result.path("oracle").path("version").asText())
            || !"jacoco/0.8.16".equals(result.path("coverageCollector").asText()) || !"pitest/1.31.1".equals(result.path("mutationTool").asText()))throw new IllegalArgumentException("QA_ORACLE_SCHEMA");
        var coverage=AdvancedMeasurementsParser.coverage(result.path("coverageXml").asText().getBytes(StandardCharsets.UTF_8));
        var mutation=AdvancedMeasurementsParser.mutations(result.path("mutationsXml").asText().getBytes(StandardCharsets.UTF_8));
        if(!coverage.classes().equals(List.of("ai/reverse/fixture/SeatLedger")) || !mutation.classes().equals(List.of("ai.reverse.fixture.SeatLedger")))throw new IllegalArgumentException("QA_MEASUREMENT_SCOPE");
        var load=AdvancedMeasurementsParser.load(result.path("load").toString().getBytes(StandardCharsets.UTF_8),1000);
        var counters=new TreeMap<String,Object>();coverage.counters().forEach((kind,counter)->counters.put(kind,Map.of("missed",counter.missed(),"covered",counter.covered(),"total",counter.total(),"denominatorStatus",counter.total()==0?"NOT_APPLICABLE":"KNOWN")));
        JsonNode concurrency=result.path("observations").path("concurrency"),resilience=result.path("observations").path("resilience");
        if(concurrency.path("requests").asInt()!=20 || concurrency.path("parallelism").asInt()!=4 || concurrency.path("initialAvailable").asInt()!=10
            || !concurrency.path("remainingAvailable").isIntegralNumber() || !concurrency.path("statuses").isObject() || !"2.13.0".equals(resilience.path("toolVersionResponse").path("version").asText())
            || resilience.path("injectedLatencyMilliseconds").asInt()!=5000 || resilience.path("timeoutMilliseconds").asInt()!=200)throw new IllegalArgumentException("QA_OBSERVATION_SCHEMA");
        int outcomes=0;for(var value:concurrency.path("statuses")){if(!value.isInt() || value.asInt()<0)throw new IllegalArgumentException("QA_STATUS_COUNTS");outcomes+=value.asInt();}
        if(outcomes!=20)throw new IllegalArgumentException("QA_STATUS_COUNTS");
        boolean invariant=concurrency.path("statuses").path("200").asInt()==10 && concurrency.path("statuses").path("409").asInt()==10 && concurrency.path("remainingAvailable").asInt()==0;
        boolean boundaries=concurrency.path("invalidQuantityStatuses").path("0").asInt()==400 && concurrency.path("invalidQuantityStatuses").path("-1").asInt()==400 && concurrency.path("invalidQuantityStatuses").path("2147483647").asInt()==409;
        double recovery=resilience.path("recoveryMilliseconds").asDouble(Double.NaN);
        boolean recovered=resilience.path("timeoutObserved").asBoolean() && resilience.path("recoveredStatus").asInt()==200 && Double.isFinite(recovery) && recovery>=0 && recovery<2000;
        if(concurrency.path("invariantMet").asBoolean()!=invariant || resilience.path("recoveryObjectiveMet").asBoolean()!=recovered)throw new IllegalArgumentException("QA_VERDICT_MISMATCH");
        var traces=result.path("traces");var spans=traces.path("spans");var traceIds=new HashSet<String>();var spanIds=new HashSet<String>();int errors=0;
        if(!"opentelemetry/1.49.0".equals(traces.path("sdk").asText()) || !spans.isArray() || spans.isEmpty() || spans.size()>128 || traces.path("dropped").asInt(-1)!=0)throw new IllegalArgumentException("QA_TRACE_SCHEMA");
        for(var span:spans){
            if(!span.path("traceId").asText().matches("[0-9a-f]{32}") || !span.path("spanId").asText().matches("[0-9a-f]{16}") || !spanIds.add(span.path("spanId").asText()) || span.path("durationNanoseconds").asLong(-1)<0)throw new IllegalArgumentException("QA_TRACE_SCHEMA");
            traceIds.add(span.path("traceId").asText());if("ERROR".equals(span.path("status").asText()))errors++;
        }
        if(traceIds.size()!=1)throw new IllegalArgumentException("QA_TRACE_CORRELATION");
        for(var span:spans)if(!span.path("parentSpanId").asText().equals("0000000000000000") && !spanIds.contains(span.path("parentSpanId").asText()))throw new IllegalArgumentException("QA_TRACE_PARENT");
        boolean loadPassed=result.path("loadExitCode").isInt() && result.path("loadExitCode").asInt()==0 && load.latencyObjectiveMet() && load.failureRate().isPresent() && load.failureRate().getAsDouble()==0;
        return Map.of("coverage",Map.of("collector","jacoco/0.8.16","scope",coverage.classes(),"counters",counters),
            "mutations",Map.of("tool","pitest/1.31.1","total",mutation.total(),"detected",mutation.detected(),"statuses",mutation.statuses(),"scope",mutation.classes(),"interpretation","Mutation sensitivity only; survivors and timeouts are not verified defects"),
            "load",Map.of("tool","k6/2.4.0","requests",load.requests(),"p95Milliseconds",load.p95Milliseconds(),"p95ObjectiveMilliseconds",1000,"failureRateStatus",load.failureRate().isPresent()?"KNOWN":"UNKNOWN","objectiveMet",loadPassed),
            "concurrency",concurrency,"resilience",resilience,"traces",Map.of("sdk","opentelemetry/1.49.0","spanCount",spans.size(),"traceIds",traceIds,"errors",errors,"scope","Explicit QA client spans only"),
            "contractMet",invariant && boundaries && recovered && loadPassed,"scope","Owned synthetic fixture only; measured experiments do not establish absence of defects");
    }
}
