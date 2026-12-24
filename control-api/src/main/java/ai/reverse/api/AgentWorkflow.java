package ai.reverse.api;
import ai.reverse.domain.AgentPlan;
import io.temporal.activity.*;
import io.temporal.workflow.*;
import io.temporal.common.RetryOptions;
import java.time.Duration;
import java.util.*;

@WorkflowInterface
public interface AgentWorkflow {
    @WorkflowMethod String execute(String planId);
    @SignalMethod void cancel();
    @ActivityInterface interface Activities {
        @ActivityMethod AgentPlan load(String planId);
        @ActivityMethod boolean task(String planId,String taskId);
        @ActivityMethod String terminal(String planId,String status);
    }
    class Implementation implements AgentWorkflow {
        private boolean cancelled;
        public void cancel(){cancelled=true;}
        private final Activities activities=Workflow.newActivityStub(Activities.class,ActivityOptions.newBuilder().setStartToCloseTimeout(Duration.ofSeconds(70))
            .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(2).build()).build());
        public String execute(String planId) {
            try{return run(planId);}catch(io.temporal.failure.ActivityFailure failure){return activities.terminal(planId,cancelled?"CANCELLED":"FAILED");}
        }
        private String run(String planId) {
            var plan=activities.load(planId);var completed=new HashSet<String>();var pending=new ArrayList<>(plan.tasks());
            boolean failed=false;
            while(!pending.isEmpty() && !failed && !cancelled) {
                var wave=pending.stream().filter(task->completed.containsAll(task.dependencies())).limit(2).toList();
                if(wave.isEmpty()) {failed=true;break;}
                var promises=new LinkedHashMap<AgentPlan.Task,Promise<Boolean>>();
                for(var task:wave)promises.put(task,Async.function(activities::task,planId,task.id()));
                for(var entry:promises.entrySet()) {
                    try {if(!entry.getValue().get())failed=true;else completed.add(entry.getKey().id());}
                    catch(io.temporal.failure.ActivityFailure failure){failed=true;}
                    pending.remove(entry.getKey());
                }
            }
            return activities.terminal(planId,cancelled?"CANCELLED":failed?"FAILED":"COMPLETED");
        }
    }
}
