package com.utn.socialnotifications.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Accepts the mail-provider bounce webhook when it presents the configured token.
 * A blank token rejects every call.
 */
@Component
public class MailBounceTokenFilter extends OncePerRequestFilter {

    /** Header the provider sends with {@code MAIL_BOUNCE_TOKEN}. */
    public static final String HEADER = "X-Mail-Bounce-Token";

    private final String expectedToken;
    private final String bouncePath;

    public MailBounceTokenFilter(@Value("${app.mailing.bounce-token:}") final String token,
                                 @Value("${app.api.private-path:/api/notifications}") final String privatePath) {
        this.expectedToken = token;
        this.bouncePath = privatePath + "/mailing/bounces";
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
                                    final FilterChain chain) throws ServletException, IOException {
        if (isBouncePost(request) && tokenMatches(request.getHeader(HEADER))) {
            UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                    "mail-bounce", null, List.of(new SimpleGrantedAuthority("ROLE_MS")));
            SecurityContextHolder.getContext().setAuthentication(authentication);
        }
        chain.doFilter(request, response);
    }

    private boolean isBouncePost(final HttpServletRequest request) {
        return "POST".equals(request.getMethod())
                && (request.getContextPath() + bouncePath).equals(request.getRequestURI());
    }

    private boolean tokenMatches(final String provided) {
        if (expectedToken == null || expectedToken.isBlank() || provided == null) {
            return false;
        }
        byte[] expected = expectedToken.getBytes(StandardCharsets.UTF_8);
        byte[] actual = provided.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, actual);
    }
}
