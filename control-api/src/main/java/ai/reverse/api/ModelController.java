package ai.reverse.api;
import ai.reverse.gateway.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/models")
class ModelController {
    private final Environment env;private final ConfiguredModels models;private final ObjectMapper json;private final LocalBgeM3 embeddings;
    ModelController(Environment env,ConfiguredModels models,ObjectMapper json,LocalBgeM3 embeddings){this.env=env;this.models=models;this.json=json;this.embeddings=embeddings;}
    @GetMapping("/status") Map<String,Object> status() {
        Map<String,Object> local;
        try{local=Map.of("status","MODEL_PRESENT","model","bge-m3:567m","digest",embeddings.digest(),"dimension",1024);}
        catch(IllegalStateException unavailable){local=Map.of("status","UNAVAILABLE","reason","Local BGE-M3 is not installed or not reachable");}
        return Map.of("enabled",env.getProperty("LLM_ENABLED",Boolean.class,false),"providers",List.of(providerStatus("GEMINI"),providerStatus("GROQ")),"embedding",local);
    }
    private Map<String,Object> providerStatus(String prefix) {
        return Map.of("id",prefix.toLowerCase(Locale.ROOT),"configured",configured(prefix),"freeTierConfirmed",env.getProperty(prefix+"_FREE_TIER_CONFIRMED",Boolean.class,false));
    }
    private boolean configured(String prefix){return !env.getProperty(prefix+"_API_KEY","").isBlank()&&!env.getProperty(prefix+"_MODEL","").isBlank();}
    @PostMapping("/diagnostic") Map<String,Object> diagnostic(@AuthenticationPrincipal Security.Identity user) {
        if(user.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!env.getProperty("LLM_ENABLED",Boolean.class,false))throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        try {
            var answer=models.complete("Return exactly a JSON object with one field status equal to ok.","Synthetic connectivity check. No repository or private source is supplied.",false,false);
            var result=json.readTree(answer.text());
            if(!result.isObject()||result.size()!=1||!"ok".equals(result.path("status").asText()))throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY);
            return Map.of("provider",answer.provider(),"model",answer.model(),"status","ok","schemaValidated",true);
        } catch(QuotaModelRouter.Unavailable unavailable){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,unavailable.getMessage());}
        catch(com.fasterxml.jackson.core.JsonProcessingException malformed){throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY);}
    }
}
