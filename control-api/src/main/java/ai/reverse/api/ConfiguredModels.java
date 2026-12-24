package ai.reverse.api;
import ai.reverse.gateway.*;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
class ConfiguredModels {
    private final Environment env;private final ModelQuota quota;
    ConfiguredModels(Environment env,ModelQuota quota){this.env=env;this.quota=quota;}
    QuotaModelRouter.Answer complete(String task,String context,boolean privateSource,boolean consent) {
        if(!env.getProperty("LLM_ENABLED",Boolean.class,false))throw new QuotaModelRouter.Unavailable("MODELS_DISABLED");
        var providers=new ArrayList<QuotaModelRouter.Provider>();
        for(String prefix:List.of("GEMINI","GROQ")) {
            String key=env.getProperty(prefix+"_API_KEY",""),model=env.getProperty(prefix+"_MODEL","");
            boolean free=env.getProperty(prefix+"_FREE_TIER_CONFIRMED",Boolean.class,false);
            if(!free||key.isBlank()||model.isBlank())continue;
            providers.add(prefix.equals("GEMINI")?SpringAiProviders.gemini(key,model,true):SpringAiProviders.groq(key,model,true));
        }
        return new QuotaModelRouter(providers,new QuotaModelRouter.Quota(){public boolean reserve(String provider,int tokens){
            String prefix=provider.toUpperCase(Locale.ROOT);
            return quota.reserve(provider,tokens,env.getProperty(prefix+"_RPM",Integer.class,0),env.getProperty(prefix+"_RPD",Integer.class,0),env.getProperty(prefix+"_TPM",Integer.class,0));
        }public void failed(String provider,String code){quota.failed(provider,code);}}).complete(task,context,privateSource,consent);
    }
}
