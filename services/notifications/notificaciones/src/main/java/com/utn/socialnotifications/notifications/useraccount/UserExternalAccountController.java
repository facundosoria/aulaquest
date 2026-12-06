package com.utn.socialnotifications.notifications.useraccount;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.externalgroup.TelegramBindCodeResponse;
import jakarta.validation.Valid;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST API for managing the current user's 1:1 external channels (Telegram and Discord)
 * and notification category preferences.
 */
@RestController
@RequestMapping("${app.api.private-path}/users/me/external-account")
@PreAuthorize("isAuthenticated() and principal.isUser()")
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public class UserExternalAccountController {

    /** Personal external account service. */
    private final UserExternalAccountService accountService;

    /**
     * Creates the controller.
     *
     * @param service personal external account service.
     */
    public UserExternalAccountController(final UserExternalAccountService service) {
        this.accountService = Objects.requireNonNull(service, "service is required");
    }

    /**
     * Returns the current user's external account preferences and linked status.
     *
     * @param principal authenticated gateway principal.
     * @return external account view.
     */
    @GetMapping
    public UserExternalAccountView getView(@AuthenticationPrincipal final GatewayPrincipal principal) {
        UUID userId = resolveUserId(principal);
        return accountService.getView(userId);
    }

    /**
     * Issues a one-time start link to bind personal Telegram.
     *
     * @param principal authenticated gateway principal.
     * @return deep link and expiration moment.
     */
    @PostMapping("/telegram/bind-code")
    @ResponseStatus(HttpStatus.CREATED)
    public TelegramBindCodeResponse issueBindCode(@AuthenticationPrincipal final GatewayPrincipal principal) {
        UUID userId = resolveUserId(principal);
        return accountService.issueBindCode(userId);
    }

    /**
     * Issues a one-time Discord OAuth URL that binds personal identify.
     *
     * @param principal authenticated gateway principal.
     * @return authorize URL and expiration moment.
     */
    @PostMapping("/discord/oauth")
    @ResponseStatus(HttpStatus.CREATED)
    public DiscordUserOAuthResponse issueDiscordOAuth(@AuthenticationPrincipal final GatewayPrincipal principal) {
        UUID userId = resolveUserId(principal);
        return accountService.issueDiscordOAuth(userId);
    }

    /**
     * Stores the Discord user id after the user authorized identify.
     *
     * @param principal authenticated gateway principal.
     * @param request state and authorization code from Discord.
     * @return updated external account view.
     */
    @PutMapping("/discord/callback")
    public UserExternalAccountView confirmDiscordOAuth(
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @Valid @RequestBody final DiscordUserCallbackRequest request) {
        UUID userId = resolveUserId(principal);
        return accountService.confirmDiscordOAuth(userId, request);
    }

    /**
     * Updates notification category preferences for both channels.
     *
     * @param principal authenticated gateway principal.
     * @param request preference update payload.
     * @return updated external account view.
     */
    @PutMapping("/preferences")
    public UserExternalAccountView updatePreferences(
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @Valid @RequestBody final UpdateUserExternalPreferencesRequest request) {
        UUID userId = resolveUserId(principal);
        return accountService.updatePreferences(userId, request);
    }

    /**
     * Unlinks the user's personal Telegram account.
     *
     * @param principal authenticated gateway principal.
     */
    @DeleteMapping("/telegram")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unlinkTelegram(@AuthenticationPrincipal final GatewayPrincipal principal) {
        UUID userId = resolveUserId(principal);
        accountService.unlinkTelegram(userId);
    }

    /**
     * Unlinks the user's personal Discord OAuth identity.
     *
     * @param principal authenticated gateway principal.
     */
    @DeleteMapping("/discord")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unlinkDiscord(@AuthenticationPrincipal final GatewayPrincipal principal) {
        UUID userId = resolveUserId(principal);
        accountService.unlinkDiscord(userId);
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
