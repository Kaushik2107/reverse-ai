package ai.reverse.api;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String,Object>> status(ResponseStatusException e) {
        if(e.getStatusCode().value()==422 && e.getReason()!=null && e.getReason().matches("PLAN_NO_EVIDENCE|PLAN_JSON_INVALID|PLAN_POLICY_REJECTED"))return response(422,e.getReason(),"Plan could not be accepted");
        if(e.getStatusCode().value()==503 && e.getReason()!=null && e.getReason().matches("PROVIDER_HTTP_[45][0-9]{2}|PROVIDER_REQUEST_FAILED|NO_CONFIGURED_FREE_PROVIDER_WITH_QUOTA|EMPTY_PROVIDER_RESPONSE|OUTPUT_BUDGET_EXCEEDED"))
            return response(503,e.getReason(),"Model request unavailable");
        return response(e.getStatusCode().value(),"REQUEST_REJECTED","Request rejected");
    }
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    ResponseEntity<Map<String,Object>> invalid(Exception e) { return response(400,"INVALID_INPUT","Invalid request"); }
    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String,Object>> unexpected(Exception e) { return response(500,"INTERNAL_ERROR","Request could not be completed"); }
    static ResponseEntity<Map<String,Object>> response(int status,String code,String message) {
        return ResponseEntity.status(status).body(Map.of("code",code,"message",message,"traceId",UUID.randomUUID().toString(),"details",Map.of()));
    }
}
