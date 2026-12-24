package ai.reverse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class QaFixturePolicy {
    record Manifest(String fixture,String sourceCommit,String imageId,String proxyImageId,String policy,String capability) {}
    private final boolean enabled;private final Path path;private final ObjectMapper json;
    QaFixturePolicy(@Value("${app.runtime-fixture.enabled:false}") boolean enabled,@Value("${app.qa-fixture.manifest:.tools/qa-images.json}") String path,ObjectMapper json){this.enabled=enabled;this.path=Path.of(path);this.json=json;}
    boolean available(){try{authorize(null,null);return true;}catch(Exception unavailable){return false;}}
    Manifest authorize(String fixture,String commit){
        if(!enabled || !Files.isRegularFile(path))throw new IllegalStateException("TRUSTED_QA_UNAVAILABLE");
        try {
            if(Files.size(path)>8192)throw new IllegalStateException("QA_MANIFEST_BUDGET");
            var value=json.readValue(Files.readString(path),Manifest.class);
            if(!"qa_booking".equals(value.fixture()) || !"booking.qa.v1".equals(value.capability()) || !"TRUSTED_FIXTURE_V1".equals(value.policy())
                || value.sourceCommit()==null || !value.sourceCommit().matches("[0-9a-f]{40}") || value.imageId()==null || !value.imageId().matches("sha256:[0-9a-f]{64}")
                || !"sha256:5d3dae09bc185dcc5ff6cf43abf6062a4a720aff0c4306a471e773acdcd107aa".equals(value.proxyImageId())
                || fixture!=null && !fixture.equals(value.fixture()) || commit!=null && !commit.equals(value.sourceCommit()))throw new IllegalArgumentException("QA_FIXTURE_NOT_APPROVED");
            return value;
        }catch(java.io.IOException failure){throw new IllegalStateException("TRUSTED_QA_UNAVAILABLE");}
    }
}
