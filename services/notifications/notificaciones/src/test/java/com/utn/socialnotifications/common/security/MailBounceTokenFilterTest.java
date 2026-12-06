package com.utn.socialnotifications.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import jakarta.servlet.ServletException;
import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

class MailBounceTokenFilterTest {

    @AfterEach
    void clear_security_context() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void matching_post_token_authenticates_mail_bounce() throws ServletException, IOException {
        MailBounceTokenFilter filter = new MailBounceTokenFilter("secret", "/api/private");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/private/mailing/bounces");
        request.addHeader(MailBounceTokenFilter.HEADER, "secret");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertEquals("mail-bounce", SecurityContextHolder.getContext().getAuthentication().getPrincipal());
        assertEquals("ROLE_MS", SecurityContextHolder.getContext().getAuthentication()
                .getAuthorities().iterator().next().getAuthority());
    }

    @Test
    void non_matching_request_or_blank_token_does_not_authenticate() throws ServletException, IOException {
        MailBounceTokenFilter filter = new MailBounceTokenFilter("secret", "/api/private");
        MockHttpServletRequest getRequest = new MockHttpServletRequest("GET", "/api/private/mailing/bounces");
        getRequest.addHeader(MailBounceTokenFilter.HEADER, "secret");

        filter.doFilter(getRequest, new MockHttpServletResponse(), new MockFilterChain());
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        MailBounceTokenFilter blankTokenFilter = new MailBounceTokenFilter(" ", "/api/private");
        MockHttpServletRequest postRequest = new MockHttpServletRequest("POST", "/api/private/mailing/bounces");
        postRequest.addHeader(MailBounceTokenFilter.HEADER, "secret");

        blankTokenFilter.doFilter(postRequest, new MockHttpServletResponse(), new MockFilterChain());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void path_that_only_ends_like_the_bounce_endpoint_does_not_authenticate() throws ServletException, IOException {
        MailBounceTokenFilter filter = new MailBounceTokenFilter("secret", "/api/private");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/other/api/private/mailing/bounces");
        request.addHeader(MailBounceTokenFilter.HEADER, "secret");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }
}
