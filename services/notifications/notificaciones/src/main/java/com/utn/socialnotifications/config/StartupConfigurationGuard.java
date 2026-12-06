package com.utn.socialnotifications.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Profiles;

/**
 * Refuses to start the service with a configuration that is not meant for it.
 *
 * <ul>
 *   <li>No active profile: without one the service would boot with nothing configured, so it asks for
 *       {@code SPRING_PROFILES_ACTIVE} ({@code dev}, {@code kafka} or {@code prod}).</li>
 *   <li>{@code kafka} (shared dev stack): the database password and the chat encryption keys have no
 *       default, so they must be set, and the public development key is refused.</li>
 *   <li>{@code prod}: every connection setting and secret must come from the environment. A missing,
 *       blank or {@code localhost} value stops the start-up, and the message lists all of them so the
 *       deployment is fixed in one pass.</li>
 * </ul>
 *
 * <p>The check is needed because Spring Boot binds an unresolved {@code ${VAR}} as literal text: without
 * it, a missing variable would surface later as a wrong host or a failed login, not as a missing value.
 *
 * <p>It runs when the environment is ready, before any bean is created. It is registered in
 * {@code Application.main} only, so tests that build their own context are not affected.
 */
// AvoidUsingHardCodedIP: LOCAL_HOSTS is a deny-list of loopback addresses, not an address in use.
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.AvoidUsingHardCodedIP"})
public final class StartupConfigurationGuard implements ApplicationListener<ApplicationEnvironmentPreparedEvent> {

    /** Profile that must not use defaults. */
    private static final String PROD = "prod";

    /** Infrastructure profile of the shared dev stack. */
    private static final String KAFKA = "kafka";

    /** Database password, without default outside dev. */
    private static final Requirement DATABASE_PASSWORD =
            Requirement.value("spring.datasource.password", "SPRING_DATASOURCE_PASSWORD or DB_PASSWORD");

    /** Keys that encrypt the chat messages, one set per environment. */
    private static final Requirement ENCRYPTION_KEYS =
            Requirement.value("app.chat.encryption.keys", "CHAT_ENCRYPTION_KEYS");

    /** Key new chat messages are encrypted with. */
    private static final Requirement ENCRYPTION_ACTIVE_KEY =
            Requirement.value("app.chat.encryption.active-key", "CHAT_ENCRYPTION_ACTIVE_KEY");

    /** Telegram bot token, required only when the channel is enabled. */
    private static final Requirement TELEGRAM_BOT_TOKEN =
            Requirement.value("app.channels.telegram.bot-token", "TELEGRAM_BOT_TOKEN");

    /** Telegram bot username, required only when the channel is enabled. */
    private static final Requirement TELEGRAM_BOT_USERNAME =
            Requirement.value("app.channels.telegram.bot-username", "TELEGRAM_BOT_USERNAME");

    /** Id of the public development key of application-dev.properties. */
    private static final String PUBLIC_DEV_KEY_ID = "dev";

    /** Material of that key: it is in the repository, so it protects nothing. */
    private static final String PUBLIC_DEV_KEY = "G4J8Dh7X3N2EtyGFCA9n+ZOuQeZzGx+R6Dc6kaeYwCQ=";

    /** Hosts that never belong to a deployed service. */
    private static final List<String> LOCAL_HOSTS = List.of("localhost", "127.0.0.1", "[::1]", "0.0.0.0");

    /** Settings every prod deployment must provide. */
    private static final List<Requirement> PROD_REQUIREMENTS = List.of(
            Requirement.endpoint("spring.datasource.url", "SPRING_DATASOURCE_URL or DB_URL"),
            Requirement.value("spring.datasource.username", "SPRING_DATASOURCE_USERNAME or DB_USERNAME"),
            DATABASE_PASSWORD,
            Requirement.endpoint("spring.kafka.bootstrap-servers", "KAFKA_BOOTSTRAP_SERVERS"),
            Requirement.endpoint("spring.data.redis.host", "REDIS_HOST"),
            Requirement.endpoint("spring.mail.host", "MAIL_HOST"),
            Requirement.value("spring.mail.port", "MAIL_PORT"),
            Requirement.value("app.mailing.from", "MAIL_FROM"),
            Requirement.endpoint("app.gateway-url", "GATEWAY_URL"),
            Requirement.value("app.client-secret", "APP_CLIENT_SECRET"),
            Requirement.endpoint("app.chat.moderation.llm.endpoint", "LLM_MODERATION_ENDPOINT or GATEWAY_URL"),
            Requirement.endpoint("app.chat.directory.endpoint", "USERS_DIRECTORY_ENDPOINT or GATEWAY_URL"),
            Requirement.value("app.notifications.recipients.admin-user-ids", "NOTIFICATIONS_ADMIN_USER_IDS"),
            ENCRYPTION_KEYS,
            ENCRYPTION_ACTIVE_KEY);

