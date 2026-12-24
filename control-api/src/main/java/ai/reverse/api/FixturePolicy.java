package ai.reverse.api;
import java.io.IOException;
import java.nio.file.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class FixturePolicy {
    private final String root;
    FixturePolicy(@Value("${app.fixture-root:}") String root) { this.root=root; }
    Path gitDirectory(String fixture) throws IOException {
        if(root.isBlank() || fixture==null || !fixture.matches("[A-Za-z0-9_-]{1,100}")) throw new IOException("FIXTURE_NOT_APPROVED");
        Path approved=Path.of(root).toRealPath();
        Path target=approved.resolve(fixture).resolve(".git").toRealPath();
        if(!target.startsWith(approved) || !Files.isDirectory(target)) throw new IOException("FIXTURE_NOT_APPROVED");
        return target;
    }
}
