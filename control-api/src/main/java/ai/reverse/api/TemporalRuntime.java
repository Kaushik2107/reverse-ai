package ai.reverse.api;
import io.temporal.client.*;
import io.temporal.serviceclient.*;
import io.temporal.worker.*;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name="app.temporal.enabled",havingValue="true")
class TemporalRuntime {
    @Bean(destroyMethod="shutdown") WorkflowServiceStubs service(@Value("${TEMPORAL_ADDRESS:localhost:7233}") String address) {
        return WorkflowServiceStubs.newServiceStubs(WorkflowServiceStubsOptions.newBuilder().setTarget(address).build());
    }
    @Bean WorkflowClient client(WorkflowServiceStubs service) { return WorkflowClient.newInstance(service); }
    @Bean(destroyMethod="shutdown") WorkerFactory workers(WorkflowClient client,StaticScanActivities activities,AgentActivities agents,RuntimeActivities runtime,WebActivities web,QaActivities qa) {
        var factory=WorkerFactory.newInstance(client);
        var worker=factory.newWorker("reverse-ai-static-v1",WorkerOptions.newBuilder().setMaxConcurrentActivityExecutionSize(2).build());
        worker.registerWorkflowImplementationTypes(ScanWorkflow.Implementation.class);
        worker.registerWorkflowImplementationTypes(AgentWorkflow.Implementation.class);
        worker.registerWorkflowImplementationTypes(RuntimeScanWorkflow.Implementation.class);
        worker.registerWorkflowImplementationTypes(WebScanWorkflow.Implementation.class);
        worker.registerWorkflowImplementationTypes(QaScanWorkflow.Implementation.class);
        worker.registerActivitiesImplementations(activities,agents);
        var sandbox=factory.newWorker("reverse-ai-runtime-v1",WorkerOptions.newBuilder().setMaxConcurrentActivityExecutionSize(1).build());
        sandbox.registerActivitiesImplementations(runtime,web,qa);factory.start(); return factory;
    }
    @Bean Reconcile reconcile(WorkflowClient client,JdbcTemplate db) { return new Reconcile(client,db); }
    static class Reconcile {
        private final WorkflowClient client; private final JdbcTemplate db;
        Reconcile(WorkflowClient client,JdbcTemplate db) {this.client=client;this.db=db;}
        @Scheduled(fixedDelay=5000) public void starts() {
            // Reconcile durable start intent only. Temporal remains the task scheduler.
            for(UUID id:db.query("select id from scans where status in ('QUEUED','CANCEL_REQUESTED') order by created_at limit 20",(rs,n)->rs.getObject(1,UUID.class))) {
                try {
                    if("TRUSTED_QA".equals(db.queryForObject("select configuration->>'profile' from scans where id=?",String.class,id))){
                        var flow=client.newWorkflowStub(QaScanWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("scan-"+id).setTaskQueue("reverse-ai-static-v1").build());
                        WorkflowClient.start(flow::run,id.toString());continue;
                    }
                    if("TRUSTED_WEB".equals(db.queryForObject("select configuration->>'profile' from scans where id=?",String.class,id))){
                        var flow=client.newWorkflowStub(WebScanWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("scan-"+id).setTaskQueue("reverse-ai-static-v1").build());
                        WorkflowClient.start(flow::run,id.toString());continue;
                    }
                    if("TRUSTED_FIXTURE".equals(db.queryForObject("select configuration->>'profile' from scans where id=?",String.class,id))){
                        var flow=client.newWorkflowStub(RuntimeScanWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("scan-"+id).setTaskQueue("reverse-ai-static-v1").build());
                        WorkflowClient.start(flow::run,id.toString());continue;
                    }
                    var flow=client.newWorkflowStub(ScanWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("scan-"+id).setTaskQueue("reverse-ai-static-v1").build());
                    WorkflowClient.start(flow::run,id.toString());
                } catch(WorkflowExecutionAlreadyStarted duplicate) { /* durable idempotent workflow ID */ }
                catch(RuntimeException unavailable) { return; }
            }
            for(UUID id:db.query("select id from agent_plans where execution_status in ('QUEUED','CANCEL_REQUESTED') order by created_at limit 20",(rs,n)->rs.getObject(1,UUID.class))) {
                try {
                    var flow=client.newWorkflowStub(AgentWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("plan-"+id).setTaskQueue("reverse-ai-static-v1").build());
                    WorkflowClient.start(flow::execute,id.toString());
                }catch(WorkflowExecutionAlreadyStarted duplicate){ }
                catch(RuntimeException unavailable){return;}
            }
        }
    }
}
