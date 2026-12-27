package dev.yosa.ebank.credit;

import dev.yosa.ebank.contract.CreditJwt;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

@SpringBootApplication
@EnableScheduling
@Import(CreditJwt.class)
public class CreditApplication {
    public static void main(String[] args) { SpringApplication.run(CreditApplication.class, args); }

    @Bean
    SecurityFilterChain creditAccess(HttpSecurity http, JwtAuthenticationConverter roles) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/credit/advisor/**").hasRole("advisor")
                        .requestMatchers("/api/credit/client/**").hasRole("client")
                        .requestMatchers("/mcp").hasRole("credit-bot")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(roles))).build();
    }
}
