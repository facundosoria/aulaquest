package com.utn.socialnotifications.notifications.useraccount;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.channels.discord.DiscordBotProperties;
import com.utn.socialnotifications.notifications.channels.discord.DiscordChannel;
import com.utn.socialnotifications.notifications.channels.telegram.TelegramChannel;
import com.utn.socialnotifications.notifications.externalgroup.TelegramBindCodeResponse;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages 1:1 user external accounts (Telegram and Discord) and category delivery preferences.
 */
@Service
public class UserExternalAccountService {

    /** Code length in characters. */
    public static final int CODE_LENGTH = 32;

    /** How long a bind code remains usable. */
    public static final Duration CODE_TTL = Duration.ofMinutes(15);

    /** Default categories enabled when Telegram is first bound. */
    public static final String DEFAULT_TELEGRAM_CATEGORIES = "CHALLENGES,ALERTS";

    /** Default categories enabled when Discord is first bound. */
    public static final String DEFAULT_DISCORD_CATEGORIES = "CHALLENGES,ALERTS";

    /** Discord authorize URL for personal identify. */
    private static final String DISCORD_AUTHORIZE_URL = "https://discord.com/oauth2/authorize";

    /** Unambiguous characters used for one-time bind codes. */
    private static final String ALPHABET = "23456789abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ";

    /** User external accounts repository. */
    private final UserExternalAccountRepository accounts;

    /** Bind codes repository. */
    private final UserExternalBindCodeRepository bindCodes;

    /** Personal Discord OAuth states and client. Null in Telegram-only tests. */
    private final DiscordUserOAuthDeps discordOAuth;

    /** Telegram bot username without leading @. */
    private final String botUsername;

    /** Time source. */
    private final Clock clock;

    /** Cryptographic random generator for tokens. */
    private final SecureRandom random = new SecureRandom();

    /**
     * Creates the service with the system clock.
     *
     * @param accountRepository account repository.
     * @param codeRepository bind code repository.
     * @param username Telegram bot username.
     * @param oauthRepository personal Discord OAuth states.
     * @param discord Discord HTTP client.
     * @param bot Discord application values.
     */
    @Autowired
    public UserExternalAccountService(final UserExternalAccountRepository accountRepository,
                                      final UserExternalBindCodeRepository codeRepository,
                                      @Value("${app.channels.telegram.bot-username:}") final String username,
                                      final UserDiscordOauthRepository oauthRepository,
                                      final DiscordChannel discord,
                                      final DiscordBotProperties bot) {
        this(accountRepository, codeRepository, username,
                new DiscordUserOAuthDeps(oauthRepository, discord, bot), Clock.systemUTC());
    }

    /**
     * Creates the service with a custom clock for testing.
     *
     * @param accountRepository account repository.
     * @param codeRepository bind code repository.
     * @param username Telegram bot username.
     * @param timeSource clock.
     */
    UserExternalAccountService(final UserExternalAccountRepository accountRepository,
                               final UserExternalBindCodeRepository codeRepository,
                               final String username,
                               final Clock timeSource) {
        this(accountRepository, codeRepository, username, null, timeSource);
    }

    /**
     * Creates the service with all dependencies explicitly configured.
     *
     * @param accountRepository account repository.
     * @param codeRepository bind code repository.
     * @param username Telegram bot username.
     * @param oauthDeps personal Discord OAuth repository and HTTP client.
     * @param timeSource clock.
     */
    UserExternalAccountService(final UserExternalAccountRepository accountRepository,
                               final UserExternalBindCodeRepository codeRepository,
                               final String username,
                               final DiscordUserOAuthDeps oauthDeps,
                               final Clock timeSource) {
        this.accounts = Objects.requireNonNull(accountRepository, "accountRepository is required");
        this.bindCodes = Objects.requireNonNull(codeRepository, "codeRepository is required");
        this.botUsername = username == null ? "" : username.trim();
        this.discordOAuth = oauthDeps;
        this.clock = Objects.requireNonNull(timeSource, "timeSource is required");
    }

    /**
     * Returns the public view of the user's external account preferences.
     *
     * @param userId user identifier.
     * @return view representation.
     */
    @Transactional(readOnly = true)
    public UserExternalAccountView getView(final UUID userId) {
        if (userId == null) {
            return UserExternalAccountView.from(null, null);
        }
        return accounts.findById(userId)
                .map(account -> UserExternalAccountView.from(account, userId))
                .orElseGet(() -> UserExternalAccountView.from(null, userId));
    }

