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
        @ActivityMethod void cleanupSource(String scanId);
    }
    class Implementation implements ScanWorkflow {
        private boolean cancelled;
        private final Activities activity=Workflow.newActivityStub(Activities.class,ActivityOptions.newBuilder()
            .setStartToCloseTimeout(Duration.ofMinutes(3)).setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(2).build()).build());
        private final Activities cleanup=Workflow.newActivityStub(Activities.class,ActivityOptions.newBuilder().setStartToCloseTimeout(Duration.ofSeconds(30)).setScheduleToCloseTimeout(Duration.ofMinutes(30)).setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(20).setInitialInterval(Duration.ofSeconds(5)).setMaximumInterval(Duration.ofMinutes(1)).build()).build());
        public void cancel() { cancelled=true; }
        public String run(String id) {
            String state;
            try {
                if(!cancelled) activity.inspect(id);
                state=cancelled ? "CANCELLED" : "COMPLETED";
            } catch(io.temporal.failure.ActivityFailure failure) {
                state=cancelled ? "CANCELLED" : "FAILED";
            }
            if(Workflow.getVersion("source-parser-cleanup-v1",Workflow.DEFAULT_VERSION,1)==1)cleanup.cleanupSource(id);
            return activity.finish(id,cancelled?"CANCELLED":state);
        }
    }
}
