package ai.reverse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class QaFixturePolicyTest {
    @TempDir Path directory;
    @Test void explicitEnablementAndExactSourceAreRequired()throws Exception {
        var json=new ObjectMapper();Path manifest=directory.resolve("qa.json");
        var value=new HashMap<String,String>(Map.of("fixture","qa_booking","sourceCommit","a".repeat(40),"imageId","sha256:"+"b".repeat(64),"proxyImageId","sha256:5d3dae09bc185dcc5ff6cf43abf6062a4a720aff0c4306a471e773acdcd107aa","policy","TRUSTED_FIXTURE_V1","capability","booking.qa.v1"));
        Files.writeString(manifest,json.writeValueAsString(value));
        assertFalse(new QaFixturePolicy(false,manifest.toString(),json).available());
        var policy=new QaFixturePolicy(true,manifest.toString(),json);assertTrue(policy.available());
        assertEquals("a".repeat(40),policy.authorize("qa_booking","a".repeat(40)).sourceCommit());
        assertThrows(IllegalArgumentException.class,()->policy.authorize("qa_booking","c".repeat(40)));
        assertThrows(IllegalArgumentException.class,()->policy.authorize("runtime_booking","a".repeat(40)));
        value.put("proxyImageId","sha256:"+"d".repeat(64));Files.writeString(manifest,json.writeValueAsString(value));
        assertFalse(policy.available());assertThrows(IllegalArgumentException.class,()->policy.authorize("qa_booking","a".repeat(40)));
    }
}
