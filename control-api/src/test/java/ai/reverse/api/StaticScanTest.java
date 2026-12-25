package ai.reverse.api;

import java.nio.file.*;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.temporal.client.*;
import io.temporal.testing.TestWorkflowEnvironment;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Import(StaticScanTest.TemporalTestConfig.class)
class StaticScanTest extends FoundationTest {
    static final Path ROOT;
    static { try {ROOT=Files.createTempDirectory("reverse-synthetic-fixtures-");}catch(Exception e){throw new ExceptionInInitializerError(e);} }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {registry.add("app.fixture-root",ROOT::toString);}
    @TestConfiguration static class TemporalTestConfig {
        @Bean(destroyMethod="close") TestWorkflowEnvironment temporalTest(StaticScanActivities activity,AgentActivities agents) {
            var env=TestWorkflowEnvironment.newInstance();
            var worker=env.newWorker("reverse-ai-static-v1");
            worker.registerWorkflowImplementationTypes(ScanWorkflow.Implementation.class);
            worker.registerWorkflowImplementationTypes(AgentWorkflow.Implementation.class);
            worker.registerActivitiesImplementations(activity,agents);env.start();return env;
        }
        @Bean WorkflowClient client(TestWorkflowEnvironment env){return env.getWorkflowClient();}
    }
    @Autowired WorkflowClient client;
    @Autowired AgentActivities agents;
    @Autowired RuntimeActivities runtime;
    @Autowired WebActivities web;
    @Autowired SourceIndexService indexer;
    @Autowired SourceParsers parsers;
    @Autowired TestWorkflowEnvironment environment;
    private final ObjectMapper mapper=new ObjectMapper();
    @Test void lostStartAcknowledgementRecoversWithoutDuplicateExecution()throws Exception {
        String fixture="outbox_"+UUID.randomUUID().toString().replace("-","");Path source=Files.createDirectories(ROOT.resolve(fixture));
        try(var git=Git.init().setDirectory(source.toFile()).call()){
            Files.writeString(source.resolve("A.java"),"class A {int value(){return 7/0;}}");git.add().addFilepattern(".").call();String commit=git.commit().setAuthor("Fixture","fixture@example.invalid").setMessage("Owned outbox fixture").call().name();
            UUID id=start(fixture,commit,"outbox");var dispatcher=new ScanDispatch(db,4);dispatcher.reconcileIntents();assertEquals(id,dispatcher.claim());
            var flow=client.newWorkflowStub(ScanWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("scan-"+id).setTaskQueue("reverse-ai-static-v1").build());
            environment.getWorkerFactory().suspendPolling();
            try{
                WorkflowClient.start(flow::run,id.toString());
                db.update("update scan_dispatch_outbox set lease_until=now()-interval '1 second' where scan_id=?",id);
                new TemporalRuntime.Reconcile(client,db).starts();
                assertEquals("SENT",db.queryForObject("select state from scan_dispatch_outbox where scan_id=?",String.class,id));
            }finally{environment.getWorkerFactory().resumePolling();WorkflowStub.fromTyped(flow).getResult(30,TimeUnit.SECONDS,String.class);}
            assertEquals("COMPLETED",WorkflowStub.fromTyped(flow).getResult(30,TimeUnit.SECONDS,String.class));
            assertEquals(1,db.queryForObject("select count(*) from findings where scan_id=?",Integer.class,id));
            assertEquals(2,db.queryForObject("select attempts from scan_dispatch_outbox where scan_id=?",Integer.class,id));
            String run=WorkflowStub.fromTyped(flow).getExecution().getRunId();
            db.update("update scan_dispatch_outbox set state='PENDING',next_attempt_at=now(),delivered_at=null where scan_id=?",id);
            new TemporalRuntime.Reconcile(client,db).starts();assertEquals(1,db.queryForObject("select count(*) from findings where scan_id=?",Integer.class,id));
            var described=client.getWorkflowServiceStubs().blockingStub().describeWorkflowExecution(io.temporal.api.workflowservice.v1.DescribeWorkflowExecutionRequest.newBuilder().setNamespace(client.getOptions().getNamespace()).setExecution(io.temporal.api.common.v1.WorkflowExecution.newBuilder().setWorkflowId("scan-"+id)).build());
            assertEquals(run,described.getWorkflowExecutionInfo().getExecution().getRunId());
        }
    }
    @Test void expiredQueuedDeadlineIsAuditedAndNeverReadsSource()throws Exception {
        String fixture="deadline_"+UUID.randomUUID().toString().replace("-","");Path source=Files.createDirectories(ROOT.resolve(fixture));
        try(var git=Git.init().setDirectory(source.toFile()).call()){
            Files.writeString(source.resolve("A.java"),"class A {int value(){return 7/0;}}");git.add().addFilepattern(".").call();String commit=git.commit().setAuthor("Fixture","fixture@example.invalid").setMessage("Owned deadline fixture").call().name();
            UUID id=start(fixture,commit,"deadline");db.update("update scans set deadline_at=now()-interval '1 second' where id=?",id);
            new TemporalRuntime.Reconcile(client,db).starts();var flow=client.newWorkflowStub(ScanWorkflow.class,"scan-"+id);
            assertEquals("CANCELLED",WorkflowStub.fromTyped(flow).getResult(30,TimeUnit.SECONDS,String.class));
            assertEquals("DEADLINE_EXCEEDED",db.queryForObject("select error_code from scans where id=?",String.class,id));
            assertEquals(0,db.queryForObject("select count(*) from scan_files where scan_id=?",Integer.class,id));
            assertEquals(1,db.queryForObject("select count(*) from security_audit where resource_id=? and action='SCAN_DEADLINE'",Integer.class,id));
        }
    }
    @Test void actualTemporalStaticScanCleanControlAndIdempotentEvidence() throws Exception {
        String fixture="fixture_"+UUID.randomUUID().toString().replace("-","");
        Path source=Files.createDirectories(ROOT.resolve(fixture));
        try(var git=Git.init().setDirectory(source.toFile()).call()) {
            Files.writeString(source.resolve("Example.java"),"class Example { int value() { return 7/0; } }");
            git.add().addFilepattern(".").call();
            String bad=git.commit().setAuthor("Fixture","fixture@example.invalid").setMessage("first").call().name();
            UUID badScan=start(fixture,bad,"seeded");
            new TemporalRuntime.Reconcile(client,db).starts();
            assertEquals("COMPLETED",WorkflowStub.fromTyped(client.newWorkflowStub(ScanWorkflow.class,"scan-"+badScan)).getResult(30,TimeUnit.SECONDS,String.class));
            io.temporal.testing.WorkflowReplayer.replayWorkflowExecution(client.fetchHistory("scan-"+badScan),ScanWorkflow.Implementation.class);
            assertEquals(1,db.queryForObject("select count(*) from findings where scan_id=?",Integer.class,badScan));
            mvc.perform(get("/api/v1/scans/"+badScan+"/retrieve?query=value&topK=5&maxCharacters=1000").with(httpBasic("alpha","test-only-alpha")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.results[0].path").value("Example.java")).andExpect(jsonPath("$.graphNeighborhood.length()").value(2)).andExpect(jsonPath("$.commit").value(bad));
            mvc.perform(get("/api/v1/scans/"+badScan+"/retrieve?query=value").with(httpBasic("beta","test-only-beta"))).andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/scans/"+badScan+"/retrieve?query=value&topK=100").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isBadRequest());
            mvc.perform(get("/api/v1/scans/"+badScan+"/retrieve?query=value&mode=UNKNOWN").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isBadRequest());
            mvc.perform(get("/api/v1/scans/"+badScan+"/retrieve?query=value&mode=LEXICAL&graph=false").with(httpBasic("alpha","test-only-alpha")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.graphNeighborhood.length()").value(0));
            mvc.perform(get("/api/v1/scans/"+badScan+"/graph").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk()).andExpect(jsonPath("$.nodes.length()").value(2));
            mvc.perform(post("/api/v1/scans/"+badScan+"/agent-plan").with(csrf()).with(httpBasic("alpha","test-only-alpha")).contentType("application/json").content("{\"query\":\"value\"}"))
                .andExpect(status().isForbidden());
            UUID chunkId=db.queryForObject("select id from code_chunks where scan_id=?",UUID.class,badScan);
            var firstTask=new ai.reverse.domain.AgentPlan.Task("retrieve","INVESTIGATION","retrieval.lexical.v1",java.util.List.of(),"value",java.util.List.of(chunkId),500,30);
            var secondTask=new ai.reverse.domain.AgentPlan.Task("verify","VERIFICATION","java.static.literal.v1",java.util.List.of("retrieve"),"value",java.util.List.of(chunkId),500,30);
            var plan=new ai.reverse.domain.AgentPlan("Check the cited expression",java.util.List.of(secondTask,firstTask));
            UUID planId=UUID.randomUUID();
            db.update("insert into agent_plans(id,tenant_id,scan_id,provider,model,plan,execution_status) values (?,?,?,'test-only','injected-test-plan',?::jsonb,'QUEUED')",planId,first,badScan,mapper.writeValueAsString(plan));
            var agentFlow=client.newWorkflowStub(AgentWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("plan-"+planId).setTaskQueue("reverse-ai-static-v1").build());
            assertEquals("COMPLETED",agentFlow.execute(planId.toString()));
            assertTrue(client.fetchHistory("plan-"+planId).getEvents().stream().filter(event->event.hasActivityTaskScheduledEventAttributes())
                .map(event->event.getActivityTaskScheduledEventAttributes()).anyMatch(activity->activity.getActivityType().getName().equals("Task")
                    && activity.getStartToCloseTimeout().getSeconds()==30 && activity.getScheduleToCloseTimeout().getSeconds()==30));
            assertEquals(2,db.queryForObject("select count(*) from agent_tasks where plan_id=? and status='SUCCEEDED'",Integer.class,planId));
            assertTrue(agents.task(planId.toString(),"verify"));
            assertEquals(2,db.queryForObject("select count(*) from agent_tasks where plan_id=?",Integer.class,planId));
            io.temporal.testing.WorkflowReplayer.replayWorkflowExecution(client.fetchHistory("plan-"+planId),AgentWorkflow.Implementation.class);
            mvc.perform(get("/api/v1/scans/"+badScan+"/findings").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].evidence.issue.rule").value("JAVA_INTEGRAL_ZERO_DIVISOR"));
            UUID finding=db.queryForObject("select id from findings where scan_id=?",UUID.class,badScan);
            mvc.perform(get("/api/v1/findings/"+finding).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.scan_id").value(badScan.toString()));
            mvc.perform(get("/api/v1/findings/"+finding).with(httpBasic("beta","test-only-beta"))).andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/scans/"+badScan+"/findings?limit=1&cursor="+finding).with(httpBasic("alpha","test-only-alpha")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(get("/api/v1/scans/"+badScan+"/files?limit=1&cursor=Example.java").with(httpBasic("alpha","test-only-alpha")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(get("/api/v1/scans/"+badScan+"/findings?limit=101").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isBadRequest());
            mvc.perform(get("/api/v1/scans/"+badScan+"/export").with(httpBasic("beta","test-only-beta"))).andExpect(status().isNotFound());
            var activity=new StaticScanActivities(db,mapper,new FixturePolicy(ROOT.toString()),new org.springframework.jdbc.support.JdbcTransactionManager(db.getDataSource()),indexer,parsers);
            activity.inspect(badScan.toString()); activity.finish(badScan.toString(),"COMPLETED");
            assertEquals(1,db.queryForObject("select count(*) from findings where scan_id=?",Integer.class,badScan));
            Files.writeString(source.resolve("Example.java"),"class Example { int value() { return 7/1; } }");
            git.add().addFilepattern(".").call();
            String clean=git.commit().setAuthor("Fixture","fixture@example.invalid").setMessage("second").call().name();
            UUID cleanScan=start(fixture,clean,"clean");new TemporalRuntime.Reconcile(client,db).starts();
            assertEquals("COMPLETED",WorkflowStub.fromTyped(client.newWorkflowStub(ScanWorkflow.class,"scan-"+cleanScan)).getResult(30,TimeUnit.SECONDS,String.class));
            assertEquals(0,db.queryForObject("select count(*) from findings where scan_id=?",Integer.class,cleanScan));
            git.rm().addFilepattern("Example.java").call();
            Files.writeString(source.resolve("Other.java"),"class Other { int replacement() { return 3; } }");git.add().addFilepattern(".").call();
            String changed=git.commit().setAuthor("Fixture","fixture@example.invalid").setMessage("third").call().name();
            UUID changedScan=start(fixture,changed,"deleted");new TemporalRuntime.Reconcile(client,db).starts();
            assertEquals("COMPLETED",WorkflowStub.fromTyped(client.newWorkflowStub(ScanWorkflow.class,"scan-"+changedScan)).getResult(30,TimeUnit.SECONDS,String.class));
            mvc.perform(get("/api/v1/scans/"+changedScan+"/retrieve?query=value").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk()).andExpect(jsonPath("$.results.length()").value(0));
        }
    }
    @Test void cancellationAndScopeDenial() throws Exception {
        mvc.perform(post("/api/v1/projects/"+project+"/scope-grants").with(csrf()).with(httpBasic("alpha","test-only-alpha"))
            .contentType("application/json").content("{\"fixture\":\"../escape\",\"commit\":\""+"a".repeat(40)+"\"}" )).andExpect(status().isForbidden());
        String fixture="cancel_"+UUID.randomUUID().toString().replace("-","");
        Path source=Files.createDirectories(ROOT.resolve(fixture));
        try(var git=Git.init().setDirectory(source.toFile()).call()) {
            Files.writeString(source.resolve("A.java"),"class A {}");git.add().addFilepattern(".").call();
            String commit=git.commit().setAuthor("Fixture","fixture@example.invalid").setMessage("synthetic").call().name();
            UUID id=start(fixture,commit,"cancel");
            mvc.perform(post("/api/v1/scans/"+id+"/cancel").header("Idempotency-Key","cancel").with(csrf()).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk());
            var flow=client.newWorkflowStub(ScanWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("scan-"+id).setTaskQueue("reverse-ai-static-v1").build());
            assertEquals("CANCELLED",flow.run(id.toString()));
            assertEquals("CANCELLED",db.queryForObject("select status from scans where id=?",String.class,id));
            assertEquals(0,db.queryForObject("select count(*) from findings where scan_id=?",Integer.class,id));
        }
    }
    UUID start(String fixture,String commit,String key) throws Exception {
        String grant=mvc.perform(post("/api/v1/projects/"+project+"/scope-grants").with(csrf()).with(httpBasic("alpha","test-only-alpha"))
            .contentType("application/json").content(mapper.writeValueAsString(java.util.Map.of("fixture",fixture,"commit",commit))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String request=mapper.writeValueAsString(java.util.Map.of("scopeGrantId",mapper.readTree(grant).get("id").asText()));
        var result=mvc.perform(post("/api/v1/projects/"+project+"/scans").header("Idempotency-Key",key).with(csrf()).with(httpBasic("alpha","test-only-alpha"))
            .contentType("application/json").content(request)).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(mapper.readTree(result).get("id").asText());
    }
    @Test void parseFailuresProduceImmutablePartialResults() throws Exception {
        String fixture="partial_"+UUID.randomUUID().toString().replace("-","");Path source=Files.createDirectories(ROOT.resolve(fixture));
        try(var git=Git.init().setDirectory(source.toFile()).call()) {
            Files.writeString(source.resolve("Good.java"),"class Good {int value(){return 1/0;}}");
            Files.writeString(source.resolve("Broken.java"),"class { invalid");git.add().addFilepattern(".").call();
            String commit=git.commit().setAuthor("Fixture","fixture@example.invalid").setMessage("synthetic partial control").call().name();
            UUID id=start(fixture,commit,"partial");
            var flow=client.newWorkflowStub(ScanWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("scan-"+id).setTaskQueue("reverse-ai-static-v1").build());
            assertEquals("PARTIAL",flow.run(id.toString()));
            mvc.perform(post("/api/v1/scans/"+id+"/cancel").header("Idempotency-Key","cancel-partial").with(csrf()).with(httpBasic("alpha","test-only-alpha")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PARTIAL"));
            mvc.perform(get("/api/v1/scans/"+id+"/coverage").with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk()).andExpect(jsonPath("$.staticFiles.parse_failed").value(1));
        }
    }
    @Test void cancelledAndInvalidPlansNeverDispatchCapabilities() throws Exception {
        String fixture="plans_"+UUID.randomUUID().toString().replace("-","");Path source=Files.createDirectories(ROOT.resolve(fixture));
        try(var git=Git.init().setDirectory(source.toFile()).call()) {
            Files.writeString(source.resolve("A.java"),"class A {int value(){return 1/0;}}");git.add().addFilepattern(".").call();
            String commit=git.commit().setAuthor("Fixture","fixture@example.invalid").setMessage("synthetic").call().name();
            UUID scan=start(fixture,commit,"plan-control");
            var scanner=client.newWorkflowStub(ScanWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("scan-"+scan).setTaskQueue("reverse-ai-static-v1").build());
            assertEquals("COMPLETED",scanner.run(scan.toString()));
            UUID evidence=db.queryForObject("select id from code_chunks where scan_id=?",UUID.class,scan);
            for(boolean invalid:new boolean[]{false,true}) {
                var task=new ai.reverse.domain.AgentPlan.Task("control","INVESTIGATION",invalid?"shell.exec":"retrieval.lexical.v1",java.util.List.of(),"value",java.util.List.of(evidence),100,10);
                var plan=new ai.reverse.domain.AgentPlan("Explicit test-only policy control",java.util.List.of(task));UUID id=UUID.randomUUID();
                db.update("insert into agent_plans(id,tenant_id,scan_id,provider,model,plan) values (?,?,?,'test-only','injected-test-plan',?::jsonb)",id,first,scan,mapper.writeValueAsString(plan));
                if(!invalid)mvc.perform(post("/api/v1/scans/"+scan+"/agent-plan/"+id+"/cancel").header("Idempotency-Key","cancel-plan").with(csrf()).with(httpBasic("alpha","test-only-alpha"))).andExpect(status().isOk());
                var flow=client.newWorkflowStub(AgentWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("plan-"+id).setTaskQueue("reverse-ai-static-v1").build());
                assertEquals(invalid?"FAILED":"CANCELLED",flow.execute(id.toString()));
                assertEquals("SKIPPED",db.queryForObject("select status from agent_tasks where plan_id=?",String.class,id));
                assertEquals(0,db.queryForObject("select count(*) from agent_tasks where plan_id=? and status='SUCCEEDED'",Integer.class,id));
            }
        }
    }
    @Test void expiredScopeIsDeniedAgainAtActivityDispatch() throws Exception {
        String fixture="expiry_"+UUID.randomUUID().toString().replace("-","");
        Path source=Files.createDirectories(ROOT.resolve(fixture));
        try(var git=Git.init().setDirectory(source.toFile()).call()) {
            Files.writeString(source.resolve("A.java"),"class A {int f(){return 1/0;}}");git.add().addFilepattern(".").call();
            String commit=git.commit().setAuthor("Fixture","fixture@example.invalid").setMessage("synthetic").call().name();
            UUID id=start(fixture,commit,"expired");
            mvc.perform(post("/api/v1/projects/"+project+"/scans").header("Idempotency-Key","runtime-denied").with(csrf()).with(httpBasic("alpha","test-only-alpha"))
                .contentType("application/json").content(mapper.writeValueAsString(java.util.Map.of("scopeGrantId",db.queryForObject("select scope_grant_id from scans where id=?",UUID.class,id),"profile","TRUSTED_FIXTURE"))))
                .andExpect(status().isForbidden());
            db.update("update scope_grants set expires_at=now()-interval '1 second' where id=(select scope_grant_id from scans where id=?)",id);
            var runtimeDenied=assertThrows(io.temporal.failure.ApplicationFailure.class,()->runtime.attempt(id.toString(),"REPRODUCE_1"));
            assertEquals("SCOPE_DENIED",runtimeDenied.getType());
            var webDenied=assertThrows(io.temporal.failure.ApplicationFailure.class,()->web.webAttempt(id.toString(),"WEB_1"));
            assertEquals("SCOPE_DENIED",webDenied.getType());
            var flow=client.newWorkflowStub(ScanWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("scan-"+id).setTaskQueue("reverse-ai-static-v1").build());
            assertEquals("FAILED",flow.run(id.toString()));
            assertEquals(0,db.queryForObject("select count(*) from findings where scan_id=?",Integer.class,id));
            assertEquals("FAILED",db.queryForObject("select status from scans where id=?",String.class,id));
        }
    }
}