    @Override
    public void onApplicationEvent(final ApplicationEnvironmentPreparedEvent event) {
        check(event.getEnvironment());
    }

    /**
     * Checks the environment.
     *
     * @param environment prepared environment.
     * @throws IllegalStateException when the service must not start.
     */
    public static void check(final ConfigurableEnvironment environment) {
        if (environment.getActiveProfiles().length == 0) {
            throw new IllegalStateException("No Spring profile is active. Set SPRING_PROFILES_ACTIVE to dev "
                    + "(local, H2), kafka (shared dev stack) or prod (deployments).");
        }
        List<String> problems = new ArrayList<>();
        if (!environment.acceptsProfiles(Profiles.of(PROD))) {
            if (environment.acceptsProfiles(Profiles.of(KAFKA))) {
                DATABASE_PASSWORD.verify(environment, problems);
                ENCRYPTION_KEYS.verify(environment, problems);
                ENCRYPTION_ACTIVE_KEY.verify(environment, problems);
                rejectPublicDevKey(environment, problems);
            }
            fail(KAFKA, problems);
            return;
        }
        for (Requirement requirement : PROD_REQUIREMENTS) {
            requirement.verify(environment, problems);
        }
        rejectPublicDevKey(environment, problems);
        if (isTrue(environment, "eureka.client.enabled")) {
            Requirement.endpoint("eureka.client.service-url.defaultZone", "EUREKA_URL (or EUREKA_ENABLED=false)")
                    .verify(environment, problems);
        }
        if (isTrue(environment, "spring.mail.properties.mail.smtp.auth")) {
            Requirement.value("spring.mail.username", "MAIL_USERNAME").verify(environment, problems);
            Requirement.value("spring.mail.password", "MAIL_PASSWORD").verify(environment, problems);
        }
        if (isTrue(environment, "app.channels.telegram.enabled")) {
            TELEGRAM_BOT_TOKEN.verify(environment, problems);
            TELEGRAM_BOT_USERNAME.verify(environment, problems);
        }
        fail(PROD, problems);
    }

    /**
     * Refuses the development key outside the dev profile: it is in the repository, so a stack that
     * uses it stores messages that anybody can decrypt.
     *
     * @param environment prepared environment.
     * @param problems where the refusal is added.
     */
    private static void rejectPublicDevKey(final ConfigurableEnvironment environment, final List<String> problems) {
        final String keys = read(environment, "app.chat.encryption.keys");
        final String active = read(environment, "app.chat.encryption.active-key");
        if (keys.contains(PUBLIC_DEV_KEY) || PUBLIC_DEV_KEY_ID.equals(active)) {
            problems.add("CHAT_ENCRYPTION_KEYS uses the public development key (id 'dev' or its value); "
                    + "generate one for this environment with: openssl rand -base64 32");
        }
    }

    private static void fail(final String profile, final List<String> problems) {
        if (!problems.isEmpty()) {
            throw new IllegalStateException("The " + profile + " profile cannot start with this configuration:\n  - "
                    + String.join("\n  - ", problems));
        }
    }

    private static boolean isTrue(final ConfigurableEnvironment environment, final String key) {
        return "true".equalsIgnoreCase(read(environment, key));
    }

    private static String read(final ConfigurableEnvironment environment, final String key) {
        try {
            String value = environment.getProperty(key);
            return value == null ? "" : value.trim();
        } catch (IllegalArgumentException unresolved) {
            return "";
        }
    }

    /**
     * One required setting.
     *
     * @param key property name.
     * @param variables environment variables that provide it.
     * @param endpoint {@code true} when it must not point at the local machine.
     */
    private record Requirement(String key, String variables, boolean endpoint) {

        static Requirement value(final String key, final String variables) {
            return new Requirement(key, variables, false);
        }

        static Requirement endpoint(final String key, final String variables) {
            return new Requirement(key, variables, true);
        }

        void verify(final ConfigurableEnvironment environment, final List<String> problems) {
            String value = read(environment, key);
            if (value.isEmpty()) {
                problems.add(variables + " is not set (" + key + ")");
            } else if (endpoint && pointsToLocalMachine(value)) {
                problems.add(variables + " points to the local machine (" + key + ")");
            }
        }

        private static boolean pointsToLocalMachine(final String value) {
            String lower = value.toLowerCase(Locale.ROOT);
            return LOCAL_HOSTS.stream().anyMatch(lower::contains);
        }
    }
}
