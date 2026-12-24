package ai.reverse.api;

import ai.reverse.domain.AgentPlan;
import io.temporal.client.WorkflowOptions;
import io.temporal.testing.TestWorkflowEnvironment;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AgentDeadlineTest {
    /** Deliberately slow test-only activity; never registered by application workers. */
    public static class SlowActivities implements AgentWorkflow.Activities {
        public AgentPlan load(String id) {
            return new AgentPlan("Synthetic deadline control",List.of(new AgentPlan.Task("slow","INVESTIGATION","retrieval.lexical.v1",List.of(),"control",List.of(UUID.randomUUID()),100,1)));
        }
        public boolean task(String plan,String task) {
            try {Thread.sleep(2000);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
            return true;
        }
        public String terminal(String plan,String status){return status;}
    }
    @Test void lateActivitySuccessCannotTurnTimedOutWorkflowIntoSuccess() {
        try(var env=TestWorkflowEnvironment.newInstance()) {
            var worker=env.newWorker("deadline-test-only");
            worker.registerWorkflowImplementationTypes(AgentWorkflow.Implementation.class);
            worker.registerActivitiesImplementations(new SlowActivities());env.start();
            var flow=env.getWorkflowClient().newWorkflowStub(AgentWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("deadline-control").setTaskQueue("deadline-test-only").build());
            assertEquals("FAILED",flow.execute(UUID.randomUUID().toString()));
            assertTrue(env.getWorkflowClient().fetchHistory("deadline-control").getEvents().stream().anyMatch(event->event.hasActivityTaskTimedOutEventAttributes()));
        }
    }
}
