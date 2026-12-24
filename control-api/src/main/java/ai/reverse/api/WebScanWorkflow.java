package ai.reverse.api;

import io.temporal.activity.*;
import io.temporal.workflow.*;
import io.temporal.common.RetryOptions;
import java.time.Duration;

@WorkflowInterface
public interface WebScanWorkflow {
    @WorkflowMethod String run(String scanId);
    @SignalMethod void cancel();
    @ActivityInterface interface Activities {
        @ActivityMethod void webAttempt(String scanId,String attempt);
        @ActivityMethod void webVerdict(String scanId);
    }
    class Implementation implements WebScanWorkflow {
        private boolean cancelled;
        public void cancel(){cancelled=true;}
        private final ScanWorkflow.Activities source=Workflow.newActivityStub(ScanWorkflow.Activities.class,ActivityOptions.newBuilder().setStartToCloseTimeout(Duration.ofMinutes(3)).setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(2).build()).build());
        private final Activities checks=Workflow.newActivityStub(Activities.class,ActivityOptions.newBuilder().setTaskQueue("reverse-ai-runtime-v1").setStartToCloseTimeout(Duration.ofSeconds(150)).setScheduleToCloseTimeout(Duration.ofSeconds(150)).setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(1).build()).build());
        private final RuntimeScanWorkflow.Activities cleanup=Workflow.newActivityStub(RuntimeScanWorkflow.Activities.class,ActivityOptions.newBuilder().setTaskQueue("reverse-ai-runtime-v1").setStartToCloseTimeout(Duration.ofSeconds(60)).setScheduleToCloseTimeout(Duration.ofMinutes(30)).setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(20).setInitialInterval(Duration.ofSeconds(5)).setMaximumInterval(Duration.ofMinutes(1)).build()).build());
        public String run(String id){
            String desired="COMPLETED";boolean discovered=false;
            try{
                if(!cancelled){source.inspect(id);discovered=true;}
                for(String attempt:new String[]{"WEB_1","WEB_2","WEB_CONTROL","SCHEMA_1","SCHEMA_2","SCHEMA_CONTROL","DEPENDENCIES"})if(!cancelled)checks.webAttempt(id,attempt);
                if(!cancelled)checks.webVerdict(id);
            }catch(io.temporal.failure.ActivityFailure failure){desired=discovered?"PARTIAL":"FAILED";}
            cleanup.cleanup(id);return source.finish(id,cancelled?"CANCELLED":desired);
        }
    }
}
