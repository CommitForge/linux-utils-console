package io.linuxutils.dashboard.app;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/** A local, script-free login page; credentials are processed by Spring Security. */
@RestController
public class LoginController {
    @GetMapping(value = "/login", produces = MediaType.TEXT_HTML_VALUE)
    String login(HttpServletRequest request, CsrfToken token) {
        String base = HtmlUtils.htmlEscape(request.getContextPath());
        String message = request.getParameter("error") != null ? "Sign-in failed. Check your credentials."
                : request.getParameter("logout") != null ? "You have signed out." : "";
        return """
                <!doctype html><html lang="en"><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <title>Sign in · Linux Utils Console</title><link rel="stylesheet" href="%s/assets/login.css">
                </head><body><main><div class="brand"><span class="mark" aria-hidden="true">⌘</span>
                <span>Linux Utils Console</span></div><section aria-labelledby="title">
                <div class="eyebrow">YOUR SYSTEM WORKSPACE</div><h1 id="title">Sign in</h1>
                <p class="message" role="status">%s</p><form method="post" action="%s/login">
                <input type="hidden" name="%s" value="%s">
                <label for="username">Username</label><input id="username" name="username"
                autocomplete="username" maxlength="80" required autofocus>
                <label for="password">Password</label><input id="password" name="password" type="password"
                autocomplete="current-password" required><button type="submit">Open console <span aria-hidden="true">→</span></button>
                </form></section><footer>System · AI · Utilities</footer></main></body></html>
                """.formatted(base, message, base, HtmlUtils.htmlEscape(token.getParameterName()),
                        HtmlUtils.htmlEscape(token.getToken()));
    }
}
