package ai.reverse.api;
import io.temporal.workflow.*;
import io.temporal.activity.*;
import io.temporal.common.RetryOptions;
import java.time.Duration;

@WorkflowInterface
public interface ScanWorkflow {
    @WorkflowMethod String run(String scanId);
    @SignalMethod void cancel();
    @ActivityInterface interface Activities {
        @ActivityMethod void inspect(String scanId);
        @ActivityMethod String finish(String scanId, String state);
    }
    class Implementation implements ScanWorkflow {
        private boolean cancelled;
        private final Activities activity=Workflow.newActivityStub(Activities.class,ActivityOptions.newBuilder()
            .setStartToCloseTimeout(Duration.ofMinutes(3)).setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(2).build()).build());
        public void cancel() { cancelled=true; }
        public String run(String id) {
            try {
                if(!cancelled) activity.inspect(id);
                String state=cancelled ? "CANCELLED" : "COMPLETED";
                return activity.finish(id,state);
            } catch(io.temporal.failure.ActivityFailure failure) {
                return activity.finish(id,cancelled ? "CANCELLED" : "FAILED");
            }
        }
    }
}
