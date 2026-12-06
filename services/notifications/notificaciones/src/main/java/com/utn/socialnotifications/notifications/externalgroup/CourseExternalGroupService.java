package com.utn.socialnotifications.notifications.externalgroup;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.channels.discord.DiscordBotProperties;
import com.utn.socialnotifications.notifications.channels.discord.DiscordChannel;
import com.utn.socialnotifications.notifications.channels.telegram.TelegramChannel;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores one external group per course and the one-time code that binds Telegram.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseExternalGroupService {

    /** Farewell message broadcast when a course campaign is closed. */
    public static final String FAREWELL_MESSAGE =
            "🎓 La cursada ha finalizado. Este canal de avisos queda cerrado. ¡Muchos éxitos en los exámenes finales!";

    /** Groups receive posts and students see the invites. */
    static final String STATUS_ACTIVE = "ACTIVE";

    /** Groups are paused. Nothing is posted and the invites are hidden. */
    static final String STATUS_CLOSED = "CLOSED";

    /** Regex matching a valid numeric Discord thread snowflake. */
    private static final Pattern DISCORD_THREAD_ID_PATTERN = Pattern.compile("^[0-9]{1,24}$");

    /** How long a startgroup code stays valid. */
    static final Duration CODE_TTL = Duration.ofMinutes(10);

    /** How long a Discord bot invite state stays valid. */
    static final Duration DISCORD_INVITE_TTL = Duration.ofMinutes(15);

    /** Bit index of Discord VIEW_CHANNEL. */
    private static final int VIEW_CHANNEL_SHIFT = 10;

    /** Bit index of Discord SEND_MESSAGES. */
    private static final int SEND_MESSAGES_SHIFT = 11;

    /** Discord VIEW_CHANNEL permission bit. */
    private static final int DISCORD_PERMISSION_VIEW_CHANNEL = 1 << VIEW_CHANNEL_SHIFT;

    /** Discord SEND_MESSAGES permission bit. */
    private static final int DISCORD_PERMISSION_SEND_MESSAGES = 1 << SEND_MESSAGES_SHIFT;

    /** VIEW_CHANNEL + SEND_MESSAGES. The bot needs both to list channels and post. */
    private static final int DISCORD_BOT_PERMISSIONS =
            DISCORD_PERMISSION_VIEW_CHANNEL | DISCORD_PERMISSION_SEND_MESSAGES;

    /** Discord OAuth authorize host. */
    private static final String DISCORD_AUTHORIZE_URL = "https://discord.com/oauth2/authorize";

    /** Admin rights Telegram pre-selects when the professor adds the bot, so it can invite and post. */
    private static final String ADMIN_RIGHTS = "&admin=invite_users+post_messages";

    /** Alphabet Telegram accepts in a start payload. */
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-";

    /** Raw code length. Telegram allows at most 64 characters. */
    private static final int CODE_LENGTH = 32;

    /** Course rows. */
    private final CourseExternalGroupRepository groups;

    /** Unused and used bind codes. */
    private final CourseExternalBindCodeRepository codes;

    /** Unused and used Discord bot invite states. */
    private final CourseDiscordBotInviteRepository discordInvites;

    /** Bot username used to build the deep link. */
    private final String botUsername;

    /** Discord application client id and redirect URI. */
    private final DiscordBotProperties discordBot;

    /** Clock, so tests can expire a code. */
    private final Clock clock;

    /** Telegram channel for farewell messages and invite revocations. */
    private final TelegramChannel telegram;

    /** Discord channel for farewell messages. */
    private final DiscordChannel discord;

    /** Tells the students when a group publishes a new invite. */
    private final ExternalInvitationAnnouncer announcer;

    /** Source of the raw code. */
    private final SecureRandom random = new SecureRandom();

    /**
     * Creates the service with the system clock.
     *
     * @param groupRepository course rows.
     * @param codeRepository bind codes.
     * @param username Telegram bot username, without the leading @.
     * @param telegramChannel Telegram bot sender.
     * @param discordChannel Discord bot sender.
     * @param inviteRepository Discord bot invite states.
     * @param botProperties Discord application client id and redirect URI.
     * @param invitationAnnouncer tells the students about new invites.
     */
    @Autowired
    @SuppressWarnings("checkstyle:ParameterNumber")
    public CourseExternalGroupService(final CourseExternalGroupRepository groupRepository,
                                      final CourseExternalBindCodeRepository codeRepository,
                                      @Value("${app.channels.telegram.bot-username:}") final String username,
                                      final TelegramChannel telegramChannel,
                                      final DiscordChannel discordChannel,
                                      final CourseDiscordBotInviteRepository inviteRepository,
                                      final DiscordBotProperties botProperties,
                                      final ExternalInvitationAnnouncer invitationAnnouncer) {
        this(groupRepository, codeRepository, username, Clock.systemUTC(), telegramChannel, discordChannel,
                new DiscordInviteDeps(inviteRepository, botProperties), invitationAnnouncer);
    }

    /**
     * Creates the service with a custom clock and default channels.
     *
     * @param groupRepository course rows.
     * @param codeRepository bind codes.
     * @param username Telegram bot username, without the leading @.
     * @param timeSource clock.
     */
    CourseExternalGroupService(final CourseExternalGroupRepository groupRepository,
                               final CourseExternalBindCodeRepository codeRepository,
                               final String username,
                               final Clock timeSource) {
        this(groupRepository, codeRepository, username, timeSource, new TelegramChannel(), new DiscordChannel());
    }

    /**
     * Creates the service with all dependencies explicitly configured.
     *
     * @param groupRepository course rows.
     * @param codeRepository bind codes.
     * @param username Telegram bot username, without the leading @.
     * @param timeSource clock.
     * @param telegramChannel Telegram sender.
     * @param discordChannel Discord sender.
     */
    CourseExternalGroupService(final CourseExternalGroupRepository groupRepository,
                               final CourseExternalBindCodeRepository codeRepository,
                               final String username,
                               final Clock timeSource,
                               final TelegramChannel telegramChannel,
                               final DiscordChannel discordChannel) {
        this(groupRepository, codeRepository, username, timeSource, telegramChannel, discordChannel,
                DiscordInviteDeps.missing(), ExternalInvitationAnnouncer.NONE);
    }

    /**
     * Creates the service with a custom invitation announcer. Tests use this.
     *
     * @param groupRepository course rows.
     * @param codeRepository bind codes.
     * @param username Telegram bot username, without the leading @.
     * @param timeSource clock.
     * @param telegramChannel Telegram sender.
     * @param discordChannel Discord sender.
     * @param invitationAnnouncer tells the students about new invites.
     */
    CourseExternalGroupService(final CourseExternalGroupRepository groupRepository,
                               final CourseExternalBindCodeRepository codeRepository,
                               final String username,
                               final Clock timeSource,
                               final TelegramChannel telegramChannel,
                               final DiscordChannel discordChannel,
                               final ExternalInvitationAnnouncer invitationAnnouncer) {
        this(groupRepository, codeRepository, username, timeSource, telegramChannel, discordChannel,
                DiscordInviteDeps.missing(), invitationAnnouncer);
    }

    /**
     * Creates the service with Discord invite dependencies and the invitation announcer.
     *
     * @param groupRepository course rows.
     * @param codeRepository bind codes.
     * @param username Telegram bot username, without the leading @.
     * @param timeSource clock.
     * @param telegramChannel Telegram sender.
     * @param discordChannel Discord sender.
     * @param inviteDeps Discord invite repository and OAuth settings.
     * @param invitationAnnouncer tells the students about new invites.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    CourseExternalGroupService(final CourseExternalGroupRepository groupRepository,
                               final CourseExternalBindCodeRepository codeRepository,
                               final String username,
                               final Clock timeSource,
                               final TelegramChannel telegramChannel,
                               final DiscordChannel discordChannel,
                               final DiscordInviteDeps inviteDeps,
                               final ExternalInvitationAnnouncer invitationAnnouncer) {
        DiscordInviteDeps deps = inviteDeps == null ? DiscordInviteDeps.missing() : inviteDeps;
        this.groups = groupRepository;
        this.codes = codeRepository;
        this.discordInvites = deps.invites();
        this.botUsername = username == null ? "" : username.trim();
        this.discordBot = deps.bot();
        this.clock = timeSource;
        this.telegram = telegramChannel;
        this.discord = discordChannel;
        this.announcer = invitationAnnouncer == null ? ExternalInvitationAnnouncer.NONE : invitationAnnouncer;
    }

    /**
     * Returns the invites a caller may see.
     *
     * @param courseId course identifier.
     * @return invites and ready flags. Secrets are omitted.
     */
    @Transactional(readOnly = true)
    public ExternalGroupView view(final UUID courseId) {
        return groups.findById(courseId)
                .map(group -> ExternalGroupView.from(group, discord.isConfigured()))
                .orElseGet(ExternalGroupView::empty);
    }

    /**
     * Applies a professor edit. Null fields stay. Blank fields clear.
     *
     * @param courseId course identifier.
     * @param professorId professor from the gateway.
     * @param request fields to change.
     * @return the public view after the change.
     */
    @Transactional
    public ExternalGroupView update(final UUID courseId, final UUID professorId,
                                    final UpdateExternalGroupRequest request) {
        CourseExternalGroup group = loadOrCreate(courseId, professorId);
        ExternalGroupView before = ExternalGroupView.from(group);
        if (request.telegramInviteUrl() != null) {
            group.setTelegramInviteUrl(applyInvite(request.telegramInviteUrl(), true));
        }
        if (request.discordInviteUrl() != null) {
            group.setDiscordInviteUrl(applyInvite(request.discordInviteUrl(), false));
        }
        if (request.telegramThreadId() != null) {
            group.setTelegramThreadId(request.telegramThreadId() <= 0 ? null : request.telegramThreadId());
        }
        if (request.discordThreadId() != null) {
            if (request.discordThreadId().isBlank()) {
                group.setDiscordThreadId(null);
            } else {
                String threadId = request.discordThreadId().trim();
                if (!DISCORD_THREAD_ID_PATTERN.matcher(threadId).matches()) {
                    throw ApiException.invalidExternalUrl("Invalid Discord thread id.");
                }
                group.setDiscordThreadId(threadId);
            }
        }
        if (request.discordThreadName() != null) {
            if (request.discordThreadName().isBlank()) {
                group.setDiscordThreadName(null);
            } else {
                String threadName = request.discordThreadName().trim();
                if (threadName.length() > CourseExternalGroup.THREAD_NAME_LENGTH) {
                    threadName = threadName.substring(0, CourseExternalGroup.THREAD_NAME_LENGTH);
                }
                group.setDiscordThreadName(threadName);
            }
        }
        applyDiscordBotFields(group, request);
        group.touch(professorId, clock.instant());
        CourseExternalGroup saved = groups.save(group);
        announcer.announce(saved, before);
        return ExternalGroupView.from(saved, discord.isConfigured());
    }

    /**
     * Pauses the course groups. Posts stop and students no longer see the invites,
     * but the bound group, the webhook and the invites are kept so the professor can reopen.
     *
     * @param courseId course identifier.
     * @param actorUserId professor applying the pause.
     * @return the updated external group view.
     */
    @Transactional
    public ExternalGroupView closeCampaign(final UUID courseId, final UUID actorUserId) {
        Optional<CourseExternalGroup> found = groups.findById(courseId);
        if (found.isEmpty()) {
            return ExternalGroupView.empty();
        }
        CourseExternalGroup group = found.get();
        if (isClosed(group)) {
            return ExternalGroupView.from(group, discord.isConfigured());
        }
        Instant now = clock.instant();
        group.setStatus(STATUS_CLOSED);
        group.setClosedAt(now);
        group.setClosedBy(actorUserId);
        group.touch(actorUserId, now);
        return ExternalGroupView.from(groups.saveAndFlush(group), discord.isConfigured());
    }

    /**
     * Undoes a pause. The same group and webhook start receiving posts again.
     *
     * @param courseId course identifier.
     * @param actorUserId professor reopening the groups.
     * @return the updated external group view.
     */
    @Transactional
    public ExternalGroupView reopenCampaign(final UUID courseId, final UUID actorUserId) {
        Optional<CourseExternalGroup> found = groups.findById(courseId);
        if (found.isEmpty()) {
            return ExternalGroupView.empty();
        }
        CourseExternalGroup group = found.get();
        if (!isClosed(group)) {
            return ExternalGroupView.from(group, discord.isConfigured());
        }
        ExternalGroupView before = ExternalGroupView.from(group);
        reactivate(group);
        group.touch(actorUserId, clock.instant());
        CourseExternalGroup saved = groups.saveAndFlush(group);
        announcer.announce(saved, before);
        return ExternalGroupView.from(saved, discord.isConfigured());
    }

    /**
     * Forgets the course groups for good. Says goodbye in each group, revokes the Telegram invite
     * and deletes the row, so the next cohort starts from zero. The bot token is never touched.
     *
     * @param courseId course identifier.
     * @param actorUserId professor asking for the purge.
     * @return the empty view.
     */
    @Transactional
    public ExternalGroupView purge(final UUID courseId, final UUID actorUserId) {
        Instant now = clock.instant();
        for (CourseExternalBindCode pending : codes.findByCourseIdAndProfessorUserIdAndUsedAtIsNull(
                courseId, actorUserId)) {
            pending.markUsed(now);
        }
        Optional<CourseExternalGroup> found = groups.findById(courseId);
        if (found.isEmpty()) {
            return ExternalGroupView.empty();
        }
        CourseExternalGroup group = found.get();
        if (group.isTelegramReady()) {
            telegram.send(group.getTelegramChatId(), FAREWELL_MESSAGE, group.getTelegramThreadId());
            if (group.getTelegramInviteUrl() != null && !group.getTelegramInviteUrl().isBlank()) {
                telegram.revokeInvite(group.getTelegramChatId(), group.getTelegramInviteUrl());
            }
        }
        if (group.isDiscordReady()) {
            discord.sendToChannel(group.getDiscordChannelId(), FAREWELL_MESSAGE);
        }
        groups.delete(group);
        return ExternalGroupView.empty();
    }

    /**
     * Follows a Telegram group that was upgraded to a supergroup, which changes its chat id.
     *
     * @param oldChatId chat id before the upgrade.
     * @param newChatId chat id Telegram reported after the upgrade.
     */
    @Transactional
    public void migrateTelegramChat(final String oldChatId, final String newChatId) {
        if (!isGroupChatId(oldChatId) || !isGroupChatId(newChatId)) {
            return;
        }
        for (CourseExternalGroup group : groups.findByTelegramChatId(oldChatId)) {
            group.setTelegramChatId(newChatId);
            groups.save(group);
        }
    }

    private static boolean isClosed(final CourseExternalGroup group) {
        return STATUS_CLOSED.equalsIgnoreCase(group.getStatus());
    }

    private static void reactivate(final CourseExternalGroup group) {
        group.setStatus(STATUS_ACTIVE);
        group.setClosedAt(null);
        group.setClosedBy(null);
    }

    /**
     * Issues a startgroup link. A newer code invalidates the previous one.
     *
     * @param courseId course the group will be attached to.
     * @param professorId professor who asked.
     * @return the deep link and its expiry.
     */
    @Transactional
    public TelegramBindCodeResponse issueBindCode(final UUID courseId, final UUID professorId) {
        Instant now = clock.instant();
        for (CourseExternalBindCode previous : codes.findByCourseIdAndProfessorUserIdAndUsedAtIsNull(
                courseId, professorId)) {
            previous.markUsed(now);
        }
        String raw = randomCode();
        Instant expires = now.plus(CODE_TTL);
        codes.save(new CourseExternalBindCode(UUID.randomUUID(), courseId, professorId, hash(raw), expires));
        String name = botUsername.isBlank() ? "bot" : botUsername;
        return new TelegramBindCodeResponse("https://t.me/" + name + "?startgroup=" + raw + ADMIN_RIGHTS, expires);
    }

    /**
     * Issues a one-time Discord OAuth URL that adds the faculty bot to a server.
     *
     * @param courseId course the guild will be attached to.
     * @param professorId professor who asked.
     * @return the authorize URL and its expiry.
     */
    @Transactional
    public DiscordBotInviteResponse issueDiscordInvite(final UUID courseId, final UUID professorId) {
        requireDiscordBotConfigured();
        Instant now = clock.instant();
        if (discordInvites != null) {
            for (CourseDiscordBotInvite previous
                    : discordInvites.findByCourseIdAndProfessorUserIdAndUsedAtIsNull(courseId, professorId)) {
                previous.markUsed(now);
            }
        }
        String raw = randomCode();
        Instant expires = now.plus(DISCORD_INVITE_TTL);
        if (discordInvites != null) {
            discordInvites.save(new CourseDiscordBotInvite(
                    UUID.randomUUID(), courseId, professorId, hash(raw), expires));
        }
        String inviteUrl = DISCORD_AUTHORIZE_URL
                + "?client_id=" + encode(discordBot.clientId())
                + "&permissions=" + DISCORD_BOT_PERMISSIONS
                + "&scope=bot"
                + "&response_type=code"
                + "&redirect_uri=" + encode(discordBot.redirectUri())
                + "&state=" + encode(raw);
        return new DiscordBotInviteResponse(inviteUrl, expires);
    }

    /**
     * Stores the guild Discord returned after the professor invited the bot.
     *
     * @param courseId course from the path. Must match the state.
     * @param professorId professor applying the change.
     * @param request state, code and optional guild id from Discord.
     * @return the public view after the change.
     */
    @Transactional
    public ExternalGroupView confirmDiscordInvite(final UUID courseId, final UUID professorId,
                                                  final DiscordBotCallbackRequest request) {
        requireDiscordBotConfigured();
        if (request == null || request.state() == null || request.state().isBlank()) {
            throw ApiException.invalidExternalUrl("The Discord invite state is missing.");
        }
        if (request.code() == null || request.code().isBlank()) {
            throw ApiException.invalidExternalUrl("The Discord authorization code is missing.");
        }
        if (discordInvites == null) {
            throw ApiException.invalidExternalUrl("The Discord bot is not configured.");
        }
        Optional<CourseDiscordBotInvite> found =
                discordInvites.findByStateHashAndUsedAtIsNull(hash(request.state().trim()));
        if (found.isEmpty()) {
            throw ApiException.invalidExternalUrl("The Discord invite state is unknown or already used.");
        }
        CourseDiscordBotInvite invite = found.get();
        Instant now = clock.instant();
        if (!invite.getExpiresAt().isAfter(now)) {
            throw ApiException.invalidExternalUrl("The Discord invite state has expired.");
        }
        if (!courseId.equals(invite.getCourseId()) || !professorId.equals(invite.getProfessorUserId())) {
            throw ApiException.invalidExternalUrl("The Discord invite state does not belong to this course.");
        }
        Optional<String> verifiedGuild = discord.exchangeBotCode(request.code(), discordBot.redirectUri());
        if (verifiedGuild.isEmpty()) {
            throw ApiException.invalidExternalUrl("Discord did not accept the authorization code or returned no guild.");
        }
        String guildId = verifiedGuild.get();
        if (request.guildId() != null && !request.guildId().isBlank()
                && !guildId.equals(request.guildId().trim())) {
            throw ApiException.invalidExternalUrl("The Discord guild_id does not match the authorized server.");
        }
        invite.markUsed(now);
        CourseExternalGroup group = loadOrCreate(courseId, professorId);
        if (!guildId.equals(group.getDiscordGuildId())) {
            group.setDiscordChannelId(null);
        }
        group.setDiscordGuildId(guildId);
        if (isClosed(group)) {
            reactivate(group);
        }
        group.touch(professorId, now);
        return ExternalGroupView.from(groups.save(group), discord.isConfigured());
    }

    /**
     * Lists text channels in the guild the faculty bot already joined.
     *
     * @param courseId course identifier.
     * @return text and announcement channels.
     */
    @Transactional(readOnly = true)
    public DiscordGuildChannelsResponse listDiscordChannels(final UUID courseId) {
        requireDiscordBotConfigured();
        CourseExternalGroup group = groups.findById(courseId).orElse(null);
        if (group == null || group.getDiscordGuildId() == null || group.getDiscordGuildId().isBlank()) {
            throw ApiException.invalidExternalUrl("Invite the Discord bot to a server first.");
        }
        Optional<List<DiscordGuildChannelView>> channels = discord.listTextChannels(group.getDiscordGuildId());
        if (channels.isEmpty()) {
            throw ApiException.invalidExternalUrl("The bot cannot list channels in that server.");
        }
        return new DiscordGuildChannelsResponse(channels.get());
    }

    /**
     * Binds a group when the code is unused and not expired.
     *
     * @param rawCode code from the Telegram /start message.
     * @param chatId group chat id.
     * @return the course that was bound, or empty when the code must be ignored.
     */
    @Transactional
    public Optional<UUID> confirmBind(final String rawCode, final String chatId) {
        if (rawCode == null || rawCode.isBlank() || !isGroupChatId(chatId)) {
            return Optional.empty();
        }
        Optional<CourseExternalBindCode> found = codes.findByCodeHashAndUsedAtIsNull(hash(rawCode));
        if (found.isEmpty()) {
            return Optional.empty();
        }
        CourseExternalBindCode code = found.get();
        Instant now = clock.instant();
        if (!code.getExpiresAt().isAfter(now)) {
            return Optional.empty();
        }
        code.markUsed(now);
        CourseExternalGroup group = loadOrCreate(code.getCourseId(), code.getProfessorUserId());
        ExternalGroupView before = ExternalGroupView.from(group);
        group.setTelegramChatId(chatId);
        if (isClosed(group)) {
            reactivate(group);
        }
        group.touch(code.getProfessorUserId(), now);
        CourseExternalGroup saved = groups.save(group);
        announcer.announce(saved, before);
        return Optional.of(code.getCourseId());
    }

    /**
     * Stores the invite exported by the bot after a successful bind.
     *
     * @param courseId course that was just bound.
     * @param inviteUrl invite returned by Telegram.
     */
    @Transactional
    public void saveTelegramInvite(final UUID courseId, final String inviteUrl) {
        if (!ExternalUrlPolicy.isTelegramInvite(inviteUrl)) {
            return;
        }
        String invite = inviteUrl.trim();
        groups.findById(courseId).ifPresent(group -> {
            if (invite.equals(group.getTelegramInviteUrl())) {
                return;
            }
            ExternalGroupView before = ExternalGroupView.from(group);
            group.setTelegramInviteUrl(invite);
            // The bot publishes it on behalf of the professor who bound the group (the last to touch it),
            // and its time is when students were invited: the invitation centre sorts by it.
            group.touch(group.getUpdatedBy(), clock.instant());
            announcer.announce(groups.save(group), before);
        });
    }

    /**
     * Clears Telegram or Discord settings from a course group.
     *
     * @param courseId course identifier.
     * @param professorId professor who asked.
     * @param target telegram or discord.
     * @return the updated view after clearing.
     */
    @Transactional
    public ExternalGroupView unlink(final UUID courseId, final UUID professorId, final String target) {
        CourseExternalGroup group = loadOrCreate(courseId, professorId);
        if ("telegram".equalsIgnoreCase(target)) {
            group.setTelegramChatId(null);
            group.setTelegramInviteUrl(null);
            group.setTelegramThreadId(null);
        } else if ("discord".equalsIgnoreCase(target)) {
            group.setDiscordGuildId(null);
            group.setDiscordChannelId(null);
            group.setDiscordInviteUrl(null);
            group.setDiscordThreadId(null);
            group.setDiscordThreadName(null);
        } else {
            throw ApiException.invalidExternalUrl("Unknown unlink target: " + target);
        }
        group.touch(professorId, clock.instant());
        return ExternalGroupView.from(groups.save(group), discord.isConfigured());
    }

    private CourseExternalGroup loadOrCreate(final UUID courseId, final UUID professorId) {
        return groups.findById(courseId)
                .orElseGet(() -> new CourseExternalGroup(courseId, professorId, clock.instant()));
    }

    private static String applyInvite(final String raw, final boolean telegram) {
        if (raw == null) {
            return null;
        }
        if (raw.isBlank()) {
            return null;
        }
        return telegram ? ExternalUrlPolicy.requireTelegramInvite(raw) : ExternalUrlPolicy.requireDiscordInvite(raw);
    }

    private void applyDiscordBotFields(final CourseExternalGroup group,
                                       final UpdateExternalGroupRequest request) {
        if (request.discordGuildId() != null) {
            group.setDiscordGuildId(applySnowflake(request.discordGuildId(), "discord_guild_id"));
        }
        if (request.discordChannelId() != null) {
            String channelId = applySnowflake(request.discordChannelId(), "discord_channel_id");
            if (channelId != null && group.getDiscordGuildId() != null && !group.getDiscordGuildId().isBlank()) {
                Optional<List<DiscordGuildChannelView>> channels = discord.listTextChannels(group.getDiscordGuildId());
                if (channels.isPresent() && channels.get().stream().noneMatch(c -> channelId.equals(c.id()))) {
                    throw ApiException.invalidExternalUrl("The Discord channel does not belong to the linked server.");
                }
            }
            group.setDiscordChannelId(channelId);
        }
    }

    private static String applySnowflake(final String raw, final String field) {
        if (raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        if (!DiscordChannel.isSnowflake(value)) {
            throw ApiException.invalidExternalUrl("Invalid Discord " + field + ".");
        }
        return value;
    }

    private void requireDiscordBotConfigured() {
        if (!discord.isConfigured() || !discord.isUserOAuthConfigured()
                || discordBot.clientId().isBlank() || discordBot.redirectUri().isBlank()
                || discordInvites == null) {
            throw ApiException.invalidExternalUrl("The Discord bot is not configured.");
        }
    }

    private static String encode(final String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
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

    /**
     * Forgets the bound Telegram group so later posts skip it.
     * Commits on its own, even when the broadcast that noticed the block is retried.
     *
     * @param courseId course whose bot can no longer post.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void releaseTelegram(final UUID courseId) {
        groups.findById(courseId).ifPresent(group -> {
            group.setTelegramChatId(null);
            groups.save(group);
        });
    }

    /**
     * Accepts a Telegram chat id, which is a positive or negative integer.
     *
     * @param chatId candidate chat id.
     * @return true when the value is numeric.
     */
    public static boolean isGroupChatId(final String chatId) {
        if (chatId == null || !chatId.matches("-\\d+")) {
            return false;
        }
        try {
            return Long.parseLong(chatId) < 0;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    /**
     * Discord invite repository and OAuth settings, grouped so constructors stay small.
     *
     * @param invites unused invite states, or null when Discord invite is not wired.
     * @param bot application client id and redirect URI.
     */
    record DiscordInviteDeps(CourseDiscordBotInviteRepository invites, DiscordBotProperties bot) {

        /**
         * Settings used by tests that do not exercise Discord invite.
         *
         * @return empty invite support.
         */
        static DiscordInviteDeps missing() {
            return new DiscordInviteDeps(null, new DiscordBotProperties("", ""));
        }
    }
}
