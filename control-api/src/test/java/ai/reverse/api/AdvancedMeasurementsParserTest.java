package ai.reverse.api;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic tool-format unit fixtures only; no generated measurements are exposed by production APIs. */
class AdvancedMeasurementsParserTest {
    private byte[] bytes(String text){return text.getBytes(StandardCharsets.UTF_8);}
    @Test void coverageUsesReportTotalsInsteadOfDoubleCountingNestedClasses() {
        var parsed=AdvancedMeasurementsParser.coverage(bytes("""
            <?xml version="1.0"?><!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN" "report.dtd">
            <report name="test-only"><package name="fixture"><class name="fixture/Seats"><counter type="LINE" missed="1" covered="3"/></class></package>
            <counter type="INSTRUCTION" missed="2" covered="6"/><counter type="LINE" missed="1" covered="3"/><counter type="BRANCH" missed="0" covered="0"/></report>
            """));
        assertEquals(4,parsed.counters().get("LINE").total());assertEquals(0.75,parsed.counters().get("LINE").ratio().orElseThrow());
        assertTrue(parsed.counters().get("BRANCH").ratio().isEmpty());assertEquals(java.util.List.of("fixture/Seats"),parsed.classes());
    }
    @Test void mutationOutcomesArePreservedWithoutCallingSurvivorsOrTimeoutsRealDefects() {
        var parsed=AdvancedMeasurementsParser.mutations(bytes("""
            <mutations><mutation detected="true" status="KILLED"><mutatedClass>fixture.Seats</mutatedClass></mutation>
            <mutation detected="false" status="SURVIVED"><mutatedClass>fixture.Seats</mutatedClass></mutation>
            <mutation detected="true" status="TIMED_OUT"><mutatedClass>fixture.Seats</mutatedClass></mutation></mutations>
            """));
        assertEquals(3,parsed.total());assertEquals(2,parsed.detected());assertEquals(1,parsed.statuses().get("SURVIVED"));assertEquals(1,parsed.statuses().get("TIMED_OUT"));
    }
    @Test void loadRequiresRealSamplesAndDistinguishesMissingFailureRate() {
        var parsed=AdvancedMeasurementsParser.load(bytes("""
            {"metrics":{"http_reqs":{"values":{"count":50}},"http_req_duration":{"values":{"p(95)":21.5}},"http_req_failed":{"values":{"rate":0}}}}
            """),1000);
        assertEquals(50,parsed.requests());assertTrue(parsed.latencyObjectiveMet());assertEquals(0,parsed.failureRate().orElseThrow());
        var flat=AdvancedMeasurementsParser.load(bytes("{\"metrics\":{\"http_reqs\":{\"count\":1},\"http_req_duration\":{\"p(95)\":1000}}}"),1000);
        assertFalse(flat.latencyObjectiveMet());assertTrue(flat.failureRate().isEmpty());
    }
    @Test void emptyMalformedAndEntityReportsFailClosed() {
        assertThrows(IllegalArgumentException.class,()->AdvancedMeasurementsParser.coverage(bytes("<report/>")));
        assertThrows(IllegalArgumentException.class,()->AdvancedMeasurementsParser.mutations(bytes("<mutations/>")));
        assertThrows(IllegalArgumentException.class,()->AdvancedMeasurementsParser.coverage(bytes("<!DOCTYPE report [<!ENTITY denied SYSTEM 'file:///definitely-not-a-real-file'>]><report>&denied;</report>")));
        assertThrows(IllegalArgumentException.class,()->AdvancedMeasurementsParser.load(bytes("{\"metrics\":{\"http_reqs\":{\"count\":0},\"http_req_duration\":{\"p(95)\":0}}}"),1000));
        assertThrows(IllegalArgumentException.class,()->AdvancedMeasurementsParser.load(bytes("{}"),Double.NaN));
        assertThrows(IllegalArgumentException.class,()->AdvancedMeasurementsParser.load(bytes("{\"metrics\":{\"http_reqs\":{\"count\":18446744073709551666},\"http_req_duration\":{\"p(95)\":1}}}"),1000));
        assertThrows(IllegalArgumentException.class,()->AdvancedMeasurementsParser.load(bytes("{} {}"),1000));
        assertThrows(IllegalArgumentException.class,()->AdvancedMeasurementsParser.load(bytes("   "),1000));
    }
}
