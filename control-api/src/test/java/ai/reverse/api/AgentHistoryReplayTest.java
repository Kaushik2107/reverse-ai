package ai.reverse.api;

import org.junit.jupiter.api.Test;
import io.temporal.testing.WorkflowReplayer;

/** History captured from a real, completed synthetic Gemini/Temporal plan before budget enforcement. */
class AgentHistoryReplayTest {
    @Test void previousWorkflowHistoryRemainsReplayable() throws Exception {
        WorkflowReplayer.replayWorkflowExecutionFromResource("temporal/agent-pre-budget-history.json",AgentWorkflow.Implementation.class);
    }
}
