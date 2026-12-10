package io.linuxutils.dashboard.app;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;

/** Browser sessions with CSRF protection. Deployment credentials never enter revision history. */
@Configuration
@EnableWebSecurity
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(Environment environment, PasswordEncoder encoder) {
        List<UserDetails> users = new ArrayList<>();
        addUser(users, environment, encoder, "dashboard", "ADMIN", true);
        addUser(users, environment, encoder, "dashboard.viewer", "VIEWER", false);
        addUser(users, environment, encoder, "dashboard.operator", "OPERATOR", false);
        Set<String> names = new HashSet<>();
        for (UserDetails user : users) {
            if (!names.add(user.getUsername().toLowerCase(java.util.Locale.ROOT)))
                throw new IllegalStateException("Dashboard account names must be distinct");
        }
        return new InMemoryUserDetailsManager(users);
    }

    private static void addUser(List<UserDetails> users, Environment env, PasswordEncoder encoder,
            String prefix, String role, boolean required) {
        String name = env.getProperty(prefix + ".user", "");
        String password = env.getProperty(prefix + ".password", "");
        String hash = env.getProperty(prefix + ".password-hash", "");
        if (!required && name.isEmpty() && password.isEmpty() && hash.isEmpty()) return;
        if (!name.matches("[A-Za-z0-9][A-Za-z0-9_.@-]{0,79}") || password.isEmpty() == hash.isEmpty())
            throw new IllegalStateException("Configure an account name and exactly one credential for " + prefix);
        if (!password.isEmpty()) {
            if (password.length() < 12 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
                throw new IllegalStateException("Dashboard passwords must contain at least 12 characters and at most 72 UTF-8 bytes");
            hash = encoder.encode(password);
        } else if (!hash.matches("\\{bcrypt}\\$2[aby]\\$(10|11|12|13|14|15|16)\\$[./A-Za-z0-9]{53}")) {
            throw new IllegalStateException("Dashboard password hashes must use bcrypt with cost 10 through 16");
        }
        users.add(User.withUsername(name).password(hash).roles(role).build());
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        LoginUrlAuthenticationEntryPoint login = new LoginUrlAuthenticationEntryPoint("/login");
        return http
                .csrf(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .sessionFixation(fixation -> fixation.changeSessionId()))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                        .requestMatchers("/login", "/assets/**", "/favicon.ico", "/js/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/session", "/api/session/csrf").authenticated()
                        .requestMatchers("/api/config/**", "/api/diagnostics/**", "/api/plugins/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/metrics/**", "/api/sse/**").hasAnyRole("VIEWER", "OPERATOR", "ADMIN")
                        .requestMatchers("/api/operations/drain").hasRole("ADMIN")
                        .requestMatchers("/api/operations/**").hasAnyRole("OPERATOR", "ADMIN")
                        .requestMatchers("/api/**").denyAll()
                        .anyRequest().authenticated())
                .formLogin(form -> form.loginPage("/login").loginProcessingUrl("/login")
                        .defaultSuccessUrl("/", true).permitAll())
                .logout(logout -> logout.invalidateHttpSession(true).clearAuthentication(true)
                        .deleteCookies("JSESSIONID").logoutSuccessUrl("/login?logout"))
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, error) -> {
                    String path = request.getRequestURI().substring(request.getContextPath().length());
                    if (path.equals("/api") || path.startsWith("/api/")) response.sendError(HttpStatus.UNAUTHORIZED.value());
                    else login.commence(request, response, error);
                }))
                .headers(headers -> headers.frameOptions(frame -> frame.deny())
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
                                + "img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; "
                                + "base-uri 'self'; form-action 'self'")))
                .build();
    }
}
