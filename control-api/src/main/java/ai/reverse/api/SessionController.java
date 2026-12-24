package ai.reverse.api;

import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/session")
class SessionController {
    @GetMapping Map<String,Object> session(@AuthenticationPrincipal Security.Identity identity, CsrfToken csrf) {
        return Map.of("username",identity.getUsername(),"tenantId",identity.tenant,
            "roles",identity.getAuthorities().stream().map(Object::toString).toList(),
            "csrf",Map.of("headerName",csrf.getHeaderName(),"token",csrf.getToken()));
    }
}
