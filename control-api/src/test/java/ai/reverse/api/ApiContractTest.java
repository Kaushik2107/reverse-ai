package ai.reverse.api;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import static org.junit.jupiter.api.Assertions.*;

class ApiContractTest extends FoundationTest {
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping routes;
    @Test void committedContractCoversActualPublicControllerMappings() throws Exception {
        var contract=new ObjectMapper().readTree(Files.readString(Path.of("../docs/openapi.json")));
        var declared=new HashSet<String>();
        contract.path("paths").fields().forEachRemaining(path->path.getValue().fieldNames().forEachRemaining(method->declared.add(method.toUpperCase(Locale.ROOT)+" "+normalize("/api/v1"+path.getKey()))));
        var actual=new HashSet<String>();
        routes.getHandlerMethods().forEach((mapping,handler)->{
            for(String pattern:mapping.getPatternValues())if(pattern.startsWith("/api/v1"))
                mapping.getMethodsCondition().getMethods().forEach(method->actual.add(method.name()+" "+normalize(pattern)));
        });
        assertEquals(actual,declared,"OpenAPI routes must match real controller routes; unsupported routes must not be advertised");
    }
    private String normalize(String path){return path.replaceAll("\\{[^}]+}","{}");}
}
