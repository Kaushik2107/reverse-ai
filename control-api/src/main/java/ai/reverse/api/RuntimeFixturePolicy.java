package ai.reverse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Operator-managed fixture manifest, never supplied by a scan request or model. */
@Component
class RuntimeFixturePolicy {
    record Manifest(String fixture,String sourceCommit,String imageId,String capability,String policy,String toolVersion) {}
    private final boolean enabled;private final Path path;private final ObjectMapper json;
    RuntimeFixturePolicy(@Value("${app.runtime-fixture.enabled:false}") boolean enabled,@Value("${app.runtime-fixture.manifest:.tools/runtime-images.json}") String path,ObjectMapper json){this.enabled=enabled;this.path=Path.of(path);this.json=json;}
    boolean available(){return enabled && Files.isRegularFile(path);}
    Manifest authorize(String fixture,String commit) {
        if(!available())throw new IllegalStateException("TRUSTED_RUNTIME_UNAVAILABLE");
        try {
            if(Files.size(path)>8192)throw new IllegalArgumentException("FIXTURE_MANIFEST_BUDGET");
            var manifest=json.readValue(Files.readString(path),Manifest.class);
            if(!"runtime_booking".equals(manifest.fixture()) || !"booking.quantity.v1".equals(manifest.capability()) || !"TRUSTED_FIXTURE_V1".equals(manifest.policy())
                || !"rest-assured/7.0.1".equals(manifest.toolVersion()) || manifest.imageId()==null || !manifest.imageId().matches("sha256:[0-9a-f]{64}")
                || manifest.sourceCommit()==null || !manifest.sourceCommit().matches("[0-9a-f]{40}") || !manifest.fixture().equals(fixture) || !manifest.sourceCommit().equals(commit))
                throw new IllegalArgumentException("RUNTIME_FIXTURE_NOT_APPROVED");
            return manifest;
        }catch(java.io.IOException unavailable){throw new IllegalStateException("TRUSTED_RUNTIME_UNAVAILABLE");}
    }
}
