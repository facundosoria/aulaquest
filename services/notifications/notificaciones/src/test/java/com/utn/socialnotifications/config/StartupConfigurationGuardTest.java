package com.utn.socialnotifications.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class StartupConfigurationGuardTest {

    @Test
    void refusesToStartWithoutAProfile() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> StartupConfigurationGuard.check(new MockEnvironment()));

        assertTrue(error.getMessage().contains("SPRING_PROFILES_ACTIVE"));
    }

    @Test
    void devStartsWithItsLocalDefaults() {
        MockEnvironment dev = new MockEnvironment().withProperty("spring.datasource.url", "jdbc:h2:mem:testdb");
        dev.setActiveProfiles("dev");

        assertDoesNotThrow(() -> StartupConfigurationGuard.check(dev));
    }

    @Test
    void theSharedDevStackStartsWithLocalhost() {
        MockEnvironment kafka = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/notificaciones")
                .withProperty("spring.datasource.password", "from-env")
                .withProperty("app.chat.encryption.keys", "stack:from-env")
                .withProperty("app.chat.encryption.active-key", "stack");
        kafka.setActiveProfiles("kafka");

        assertDoesNotThrow(() -> StartupConfigurationGuard.check(kafka));
    }

    @Test
    void theSharedDevStackNeedsTheChatEncryptionKeys() {
        MockEnvironment kafka = new MockEnvironment().withProperty("spring.datasource.password", "from-env")
                .withProperty("app.chat.encryption.keys", "")
                .withProperty("app.chat.encryption.active-key", "${CHAT_ENCRYPTION_ACTIVE_KEY}");
        kafka.setActiveProfiles("kafka");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> StartupConfigurationGuard.check(kafka));

        assertTrue(error.getMessage().contains("CHAT_ENCRYPTION_KEYS is not set"));
        assertTrue(error.getMessage().contains("CHAT_ENCRYPTION_ACTIVE_KEY is not set"));
    }

    @Test
    void theSharedDevStackNeedsTheDatabasePassword() {
        MockEnvironment kafka = new MockEnvironment().withProperty("spring.datasource.password", "${DB_PASSWORD}");
        kafka.setActiveProfiles("kafka");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> StartupConfigurationGuard.check(kafka));

        assertTrue(error.getMessage().contains("DB_PASSWORD is not set"));
    }

    @Test
    void thePublicDevelopmentKeyIsRefusedOutsideTheDevProfile() {
        MockEnvironment kafka = new MockEnvironment().withProperty("spring.datasource.password", "from-env")
                .withProperty("app.chat.encryption.keys", "dev:G4J8Dh7X3N2EtyGFCA9n+ZOuQeZzGx+R6Dc6kaeYwCQ=")
                .withProperty("app.chat.encryption.active-key", "dev");
        kafka.setActiveProfiles("kafka");
        assertTrue(assertThrows(IllegalStateException.class, () -> StartupConfigurationGuard.check(kafka))
                .getMessage().contains("public development key"));

        MockEnvironment renamed = complete()
                .withProperty("app.chat.encryption.keys", "prod1:G4J8Dh7X3N2EtyGFCA9n+ZOuQeZzGx+R6Dc6kaeYwCQ=");
        assertTrue(assertThrows(IllegalStateException.class, () -> StartupConfigurationGuard.check(renamed))
                .getMessage().contains("public development key"));

        MockEnvironment dev = new MockEnvironment()
                .withProperty("app.chat.encryption.keys", "dev:G4J8Dh7X3N2EtyGFCA9n+ZOuQeZzGx+R6Dc6kaeYwCQ=")
                .withProperty("app.chat.encryption.active-key", "dev");
        dev.setActiveProfiles("dev");
        assertDoesNotThrow(() -> StartupConfigurationGuard.check(dev));
    }

    @Test
    void prodWithoutEnvironmentListsEveryMissingVariable() {
        MockEnvironment prod = new MockEnvironment()
                .withProperty("spring.datasource.url", "${DB_URL}")
                .withProperty("app.client-secret", "${APP_CLIENT_SECRET}");
        prod.setActiveProfiles("prod", "kafka");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> StartupConfigurationGuard.check(prod));

        String message = error.getMessage();
        for (String variable : new String[] {"DB_URL", "DB_USERNAME", "DB_PASSWORD", "KAFKA_BOOTSTRAP_SERVERS",
                "REDIS_HOST", "MAIL_HOST", "MAIL_PORT", "MAIL_FROM", "GATEWAY_URL", "APP_CLIENT_SECRET",
                "NOTIFICATIONS_ADMIN_USER_IDS", "CHAT_ENCRYPTION_KEYS", "CHAT_ENCRYPTION_ACTIVE_KEY"}) {
            assertTrue(message.contains(variable), variable + " missing from: " + message);
        }
        // The bounce webhook token is optional: without it the webhook refuses every call.
        assertFalse(message.contains("MAIL_BOUNCE_TOKEN"));
        assertFalse(message.contains("TELEGRAM_BOT_TOKEN"));
        assertFalse(message.contains("TELEGRAM_BOT_USERNAME"));
    }

    @Test
    void prodRefusesBlankSecretsAndLocalhostEndpoints() {
        MockEnvironment prod = complete();
        prod.setProperty("app.client-secret", "   ");
        prod.setProperty("spring.data.redis.host", "localhost");
        prod.setProperty("spring.kafka.bootstrap-servers", "127.0.0.1:9094");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> StartupConfigurationGuard.check(prod));

        assertTrue(error.getMessage().contains("APP_CLIENT_SECRET is not set"));
        assertTrue(error.getMessage().contains("REDIS_HOST points to the local machine"));
        assertTrue(error.getMessage().contains("KAFKA_BOOTSTRAP_SERVERS points to the local machine"));
        assertFalse(error.getMessage().contains("DB_URL"));
    }

    @Test
    void prodStartsSuccessfullyWhenTelegramIsDisabledWithoutCredentials() {
        MockEnvironment prod = complete()
                .withProperty("app.channels.telegram.enabled", "false")
                .withProperty("app.channels.telegram.bot-token", "")
                .withProperty("app.channels.telegram.bot-username", "");

        assertDoesNotThrow(() -> StartupConfigurationGuard.check(prod));
    }

    @Test
    void prodRefusesToStartWhenTelegramIsEnabledWithoutCredentials() {
        MockEnvironment prod = complete()
                .withProperty("app.channels.telegram.enabled", "true")
                .withProperty("app.channels.telegram.bot-token", "")
                .withProperty("app.channels.telegram.bot-username", "   ");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> StartupConfigurationGuard.check(prod));

        assertTrue(error.getMessage().contains("TELEGRAM_BOT_TOKEN is not set"));
        assertTrue(error.getMessage().contains("TELEGRAM_BOT_USERNAME is not set"));
    }

    @Test
    void prodStartsSuccessfullyWhenTelegramIsEnabledWithCredentials() {
        MockEnvironment prod = complete()
                .withProperty("app.channels.telegram.enabled", "true")
                .withProperty("app.channels.telegram.bot-token", "123456:ABC-DEF1234ghIkl-zyx57W2v1u123ew11")
                .withProperty("app.channels.telegram.bot-username", "facultad_bot");

        assertDoesNotThrow(() -> StartupConfigurationGuard.check(prod));
    }

    @Test
    void prodStartsWithoutTheMailBounceToken() {
        MockEnvironment withoutToken = complete();
        MockEnvironment blankToken = complete().withProperty("app.mailing.bounce-token", "   ");

        assertDoesNotThrow(() -> StartupConfigurationGuard.check(withoutToken));
        assertDoesNotThrow(() -> StartupConfigurationGuard.check(blankToken));
    }

    @Test
    void prodStartsWhenEverythingComesFromTheEnvironment() {
        assertDoesNotThrow(() -> StartupConfigurationGuard.check(complete()));
    }

    @Test
    void eurekaUrlIsRequiredOnlyWhileEurekaIsEnabled() {
        MockEnvironment enabled = complete().withProperty("eureka.client.enabled", "true");
        assertThrows(IllegalStateException.class, () -> StartupConfigurationGuard.check(enabled));

        MockEnvironment withUrl = complete().withProperty("eureka.client.enabled", "true")
                .withProperty("eureka.client.service-url.defaultZone", "http://registry:8761/eureka/");
        assertDoesNotThrow(() -> StartupConfigurationGuard.check(withUrl));
    }

    @Test
    void smtpCredentialsAreRequiredOnlyWithSmtpAuth() {
        MockEnvironment auth = complete().withProperty("spring.mail.properties.mail.smtp.auth", "true");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> StartupConfigurationGuard.check(auth));

        assertTrue(error.getMessage().contains("MAIL_USERNAME"));
        assertTrue(error.getMessage().contains("MAIL_PASSWORD"));
    }

    private static MockEnvironment complete() {
        MockEnvironment prod = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://notifications-db:5432/notificaciones")
                .withProperty("spring.datasource.username", "notificaciones")
                .withProperty("spring.datasource.password", "from-vault")
                .withProperty("spring.kafka.bootstrap-servers", "kafka:9092")
                .withProperty("spring.data.redis.host", "redis")
                .withProperty("spring.mail.host", "smtp.example.org")
                .withProperty("spring.mail.port", "587")
                .withProperty("app.mailing.from", "no-reply@example.org")
                .withProperty("app.gateway-url", "http://gateway:9000")
                .withProperty("app.client-secret", "from-vault")
                .withProperty("app.chat.moderation.llm.endpoint", "http://gateway:9000/api/llm/moderation/v1/decisions")
                .withProperty("app.chat.directory.endpoint", "http://gateway:9000/api/users")
                .withProperty("app.notifications.recipients.admin-user-ids", "8f9c2a1e-0000-4000-8000-000000000001")
                .withProperty("app.chat.encryption.keys", "prod1:from-vault")
                .withProperty("app.chat.encryption.active-key", "prod1");
        prod.setActiveProfiles("prod", "kafka");
        return prod;
    }
}