    /**
     * Issues a one-time start link to bind the user's personal Telegram.
     *
     * @param userId user identifier.
     * @return deep link and expiration moment.
     */
    @Transactional
    public TelegramBindCodeResponse issueBindCode(final UUID userId) {
        Instant now = clock.instant();
        for (UserExternalBindCode previous : bindCodes.findByUserIdAndUsedAtIsNull(userId)) {
            previous.markUsed(now);
        }
        String rawToken = randomCode();
        Instant expiresAt = now.plus(CODE_TTL);
        bindCodes.save(new UserExternalBindCode(UUID.randomUUID(), userId, hash(rawToken), expiresAt));
        String name = botUsername.isBlank() ? "bot" : botUsername;
        return new TelegramBindCodeResponse("https://t.me/" + name + "?start=" + rawToken, expiresAt);
    }

    /**
     * Issues a one-time Discord OAuth identify authorize URL for a user.
     *
     * @param userId user identifier.
     * @return authorize URL and expiry.
     */
    @Transactional
    public DiscordUserOAuthResponse issueDiscordOAuth(final UUID userId) {
        requireUserOAuthConfigured();
        Instant now = clock.instant();
        for (UserDiscordOauth previous : discordOAuth.oauth().findByUserIdAndUsedAtIsNull(userId)) {
            previous.markUsed(now);
        }
        String raw = randomCode();
        Instant expires = now.plus(CODE_TTL);
        discordOAuth.oauth().save(new UserDiscordOauth(UUID.randomUUID(), userId, hash(raw), expires));
        String authorizeUrl = DISCORD_AUTHORIZE_URL
                + "?client_id=" + encode(discordOAuth.bot().clientId())
                + "&response_type=code"
                + "&scope=identify"
                + "&redirect_uri=" + encode(discordOAuth.bot().userRedirectUri())
                + "&state=" + encode(raw);
        return new DiscordUserOAuthResponse(authorizeUrl, expires);
    }

    /**
     * Exchanges the code Discord redirected with for an identify access token and links the user id.
     *
     * @param userId user from the gateway.
     * @param request state and code from Discord.
     * @return updated external account view.
     */
    @Transactional
    public UserExternalAccountView confirmDiscordOAuth(final UUID userId,
                                                       final DiscordUserCallbackRequest request) {
        requireUserOAuthConfigured();
        if (request == null || request.state() == null || request.state().isBlank()) {
            throw ApiException.invalidExternalUrl("The Discord OAuth state is missing.");
        }
        if (request.code() == null || request.code().isBlank()) {
            throw ApiException.invalidExternalUrl("The Discord authorization code is missing.");
        }
        Optional<UserDiscordOauth> found =
                discordOAuth.oauth().findByStateHashAndUsedAtIsNull(hash(request.state().trim()));
        if (found.isEmpty() || !found.get().isUsable(clock.instant())) {
            throw ApiException.invalidExternalUrl("The Discord OAuth state is unknown, used or expired.");
        }
        UserDiscordOauth oauth = found.get();
        if (!userId.equals(oauth.getUserId())) {
            throw ApiException.invalidExternalUrl("The Discord OAuth state does not belong to this user.");
        }
        Optional<String> accessToken = discordOAuth.discord()
                .exchangeCode(request.code().trim(), discordOAuth.bot().userRedirectUri());
        if (accessToken.isEmpty()) {
            throw ApiException.invalidExternalUrl("Discord did not accept the authorization code.");
        }
        Optional<String> discordUserId = discordOAuth.discord().fetchUserId(accessToken.get());
        if (discordUserId.isEmpty()) {
            throw ApiException.invalidExternalUrl("Discord did not return a user id.");
        }
        String snowflake = discordUserId.get();
        boolean heldByAnother = accounts.findByDiscordUserId(snowflake)
                .map(holder -> !holder.getUserId().equals(userId))
                .orElse(false);
        if (heldByAnother) {
            throw ApiException.invalidExternalUrl("This Discord account is already linked to another user.");
        }
        Instant now = clock.instant();
        oauth.markUsed(now);
        UserExternalAccount account = accounts.findById(userId)
                .orElseGet(() -> new UserExternalAccount(userId, now));
        if (!snowflake.equals(account.getDiscordUserId())) {
            account.setDiscordDmChannelId(null);
        }
        account.setDiscordUserId(snowflake);
        account.setDiscordDmRefusedAt(null);
        if (account.getDiscordCategories() == null) {
            account.setDiscordCategories(DEFAULT_DISCORD_CATEGORIES);
        }
        account.setUpdatedAt(now);
        return UserExternalAccountView.from(accounts.save(account), userId);
    }

