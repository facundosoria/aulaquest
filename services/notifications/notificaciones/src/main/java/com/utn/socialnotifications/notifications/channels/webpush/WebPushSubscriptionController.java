package com.utn.socialnotifications.notifications.channels.webpush;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.channels.ChannelPost;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST API for user WebPush browser notifications (VAPID / Service Worker registration).
 */
@RestController
@RequestMapping("${app.api.private-path}/users/me/webpush")
@PreAuthorize("isAuthenticated() and principal.isUser()")
@Tag(name = "WebPush Notifications", description = "Browser push notification subscriptions and test dispatch.")
public class WebPushSubscriptionController {

    /** WebPush subscription manager. */
    private final WebPushSubscriptionService subscriptionService;

    /** WebPush delivery channel. */
    private final WebPushChannel webPushChannel;

    /**
     * Creates the WebPush controller.
     *
     * @param service subscription service.
     * @param channel delivery channel.
     */
    public WebPushSubscriptionController(final WebPushSubscriptionService service,
                                         final WebPushChannel channel) {
        this.subscriptionService = Objects.requireNonNull(service, "service is required");
        this.webPushChannel = Objects.requireNonNull(channel, "channel is required");
    }

    /**
     * Returns the server's VAPID public key needed to subscribe the browser Service Worker.
     *
     * @return public key response.
     */
    @GetMapping("/vapid-public-key")
    @Operation(summary = "Get VAPID public key",
            description = "Provides the application server public key required by PushManager.subscribe().")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Public key returned.")
    })
    public WebPushVapidPublicKeyResponse getVapidPublicKey() {
        return new WebPushVapidPublicKeyResponse(subscriptionService.getVapidPublicKey());
    }

    /**
     * Lists all active WebPush subscriptions for the current user.
     *
     * @param principal authenticated gateway principal.
     * @return active subscriptions list.
     */
    @GetMapping("/subscriptions")
    @Operation(summary = "List user subscriptions",
            description = "Lists all registered browser push endpoints for the calling user.")
    public List<WebPushSubscriptionView> getSubscriptions(@AuthenticationPrincipal final GatewayPrincipal principal) {
        UUID userId = resolveUserId(principal);
        return subscriptionService.getSubscriptions(userId);
    }

    /**
     * Subscribes a new browser endpoint for WebPush notifications.
     *
     * @param principal authenticated gateway principal.
     * @param request subscription parameters from the browser.
     * @return created subscription view.
     */
    @PostMapping("/subscribe")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register WebPush subscription",
            description = "Registers or updates a browser push subscription for background notification delivery.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Subscription registered successfully.")
    })
    public WebPushSubscriptionView subscribe(
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @Valid @RequestBody final WebPushSubscriptionRequest request) {
        UUID userId = resolveUserId(principal);
        return subscriptionService.subscribe(userId, request);
    }

    /**
     * Unsubscribes a browser endpoint from WebPush notifications.
     *
     * @param principal authenticated gateway principal.
     * @param endpoint browser push service endpoint.
     */
    @DeleteMapping("/unsubscribe")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Unsubscribe WebPush endpoint",
            description = "Removes a registered browser push endpoint so it no longer receives notifications.")
    public void unsubscribe(
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @RequestParam("endpoint") final String endpoint) {
        UUID userId = resolveUserId(principal);
        subscriptionService.unsubscribe(userId, endpoint);
    }

    /**
     * Sends a test WebPush notification to the caller's active browsers.
     *
     * @param principal authenticated gateway principal.
     * @param title custom test notification title.
     * @param body custom test notification body.
     * @return delivery outcome.
     */
    @PostMapping("/test-send")
    @Operation(summary = "Test WebPush delivery",
            description = "Dispatches a test notification to the caller's active WebPush browser endpoints.")
    public ChannelPost testSend(
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @RequestParam(value = "title", defaultValue = "Test Notification") final String title,
            @RequestParam(value = "body", defaultValue = "WebPush works!") final String body) {
        UUID userId = resolveUserId(principal);
        WebPushMessage message = WebPushMessage.of(title, body, "/dashboard");
        return webPushChannel.send(userId, message);
    }

    private UUID resolveUserId(final GatewayPrincipal principal) {
        if (principal == null || principal.subjectId() == null) {
            throw ApiException.notAuthenticated();
        }
        try {
            return UUID.fromString(principal.subjectId());
        } catch (IllegalArgumentException exception) {
            throw ApiException.notAuthenticated(exception);
        }
    }
}
