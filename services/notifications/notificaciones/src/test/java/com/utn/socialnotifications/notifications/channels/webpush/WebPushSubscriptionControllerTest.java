package com.utn.socialnotifications.notifications.channels.webpush;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.notifications.channels.ChannelPost;
import com.utn.socialnotifications.support.WireMockMvc;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

class WebPushSubscriptionControllerTest {

    private static final String BASE = "/api/notifications/users/me/webpush";

    private final WebPushSubscriptionService service = mock(WebPushSubscriptionService.class);
    private final WebPushChannel channel = mock(WebPushChannel.class);

    private final MockMvc mvc = WireMockMvc.standalone(securedController(service, channel))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setControllerAdvice(new GlobalExceptionHandler(), new AccessDeniedAdvice())
            .build();

    private final UUID userId = UUID.randomUUID();

    private static WebPushSubscriptionController securedController(
            final WebPushSubscriptionService subService, final WebPushChannel pushChannel) {
        ProxyFactory factory = new ProxyFactory(new WebPushSubscriptionController(subService, pushChannel));
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        return (WebPushSubscriptionController) factory.getProxy();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getVapidPublicKeyReturns200WithKey() throws Exception {
        authenticate(userId);
        when(service.getVapidPublicKey()).thenReturn("test-public-key");

        mvc.perform(get(BASE + "/vapid-public-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.public_key").value("test-public-key"));
    }

    @Test
    void getSubscriptionsReturnsUserSubscriptions() throws Exception {
        authenticate(userId);
        UUID subId = UUID.randomUUID();
        WebPushSubscriptionView view = new WebPushSubscriptionView(
                subId, userId, "https://push.example.com/endpoint", "Chrome", Instant.now(), true
        );
        when(service.getSubscriptions(userId)).thenReturn(List.of(view));

        mvc.perform(get(BASE + "/subscriptions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(subId.toString()))
                .andExpect(jsonPath("$[0].endpoint").value("https://push.example.com/endpoint"))
                .andExpect(jsonPath("$[0].active").value(true));
    }

    @Test
    void subscribeRegistersEndpointAndReturns201Created() throws Exception {
        authenticate(userId);
        UUID subId = UUID.randomUUID();
        WebPushSubscriptionView view = new WebPushSubscriptionView(
                subId, userId, "https://push.example.com/1", "Edge", Instant.now(), true
        );
        when(service.subscribe(eq(userId), any())).thenReturn(view);

        String body = """
                {
                  \"endpoint\": \"https://push.example.com/1\",
                  \"keys\": {
                    \"p256dh\": \"key-p256\",
                    \"auth\": \"auth-secret\"
                  },
                  \"user_agent\": \"Edge\"
                }
                """;

        mvc.perform(post(BASE + "/subscribe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(subId.toString()))
                .andExpect(jsonPath("$.endpoint").value("https://push.example.com/1"));

        verify(service).subscribe(eq(userId), any());
    }

    @Test
    void unsubscribeReturns204NoContent() throws Exception {
        authenticate(userId);

        mvc.perform(delete(BASE + "/unsubscribe?endpoint=https://push.example.com/1"))
                .andExpect(status().isNoContent());

        verify(service).unsubscribe(userId, "https://push.example.com/1");
    }

    @Test
    void testSendDispatchesNotificationToChannel() throws Exception {
        authenticate(userId);
        when(channel.send(eq(userId), any())).thenReturn(ChannelPost.delivered());

        mvc.perform(post(BASE + "/test-send?title=Alert&body=Hello"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("DELIVERED"));

        verify(channel).send(eq(userId), any());
    }

    @Test
    void unauthenticatedCallIsRejected() throws Exception {
        mvc.perform(get(BASE + "/subscriptions"))
                .andExpect(status().isUnauthorized());
    }

    private static void authenticate(final UUID subjectId) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        new GatewayPrincipal("user", subjectId.toString()),
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_STUDENT"))
                )
        );
    }

    @RestControllerAdvice
    static final class AccessDeniedAdvice {
        @ExceptionHandler(AccessDeniedException.class)
        ResponseEntity<Void> denied() {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            boolean anonymous = authentication == null || !authentication.isAuthenticated()
                    || authentication instanceof AnonymousAuthenticationToken;
            return ResponseEntity.status(anonymous ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN).build();
        }
    }
}
