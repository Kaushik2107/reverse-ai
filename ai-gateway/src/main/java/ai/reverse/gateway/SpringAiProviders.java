package ai.reverse.gateway;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.ai.openai.*;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.RestClient;

/** Uses each provider's documented OpenAI-compatible chat endpoint; never selects a model implicitly. */
public final class SpringAiProviders {
    private SpringAiProviders() {}
    public static QuotaModelRouter.Provider gemini(String apiKey,String model,boolean freeTierConfirmed) {
        return provider("gemini","https://generativelanguage.googleapis.com/v1beta/openai",apiKey,model,freeTierConfirmed);
    }
    public static QuotaModelRouter.Provider groq(String apiKey,String model,boolean freeTierConfirmed) {
        return provider("groq","https://api.groq.com/openai/v1",apiKey,model,freeTierConfirmed);
    }
    private static QuotaModelRouter.Provider provider(String id,String base,String key,String model,boolean free) {
        if(key==null || key.isBlank() || model==null || !model.matches("[A-Za-z0-9._/-]{1,120}"))throw new IllegalArgumentException("Explicit model and API configuration required");
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofSeconds(30));
        var api=OpenAiApi.builder().baseUrl(base).completionsPath("/chat/completions").apiKey(key).restClientBuilder(RestClient.builder().requestFactory(factory)).build();
        var options=OpenAiChatOptions.builder().model(model).maxTokens(4096).temperature(0.0)
                .responseFormat(new org.springframework.ai.openai.api.ResponseFormat(org.springframework.ai.openai.api.ResponseFormat.Type.JSON_OBJECT,null)).internalToolExecutionEnabled(false);
        if(id.equals("gemini") && (model.startsWith("gemini-2.5")||model.startsWith("gemini-3")||model.startsWith("gemini-4")))options.reasoningEffort("low");
        var client=OpenAiChatModel.builder().openAiApi(api).defaultOptions(options.build())
            .retryTemplate(RetryTemplate.builder().maxAttempts(1).build()).build();
        return new QuotaModelRouter.Provider(id,model,client,free);
    }
}
