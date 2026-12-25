package ai.reverse.api;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit actual local HTTP check, including a publisher with unknown/chunked length. */
class HttpBoundaryAcceptanceIT {
    @Test void streamedOversizedBodyIsRejectedBeforeAuthenticationOrBinding()throws Exception {
        var publisher=HttpRequest.BodyPublishers.ofInputStream(()->new ByteArrayInputStream(("{\"name\":\""+"x".repeat(20000)+"\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertEquals(-1,publisher.contentLength());
        var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
        var response=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:8080/api/v1/projects")).timeout(Duration.ofSeconds(10)).header("Content-Type","application/json").POST(publisher).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(413,response.statusCode());assertTrue(response.body().contains("REQUEST_TOO_LARGE"));assertTrue(response.body().length()<1024);
    }
}
