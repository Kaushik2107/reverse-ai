package ai.reverse.api;

import java.nio.file.Files;
import java.util.UUID;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import io.temporal.client.WorkflowOptions;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Explicit opt-in acceptance: requires actual local BGE-M3, never a test embedding double. */
class LocalRetrievalAcceptanceIT extends StaticScanTest {
    @Autowired CodeRetrieval retrieval;
    @Autowired LocalBgeM3 embeddings;

    @Test void realVectorsRemainTenantAndSnapshotScoped() throws Exception {
        String digest=embeddings.digest();
        String fixture="vectors_"+UUID.randomUUID().toString().replace("-","");
        var source=Files.createDirectories(ROOT.resolve(fixture));
        try(var git=Git.init().setDirectory(source.toFile()).call()) {
            Files.writeString(source.resolve("Invoice.java"),"class Invoice { int invoiceTotal(int subtotal,int tax){return subtotal+tax;} }");
            Files.writeString(source.resolve("Stable.java"),"class Stable { int countItems(int items){return items;} }");
            git.add().addFilepattern(".").call();
            String initial=git.commit().setAuthor("Fixture","fixture@example.invalid").setMessage("synthetic vectors").call().name();
            UUID original=start(fixture,initial,"vector-original");
            var flow=client.newWorkflowStub(ScanWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("scan-"+original).setTaskQueue("reverse-ai-static-v1").build());
            assertEquals("COMPLETED",flow.run(original.toString()));
            assertEquals(1,retrieval.indexVectors(first,original,1));
            mvc.perform(get("/api/v1/scans/"+original+"/retrieve?query=invoice&hybrid=true").with(httpBasic("alpha","test-only-alpha")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("HYBRID_RRF_PARTIAL"))
                .andExpect(jsonPath("$.sourceCoverage.totalChunks").value(2)).andExpect(jsonPath("$.sourceCoverage.vectorChunksForActiveModel").value(1));
            assertEquals(1,retrieval.indexVectors(first,original,10));
            assertEquals(0,retrieval.indexVectors(first,original,10));
            assertEquals(0L,((Number)retrieval.vectorStatus(first,original).get("remaining")).longValue());
            mvc.perform(get("/api/v1/scans/"+original+"/retrieve?query=invoice&mode=VECTOR&graph=false").with(httpBasic("alpha","test-only-alpha")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("VECTOR")).andExpect(jsonPath("$.graphNeighborhood.length()").value(0))
                .andExpect(jsonPath("$.graphScope").value("NONE_REQUESTED"));
            mvc.perform(get("/api/v1/scans/"+original+"/retrieve?query=invoice%20total&hybrid=true").with(httpBasic("alpha","test-only-alpha")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("HYBRID_RRF")).andExpect(jsonPath("$.commit").value(initial));
            mvc.perform(get("/api/v1/scans/"+original+"/retrieve?query=invoice&hybrid=true").with(httpBasic("beta","test-only-beta")))
                .andExpect(status().isNotFound());
            assertThrows(org.springframework.dao.EmptyResultDataAccessException.class,()->retrieval.retrieve(second,original,"invoice",5,1000,true));
            git.rm().addFilepattern("Invoice.java").call();
            git.commit().setAuthor("Fixture","fixture@example.invalid").setMessage("delete invoice").call();
            String next=git.getRepository().resolve("HEAD").name();UUID changed=start(fixture,next,"vector-deletion");
            var nextFlow=client.newWorkflowStub(ScanWorkflow.class,WorkflowOptions.newBuilder().setWorkflowId("scan-"+changed).setTaskQueue("reverse-ai-static-v1").build());
            assertEquals("COMPLETED",nextFlow.run(changed.toString()));
            assertEquals(1,retrieval.indexVectors(first,changed,10));
            var response=mvc.perform(get("/api/v1/scans/"+changed+"/retrieve?query=invoice&hybrid=true").with(httpBasic("alpha","test-only-alpha")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.commit").value(next)).andReturn().getResponse().getContentAsString();
            assertFalse(response.contains("Invoice.java"));
            assertEquals(1,db.queryForObject("select count(*) from chunk_vectors v join code_chunks c on c.id=v.chunk_id and c.tenant_id=v.tenant_id where c.scan_id=? and v.model_digest=?",Integer.class,changed,digest));
            assertEquals(1,db.queryForObject("select count(*) from chunk_vectors a join code_chunks ca on ca.id=a.chunk_id and ca.tenant_id=a.tenant_id join code_chunks cb on cb.content_hash=ca.content_hash and cb.tenant_id=ca.tenant_id join chunk_vectors b on b.chunk_id=cb.id and b.tenant_id=cb.tenant_id where ca.scan_id=? and cb.scan_id=? and a.embedding=b.embedding and a.model_digest=b.model_digest",Integer.class,original,changed));
        }
    }
}