    /**
     * Binds a personal Telegram chat if the token is valid, unused and unexpired.
     *
     * A Telegram account linked to another user is refused; that user has to unlink first.
     *
     * @param rawCode raw token from the Telegram /start command.
     * @param privateChatId Telegram private chat id.
     * @return what happened, so the bot can answer.
     */
    @Transactional
    public PersonalBindOutcome confirmPersonalBind(final String rawCode, final String privateChatId) {
        if (rawCode == null || rawCode.isBlank() || !TelegramChannel.isPrivateChatId(privateChatId)) {
            return PersonalBindOutcome.IGNORED;
        }
        Instant now = clock.instant();
        String codeHash = hash(rawCode.trim());
        Optional<UserExternalBindCode> foundCode = bindCodes.findByCodeHash(codeHash);
        if (foundCode.isEmpty() || !foundCode.get().isUsable(now)) {
            return PersonalBindOutcome.INVALID_CODE;
        }
        UserExternalBindCode bindCode = foundCode.get();
        UUID targetUserId = bindCode.getUserId();
        boolean heldByAnother = accounts.findByTelegramChatId(privateChatId)
                .map(holder -> !holder.getUserId().equals(targetUserId))
                .orElse(false);
        if (heldByAnother) {
            return PersonalBindOutcome.TELEGRAM_IN_USE;
        }
        bindCode.markUsed(now);

        UserExternalAccount account = accounts.findById(targetUserId)
                .orElseGet(() -> new UserExternalAccount(targetUserId, now));
        account.setTelegramChatId(privateChatId);
        if (account.getTelegramCategories() == null) {
            account.setTelegramCategories(DEFAULT_TELEGRAM_CATEGORIES);
        }
        account.setUpdatedAt(now);
        accounts.save(account);
        return PersonalBindOutcome.LINKED;
    }

    /**
     * Updates category preferences.
     *
     * @param userId user identifier.
     * @param request update preferences request.
     * @return updated view.
     */
    @Transactional
    public UserExternalAccountView updatePreferences(final UUID userId,
                                                     final UpdateUserExternalPreferencesRequest request) {
        Instant now = clock.instant();
        UserExternalAccount account = accounts.findById(userId)
                .orElseGet(() -> new UserExternalAccount(userId, now));

        if (request != null) {
            if (request.telegramCategories() != null) {
                account.setTelegramCategories(serializeCategories(request.telegramCategories()));
            }
            if (request.discordCategories() != null) {
                account.setDiscordCategories(serializeCategories(request.discordCategories()));
            }
        }

        account.setUpdatedAt(now);
        return UserExternalAccountView.from(accounts.save(account), userId);
    }

    /**
     * Unlinks personal Telegram account.
     *
     * @param userId user identifier.
     */
    @Transactional
    public void unlinkTelegram(final UUID userId) {
        accounts.findById(userId).ifPresent(account -> {
            account.setTelegramChatId(null);
            account.setTelegramCategories(null);
            if (!account.isDiscordLinked()) {
                accounts.delete(account);
            } else {
                account.setUpdatedAt(clock.instant());
                accounts.save(account);
            }
        });
    }

    /**
     * Unlinks personal Discord OAuth.
     *
     * @param userId user identifier.
     */
    @Transactional
    public void unlinkDiscord(final UUID userId) {
        accounts.findById(userId).ifPresent(account -> {
            account.setDiscordUserId(null);
            account.setDiscordDmChannelId(null);
            account.setDiscordCategories(null);
            account.setDiscordDmRefusedAt(null);
            if (!account.isTelegramLinked()) {
                accounts.delete(account);
            } else {
                account.setUpdatedAt(clock.instant());
                accounts.save(account);
            }
        });
    }

    private void requireUserOAuthConfigured() {
        if (discordOAuth == null || discordOAuth.oauth() == null || discordOAuth.discord() == null
                || discordOAuth.bot() == null
                || !discordOAuth.discord().isUserOAuthConfigured()
                || discordOAuth.bot().clientId().isBlank()
                || discordOAuth.bot().userRedirectUri().isBlank()) {
            throw ApiException.invalidExternalUrl("The Discord user OAuth is not configured.");
        }
    }

    private String randomCode() {
        StringBuilder builder = new StringBuilder(CODE_LENGTH);
        for (int index = 0; index < CODE_LENGTH; index++) {
            builder.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return builder.toString();
    }

    static String hash(final String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }

    private static String encode(final String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String serializeCategories(final Set<String> categories) {
        if (categories == null || categories.isEmpty()) {
            return "";
        }
        Set<String> validNames = Arrays.stream(NotificationCategory.values())
                .map(Enum::name)
                .collect(Collectors.toSet());
        return categories.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .map(String::toUpperCase)
                .filter(validNames::contains)
                .sorted()
                .collect(Collectors.joining(","));
    }

    /**
     * Personal Discord OAuth dependencies packed to stay under the constructor parameter limit.
     *
     * @param oauth one-time state rows.
     * @param discord Discord HTTP client.
     * @param bot application client id and user redirect URI.
     */
    record DiscordUserOAuthDeps(UserDiscordOauthRepository oauth, DiscordChannel discord,
                                DiscordBotProperties bot) {
    }
}
