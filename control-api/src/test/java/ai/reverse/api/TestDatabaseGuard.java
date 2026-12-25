package ai.reverse.api;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/** Reject a non-test URL before Flyway or datasource initialization, not only before data cleanup. */
public final class TestDatabaseGuard implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    public void initialize(ConfigurableApplicationContext context){
        String url=context.getEnvironment().getProperty("spring.datasource.url","");
        if(!url.matches("jdbc:postgresql://[^/]+/reverse_ai_test(?:\\?.*)?"))throw new IllegalStateException("Tests require explicit disposable reverse_ai_test URL before database initialization");
    }
}
