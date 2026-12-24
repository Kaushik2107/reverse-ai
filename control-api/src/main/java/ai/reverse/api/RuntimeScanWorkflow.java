package ai.reverse.api;

import io.temporal.activity.*;
import io.temporal.workflow.*;
import io.temporal.common.RetryOptions;
import java.time.Duration;

@WorkflowInterface
public interface RuntimeScanWorkflow {
    @WorkflowMethod String run(String scanId);
    @SignalMethod void cancel();
    @ActivityInterface interface Activities {
        @ActivityMethod void attempt(String scanId,String attempt);
        @ActivityMethod void verdict(String scanId);
        @ActivityMethod void cleanup(String scanId);
    }
    class Implementation implements RuntimeScanWorkflow {
        private boolean cancelled;
        public void cancel(){cancelled=true;}
        private final ScanWorkflow.Activities source=Workflow.newActivityStub(ScanWorkflow.Activities.class,ActivityOptions.newBuilder().setStartToCloseTimeout(Duration.ofMinutes(3))
            .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(2).build()).build());
        private final Activities runtime=Workflow.newActivityStub(Activities.class,ActivityOptions.newBuilder().setTaskQueue("reverse-ai-runtime-v1").setStartToCloseTimeout(Duration.ofSeconds(75)).setScheduleToCloseTimeout(Duration.ofSeconds(75))
            .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(1).build()).build());
        private final Activities cleanup=Workflow.newActivityStub(Activities.class,ActivityOptions.newBuilder().setTaskQueue("reverse-ai-runtime-v1").setStartToCloseTimeout(Duration.ofSeconds(60)).setScheduleToCloseTimeout(Duration.ofMinutes(30))
            .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(20).setInitialInterval(Duration.ofSeconds(5)).setMaximumInterval(Duration.ofMinutes(1)).build()).build());
        public String run(String id) {
            String desired="COMPLETED";
            try {
                if(!cancelled)source.inspect(id);
                for(String attempt:new String[]{"REPRODUCE_1","REPRODUCE_2","CLEAN_CONTROL"})if(!cancelled)runtime.attempt(id,attempt);
                if(!cancelled)runtime.verdict(id);
            }catch(io.temporal.failure.ActivityFailure failure){desired="PARTIAL";}
            cleanup.cleanup(id);
            return source.finish(id,cancelled?"CANCELLED":desired);
        }
    }
}
