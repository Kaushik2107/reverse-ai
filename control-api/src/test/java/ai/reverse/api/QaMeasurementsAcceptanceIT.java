package ai.reverse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Explicitly selected test reads real Docker-run observations, never substitutes generated results. */
class QaMeasurementsAcceptanceIT {
    @Test void actualOwnedFixtureReportsHaveValidMeasuredDenominatorsAndTraceCorrelation() throws Exception {
        String reportPath=System.getProperty("qa.report");
        assertNotNull(reportPath,"Run scripts/test-qa-fixture.ps1 and supply -Dqa.report=<absolute report path>");
        var report=new ObjectMapper().readTree(Files.readAllBytes(Path.of(reportPath)));
        assertFalse(report.path("hostTargetExecution").asBoolean(true));assertEquals(2,report.path("runs").size());
        for(var run:report.path("runs")) {
            assertTrue(run.path("sourceCommit").asText().matches("[0-9a-f]{40}"));
            assertTrue(run.path("imageId").asText().matches("sha256:[0-9a-f]{64}"));
            var result=run.path("result");
            var normalized=QaMeasurements.parse(result);assertEquals(true,normalized.get("contractMet"));
            var inconsistent=result.deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)inconsistent.path("observations").path("concurrency")).put("invariantMet",false);
            assertThrows(IllegalArgumentException.class,()->QaMeasurements.parse(inconsistent));
            var escaped=result.deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)escaped).put("coverageXml",result.path("coverageXml").asText().replace("ai/reverse/fixture/SeatLedger","other/Unapproved"));
            assertThrows(IllegalArgumentException.class,()->QaMeasurements.parse(escaped));
            var coverage=AdvancedMeasurementsParser.coverage(result.path("coverageXml").asText().getBytes(StandardCharsets.UTF_8));
            assertEquals(List.of("ai/reverse/fixture/SeatLedger"),coverage.classes());
            assertTrue(coverage.counters().get("LINE").covered()>0);assertTrue(coverage.counters().get("BRANCH").total()>0);
            var mutations=AdvancedMeasurementsParser.mutations(result.path("mutationsXml").asText().getBytes(StandardCharsets.UTF_8));
            assertEquals(List.of("ai.reverse.fixture.SeatLedger"),mutations.classes());assertTrue(mutations.total()>0);
            assertEquals(mutations.total(),mutations.statuses().values().stream().mapToInt(Integer::intValue).sum());
            var load=AdvancedMeasurementsParser.load(result.path("load").toString().getBytes(StandardCharsets.UTF_8),1000);
            assertTrue(load.requests()>0);assertTrue(load.latencyObjectiveMet());assertEquals(0,load.failureRate().orElseThrow());
            assertEquals(0,result.path("loadExitCode").asInt(-1));
            var concurrency=result.path("observations").path("concurrency");
            assertEquals(20,concurrency.path("requests").asInt());assertEquals(10,concurrency.path("statuses").path("200").asInt());
            assertEquals(10,concurrency.path("statuses").path("409").asInt());assertEquals(0,concurrency.path("remainingAvailable").asInt(-1));
            assertEquals(400,concurrency.path("invalidQuantityStatuses").path("0").asInt());
            assertEquals(400,concurrency.path("invalidQuantityStatuses").path("-1").asInt());
            var resilience=result.path("observations").path("resilience");assertTrue(resilience.path("timeoutObserved").asBoolean());
            assertEquals("2.13.0",resilience.path("toolVersionResponse").path("version").asText());assertTrue(resilience.path("recoveryObjectiveMet").asBoolean());
            var spans=result.path("traces").path("spans");assertTrue(spans.size()>20 && spans.size()<=128);
            var traceIds=new HashSet<String>();var spanIds=new HashSet<String>();int errors=0;
            for(var span:spans){
                assertTrue(span.path("traceId").asText().matches("[0-9a-f]{32}"));assertTrue(span.path("spanId").asText().matches("[0-9a-f]{16}"));
                assertTrue(spanIds.add(span.path("spanId").asText()));traceIds.add(span.path("traceId").asText());
                assertTrue(span.path("durationNanoseconds").asLong(-1)>=0);if(span.path("status").asText().equals("ERROR"))errors++;
            }
            assertEquals(1,traceIds.size());assertEquals(1,errors);assertEquals(0,result.path("traces").path("dropped").asInt(-1));
            for(var span:spans){String parent=span.path("parentSpanId").asText();assertTrue(parent.equals("0000000000000000") || spanIds.contains(parent));}
        }
    }
}
