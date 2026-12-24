package ai.reverse.intelligence;
import java.nio.file.*;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class SourceMaskingTest {
    @TempDir Path root;
    @Test void masksLiteralAndCommentBeforePersistableChunk() throws Exception {
        try(var git=Git.init().setDirectory(root.toFile()).call()) {
            Files.writeString(root.resolve("Example.java"),"class Example {\n String value() {\n // private-comment-marker\n return \"synthetic-private-marker\";\n }\n}\n");
            git.add().addFilepattern(".").call();String commit=git.commit().setAuthor("Fixture","fixture@example.invalid").setMessage("synthetic masking control").call().name();
            var snapshot=new PinnedSourceReader().inspect(root.resolve(".git"),commit,new PinnedSourceReader.Limits(10,10000,10000),()->false);
            var chunk=snapshot.files().get(0).chunks().get(0);
            assertEquals(2,chunk.startLine());assertEquals(5,chunk.endLine());
            assertFalse(chunk.text().contains("synthetic-private-marker"));assertFalse(chunk.text().contains("private-comment-marker"));
            assertTrue(chunk.text().contains("return"));assertFalse(chunk.truncated());
        }
    }
}
