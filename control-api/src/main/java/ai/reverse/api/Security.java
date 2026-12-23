package ai.reverse.api;

import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class Security {
    static final class Identity extends User {
        final UUID tenant;
        Identity(UUID tenant, String name, String hash, String role, boolean enabled) {
            super(name, hash, enabled, true, true, true, AuthorityUtils.createAuthorityList("ROLE_" + role));
            this.tenant = tenant;
        }
    }
    @Bean PasswordEncoder passwords() { return new BCryptPasswordEncoder(); }
    @Bean UserDetailsService identities(JdbcTemplate db) {
        return username -> db.query("select tenant_id,username,password_hash,role,enabled from users where username=?",
            (rs, n) -> new Identity(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getBoolean(5)), username)
            .stream().findFirst().orElseThrow(() -> new UsernameNotFoundException("Unknown identity"));
    }
    @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(a -> a.requestMatchers("/api/v1/health/live", "/api/v1/health/ready").permitAll()
            .anyRequest().authenticated()).httpBasic(Customizer.withDefaults()).build();
    }
}
