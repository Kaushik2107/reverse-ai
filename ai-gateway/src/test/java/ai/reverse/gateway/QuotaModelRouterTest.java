package ai.reverse.gateway;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.*;
import org.springframework.ai.chat.messages.AssistantMessage;
import static org.junit.jupiter.api.Assertions.*;

/** Test-only injected ChatModel implementations; no fake provider is installed in production. */
class QuotaModelRouterTest {
    @Test void springAiLeadingStatusIsClassifiedWithoutExposingResponseBody() {
        ChatModel unavailable=prompt->{throw new org.springframework.ai.retry.TransientAiException("503 - sensitive provider body must remain private");};
        var router=new QuotaModelRouter(List.of(new QuotaModelRouter.Provider("gemini","configured",unavailable,true)),(provider,tokens)->true);
        var failure=assertThrows(QuotaModelRouter.Unavailable.class,()->router.complete("test","",false,false));
        assertEquals("PROVIDER_HTTP_503",failure.getMessage());
    }
    @Test void provider429CanOnlyFailOverToExplicitFreeSecondary() {
        var failures=new java.util.ArrayList<String>();
        ChatModel primary=prompt->{throw new org.springframework.web.client.RestClientResponseException("HTTP 429",429,"Quota",null,new byte[0],java.nio.charset.StandardCharsets.UTF_8);};
        ChatModel secondary=prompt->new ChatResponse(List.of(new Generation(new AssistantMessage("{\"status\":\"ok\"}"))));
        var quota=new QuotaModelRouter.Quota(){public boolean reserve(String provider,int tokens){return true;}public void failed(String provider,String code){failures.add(provider+":"+code);}};
        var router=new QuotaModelRouter(List.of(new QuotaModelRouter.Provider("gemini","configured",primary,true),new QuotaModelRouter.Provider("groq","configured",secondary,true)),quota);
        assertEquals("groq",router.complete("test","",false,false).provider());
        assertEquals(List.of("gemini:PROVIDER_HTTP_429"),failures);
    }
    @Test void paidProviderNeverCalledAndQuotaRoutesToConfiguredSecondary() {
        var calls=new AtomicInteger();
        ChatModel fake=prompt->{calls.incrementAndGet();return new ChatResponse(List.of(new Generation(new AssistantMessage("{\"status\":\"ok\"}"))));};
        var paid=new QuotaModelRouter.Provider("paid","model",fake,false);
        var primary=new QuotaModelRouter.Provider("gemini","configured-primary",fake,true);
        var secondary=new QuotaModelRouter.Provider("groq","configured-secondary",fake,true);
        assertThrows(QuotaModelRouter.Unavailable.class,()->new QuotaModelRouter(List.of(paid),(p,t)->true).complete("test","",false,false));
        assertEquals(0,calls.get());
        var answer=new QuotaModelRouter(List.of(primary,secondary),(p,t)->p.equals("groq")).complete("test","source",false,false);
        assertEquals("groq",answer.provider());assertEquals(1,calls.get());
    }
    @Test void privateSourceAndUnavailableQuotaFailClosed() {
        ChatModel forbidden=prompt->{throw new AssertionError("No remote call authorized");};
        var router=new QuotaModelRouter(List.of(new QuotaModelRouter.Provider("gemini","configured",forbidden,true)),(p,t)->false);
        assertThrows(QuotaModelRouter.Unavailable.class,()->router.complete("test","private",true,false));
        assertThrows(QuotaModelRouter.Unavailable.class,()->router.complete("test","",false,false));
        assertThrows(QuotaModelRouter.Unavailable.class,()->router.complete("test","x".repeat(12001),false,false));
    }
}
