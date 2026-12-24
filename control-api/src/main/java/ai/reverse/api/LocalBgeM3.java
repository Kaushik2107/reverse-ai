package ai.reverse.api;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.stereotype.Component;

/** Loopback-only embeddings. No private code is sent to a cloud embedding API. */
@Component
class LocalBgeM3 {
    private final ObjectMapper json;
    private final java.util.concurrent.Semaphore active=new java.util.concurrent.Semaphore(1);
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
    LocalBgeM3(ObjectMapper json){this.json=json;}
    record Vector(String modelDigest,List<Double> values) {}
    String digest() {
        try {
            var tags=call(HttpRequest.newBuilder(URI.create("http://127.0.0.1:11434/api/tags")).GET().timeout(Duration.ofSeconds(5)).build());
            for(var entry:tags.path("models"))if("bge-m3:567m".equals(entry.path("name").asText()) && entry.path("digest").asText().matches("[0-9a-f]{64}"))return entry.path("digest").asText();
        }catch(Exception unavailable){throw new IllegalStateException("LOCAL_BGE_M3_UNAVAILABLE");}
        throw new IllegalStateException("LOCAL_BGE_M3_NOT_AVAILABLE");
    }
    Vector embed(String text) {
        if(text==null || text.length()>12000)throw new IllegalArgumentException("EMBEDDING_INPUT_BUDGET");
        if(!active.tryAcquire())throw new IllegalStateException("LOCAL_EMBEDDING_BUSY");
        try {
            String digest=digest();
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:11434/api/embed")).timeout(Duration.ofSeconds(60)).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("model","bge-m3:567m","input",text,"truncate",false,"keep_alive","5m")))).build();
            var response=call(request).path("embeddings");
            if(!response.isArray() || response.size()!=1 || response.get(0).size()!=1024)throw new IllegalStateException("EMBEDDING_DIMENSION_MISMATCH");
            var values=new ArrayList<Double>();double norm=0;
            for(var value:response.get(0)){if(!value.isNumber() || !Double.isFinite(value.asDouble()))throw new IllegalStateException("INVALID_EMBEDDING");double number=value.asDouble();values.add(number);norm+=number*number;}
            if(norm==0)throw new IllegalStateException("INVALID_EMBEDDING");
            if(!digest.equals(digest()))throw new IllegalStateException("EMBEDDING_MODEL_CHANGED");
            return new Vector(digest,List.copyOf(values));
        }catch(Exception failure){throw new IllegalStateException("LOCAL_BGE_M3_UNAVAILABLE");}
        finally {active.release();}
    }
    private JsonNode call(HttpRequest request) throws Exception {
        var response=client.send(request,HttpResponse.BodyHandlers.ofInputStream());
        try(var stream=response.body()) {
            if(response.statusCode()!=200)throw new IllegalStateException("LOCAL_EMBEDDING_FAILED");
            byte[] bytes=stream.readNBytes(262145);
            if(bytes.length>262144)throw new IllegalStateException("EMBEDDING_RESPONSE_BUDGET");
            return json.readTree(bytes);
        }
    }
}
