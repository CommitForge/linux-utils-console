package io.linuxutils.dashboard.app;

import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Same-origin clients request a fresh token after login; credentials stay in the session cookie. */
@RestController
public class SessionController {
    private final String buildId;
    public SessionController(@org.springframework.beans.factory.annotation.Value("${DASHBOARD_BUILD_ID:development}") String buildId){this.buildId=buildId;}
    public record SessionView(String username, Set<String> roles, String csrfHeader, String csrfToken, String buildId) {
        @Override public String toString() { return "Authenticated session"; }
    }
    public record CsrfView(String headerName, String token) {
        @Override public String toString() { return "CSRF evidence"; }
    }

    @GetMapping("/api/session")
    SessionView session(Authentication authentication, CsrfToken csrf) {
        Set<String> roles = authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority()).filter(value -> value.startsWith("ROLE_"))
                .map(value -> value.substring(5)).collect(Collectors.toUnmodifiableSet());
        return new SessionView(authentication.getName(), roles, csrf.getHeaderName(), csrf.getToken(), buildId);
    }

    @GetMapping("/api/session/csrf")
    CsrfView csrf(CsrfToken csrf) {
        return new CsrfView(csrf.getHeaderName(), csrf.getToken());
    }
}
