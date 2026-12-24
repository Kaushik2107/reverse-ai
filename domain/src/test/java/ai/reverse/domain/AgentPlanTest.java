package ai.reverse.domain;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AgentPlanTest {
    private final UUID evidence=UUID.randomUUID();
    private AgentPlan.Task task(String id,List<String> dependencies,String capability,UUID ref) {return new AgentPlan.Task(id,"INVESTIGATION",capability,dependencies,"symbol",List.of(ref),100,10);}
    @Test void ordersRealDependenciesAndRejectsCyclesAndUnknownCapabilities() {
        var a=task("a",List.of(),"retrieval.lexical.v1",evidence);var b=task("b",List.of("a"),"java.static.literal.v1",evidence);
        assertEquals(List.of(a,b),new AgentPlan("Investigate evidenced expression",List.of(b,a)).validateAndOrder(Set.of(evidence)));
        assertThrows(IllegalArgumentException.class,()->new AgentPlan("test",List.of(task("a",List.of("a"),"retrieval.lexical.v1",evidence))).validateAndOrder(Set.of(evidence)));
        assertThrows(IllegalArgumentException.class,()->new AgentPlan("test",List.of(task("a",List.of(),"shell.exec",evidence))).validateAndOrder(Set.of(evidence)));
        assertThrows(IllegalArgumentException.class,()->new AgentPlan("test",List.of(task("a",List.of(),"retrieval.lexical.v1",UUID.randomUUID()))).validateAndOrder(Set.of(evidence)));
    }
}
