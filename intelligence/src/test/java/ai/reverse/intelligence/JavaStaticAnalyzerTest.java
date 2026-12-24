package ai.reverse.intelligence;
import com.github.javaparser.StaticJavaParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class JavaStaticAnalyzerTest {
    private final JavaStaticAnalyzer analyzer=new JavaStaticAnalyzer();
    @Test void realAstDetectsRulesAndCleanControls() {
        var defective=StaticJavaParser.parse("class A { int f() {return 7/0;} int[] g(){return new int[-1];} }");
        var issues=analyzer.analyze(defective);
        assertEquals(2,issues.size());
        assertTrue(issues.stream().allMatch(i->i.verificationMethod().equals("STATIC") && i.startLine()==1));
        var clean=StaticJavaParser.parse("class A { int f() {return 7/1;} int[] g(){return new int[1];} }");
        assertTrue(analyzer.analyze(clean).isEmpty());
    }
    @Test void noStringCommentOrFloatFalsePositive() {
        var clean=StaticJavaParser.parse("class A { String text=\"7/0 new int[-1]\"; /* 7/0 */ double value=7.0/0; }");
        assertTrue(analyzer.analyze(clean).isEmpty());
    }
}
