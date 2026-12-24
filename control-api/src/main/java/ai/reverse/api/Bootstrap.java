package ai.reverse.api;

import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Opt-in operator bootstrap, never a public signup endpoint. */
@Component
@ConditionalOnProperty(name="app.bootstrap.enabled",havingValue="true")
class Bootstrap implements ApplicationRunner {
    private final Environment env;
    private final JdbcTemplate db;
    private final PasswordEncoder passwords;
    private final TransactionTemplate tx;
    Bootstrap(Environment env, JdbcTemplate db, PasswordEncoder passwords, org.springframework.transaction.PlatformTransactionManager manager) {
        this.env=env; this.db=db; this.passwords=passwords; this.tx=new TransactionTemplate(manager);
    }
    public void run(ApplicationArguments args) {
        String username=env.getRequiredProperty("APP_BOOTSTRAP_USERNAME");
        String password=env.getRequiredProperty("APP_BOOTSTRAP_PASSWORD");
        if(!username.matches("[A-Za-z0-9._-]{3,120}") || password.length()<16 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)
            throw new IllegalStateException("Bootstrap identity configuration invalid");
        tx.executeWithoutResult(status -> {
            db.execute("select pg_advisory_xact_lock(78234019)");
            if(db.queryForObject("select count(*) from users",Integer.class)!=0) return;
            UUID tenant=UUID.randomUUID();
            db.update("insert into tenants(id,name) values (?,'Local operator')",tenant);
            db.update("insert into users(id,tenant_id,username,password_hash,role) values (?,?,?,?,'ADMIN')",UUID.randomUUID(),tenant,username,passwords.encode(password));
        });
    }
}
