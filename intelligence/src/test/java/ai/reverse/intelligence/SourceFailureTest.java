package ai.reverse.intelligence;
import java.nio.file.*;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class SourceFailureTest {
    @TempDir Path directory;
    @Test void malformedAndInvalidEncodingAreExplicitAndSizeBounded() throws Exception {
        try(var git=Git.init().setDirectory(directory.toFile()).call()) {
            Files.writeString(directory.resolve("Broken.java"),"class { invalid");
            Files.write(directory.resolve("Encoding.java"),new byte[]{(byte)0xff,(byte)0xfe});
            git.add().addFilepattern(".").call();
            String sha=git.commit().setMessage("synthetic source failures").setAuthor("Fixture","fixture@example.invalid").call().name();
            var reader=new PinnedSourceReader();
            var result=reader.inspect(directory.resolve(".git"),sha,new PinnedSourceReader.Limits(10,1000,1000),()->false);
            assertEquals("PARSE_FAILED",result.files().get(0).status());
            assertEquals("INVALID_UTF8",result.files().get(1).status());
            assertTrue(result.files().stream().allMatch(f->f.symbols().isEmpty()));
            assertThrows(java.io.IOException.class,()->reader.inspect(directory.resolve(".git"),sha,new PinnedSourceReader.Limits(10,1,1),()->false));
        }
    }
}
