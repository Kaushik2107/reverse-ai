package ai.reverse.intelligence;
import java.nio.file.*;
import java.util.*;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class IncrementalSourceTest {
    @TempDir Path directory;
    @Test void unchangedBlobsAreReusedWhileDeleteRenameAndChangedEvidenceStayExact()throws Exception {
        var values=new HashMap<String,PinnedSourceReader.FileEvidence>();
        var cache=new PinnedSourceReader.Cache(){public Optional<PinnedSourceReader.FileEvidence> get(String object,String extension,String version){return Optional.ofNullable(values.get(object+extension+version));}public void put(PinnedSourceReader.FileEvidence file){values.put(file.gitObjectId()+PinnedSourceReader.extension(file.path())+file.toolVersion(),file);}};
        try(var git=Git.init().setDirectory(directory.toFile()).call()){
            Files.writeString(directory.resolve("A.java"),"class A { int a(){return 1/0;} }");Files.writeString(directory.resolve("B.java"),"class B { int b(){return 2;} }");
            git.add().addFilepattern(".").call();String first=git.commit().setMessage("first").setAuthor("Fixture","fixture@example.invalid").call().name();
            var reader=new PinnedSourceReader(null,cache);var limits=new PinnedSourceReader.Limits(10,10000,10000);
            assertEquals(0,reader.inspect(directory.resolve(".git"),first,limits,()->false).reusedFiles());
            Files.move(directory.resolve("A.java"),directory.resolve("Renamed.java"));Files.delete(directory.resolve("B.java"));Files.writeString(directory.resolve("C.java"),"class C { int c(){return 3;} }");
            git.add().addFilepattern(".").call();git.add().setUpdate(true).addFilepattern(".").call();String next=git.commit().setMessage("next").setAuthor("Fixture","fixture@example.invalid").call().name();
            var actual=reader.inspect(directory.resolve(".git"),next,limits,()->false);var full=new PinnedSourceReader().inspect(directory.resolve(".git"),next,limits,()->false);
            assertEquals(1,actual.reusedFiles());assertEquals(full.manifestHash(),actual.manifestHash());assertEquals(full.files(),actual.files());
            assertEquals(List.of("C.java","Renamed.java"),actual.files().stream().map(PinnedSourceReader.FileEvidence::path).toList());
            assertEquals(1,actual.files().getLast().issues().size());
        }
    }
    @Test void reverseImpactIsBoundedAndIncludesExplicitDependents(){
        var graph=Map.of("a",Set.of("b"),"b",Set.of("c"),"c",Set.<String>of(),"unrelated",Set.<String>of());
        assertEquals(Set.of("c","b","a"),SourceImpact.affected(graph,Set.of("c"),2,10));
        assertEquals(Set.of("c","b"),SourceImpact.affected(graph,Set.of("c"),1,10));
        assertEquals(1,SourceImpact.affected(graph,Set.of("c"),3,1).size());
    }
}
