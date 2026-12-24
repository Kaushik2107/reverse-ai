package ai.reverse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RuntimeFixturePolicyTest {
    @TempDir Path root;
    @Test void disabledRuntimeDoesNotAcceptEvenAnExistingManifest() throws Exception {
        Path path=root.resolve("manifest.json");Files.writeString(path,"{}");
        assertThrows(IllegalStateException.class,()->new RuntimeFixturePolicy(false,path.toString(),new ObjectMapper()).authorize("runtime_booking","a".repeat(40)));
    }
    @Test void onlyExactOwnedFixtureCommitImageAndCapabilityAreAccepted() throws Exception {
        var json=new ObjectMapper();Path path=root.resolve("manifest.json");
        var manifest=Map.of("fixture","runtime_booking","sourceCommit","a".repeat(40),"imageId","sha256:"+"b".repeat(64),"capability","booking.quantity.v1","policy","TRUSTED_FIXTURE_V1","toolVersion","rest-assured/7.0.1");
        Files.writeString(path,json.writeValueAsString(manifest));var policy=new RuntimeFixturePolicy(true,path.toString(),json);
        assertEquals(manifest.get("imageId"),policy.authorize("runtime_booking","a".repeat(40)).imageId());
        assertThrows(IllegalStateException.class,()->policy.authorizeWeb("runtime_booking","a".repeat(40)));
        var web=new java.util.HashMap<>(manifest);web.put("browserImageId","sha256:"+"c".repeat(64));web.put("advisoryImageId","sha256:"+"d".repeat(64));Files.writeString(path,json.writeValueAsString(web));
        assertEquals(web.get("browserImageId"),policy.authorizeWeb("runtime_booking","a".repeat(40)).browserImageId());
        assertThrows(IllegalArgumentException.class,()->policy.authorize("another_fixture","a".repeat(40)));
        assertThrows(IllegalArgumentException.class,()->policy.authorize("runtime_booking","c".repeat(40)));
        var invalid=new java.util.HashMap<>(manifest);invalid.put("capability","shell.exec");Files.writeString(path,json.writeValueAsString(invalid));
        assertThrows(IllegalArgumentException.class,()->policy.authorize("runtime_booking","a".repeat(40)));
    }
}
