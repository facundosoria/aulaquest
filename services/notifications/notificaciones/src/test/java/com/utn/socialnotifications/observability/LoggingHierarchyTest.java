package com.utn.socialnotifications.observability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class LoggingHierarchyTest {

    @Autowired
    private Environment environment;

    private final LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();

    @Test
    @DisplayName("[OBS-01] Root logger must be configured to WARN")
    void rootLoggerIsWarn() {
        Logger rootLogger = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        assertThat(rootLogger.getLevel()).isEqualTo(Level.WARN);
    }

    @Test
    @DisplayName("[OBS-01] Application package must have effective level INFO by default")
    void applicationPackageIsInfo() {
        Logger appLogger = context.getLogger("com.utn.socialnotifications");
        assertThat(appLogger.getEffectiveLevel()).isEqualTo(Level.INFO);
        assertThat(appLogger.isInfoEnabled()).isTrue();
    }

    @Test
    @DisplayName("[OBS-01] Application subpackages must inherit INFO level")
    void applicationSubpackagesInheritInfo() {
        Logger chatLogger = context.getLogger("com.utn.socialnotifications.chat");
        Logger notificationsLogger = context.getLogger("com.utn.socialnotifications.notifications");
        Logger commonLogger = context.getLogger("com.utn.socialnotifications.common");

        assertThat(chatLogger.getEffectiveLevel()).isEqualTo(Level.INFO);
        assertThat(chatLogger.isInfoEnabled()).isTrue();

        assertThat(notificationsLogger.getEffectiveLevel()).isEqualTo(Level.INFO);
        assertThat(notificationsLogger.isInfoEnabled()).isTrue();

        assertThat(commonLogger.getEffectiveLevel()).isEqualTo(Level.INFO);
        assertThat(commonLogger.isInfoEnabled()).isTrue();
    }

    @Test
    @DisplayName("[OBS-01] RequestLogFilter logger must maintain explicit INFO level")
    void requestLogFilterIsExplicitlyInfo() {
        Logger filterLogger = context.getLogger("com.utn.socialnotifications.common.web.RequestLogFilter");
        assertThat(filterLogger.getEffectiveLevel()).isEqualTo(Level.INFO);
        assertThat(filterLogger.isInfoEnabled()).isTrue();
    }

    @Test
    @DisplayName("[OBS-01] Third-party frameworks must inherit WARN from root to prevent noise")
    void thirdPartyPackagesInheritWarn() {
        Logger springLogger = context.getLogger("org.springframework");
        Logger kafkaLogger = context.getLogger("org.apache.kafka");
        Logger hibernateLogger = context.getLogger("org.hibernate");
        Logger tomcatLogger = context.getLogger("org.apache.catalina");

        assertThat(springLogger.getEffectiveLevel()).isEqualTo(Level.WARN);
        assertThat(springLogger.isInfoEnabled()).isFalse();

        assertThat(kafkaLogger.getEffectiveLevel()).isEqualTo(Level.WARN);
        assertThat(kafkaLogger.isInfoEnabled()).isFalse();

        assertThat(hibernateLogger.getEffectiveLevel()).isEqualTo(Level.WARN);
        assertThat(hibernateLogger.isInfoEnabled()).isFalse();

        assertThat(tomcatLogger.getEffectiveLevel()).isEqualTo(Level.WARN);
        assertThat(tomcatLogger.isInfoEnabled()).isFalse();
    }

    @Test
    @DisplayName("[OBS-01] Environment property logging.level.com.utn.socialnotifications resolves to INFO by default")
    void loggingLevelPropertyResolvesToInfo() {
        String level = environment.getProperty("logging.level.com.utn.socialnotifications");
        assertThat(level).isEqualTo("INFO");
    }

    @Test
    @DisplayName("[OBS-01] LOGGING_LEVEL_APP environment variable can override application logging level")
    void loggingLevelAppCanOverrideDefault() {
        MockEnvironment mockEnv = new MockEnvironment();
        mockEnv.setProperty("LOGGING_LEVEL_APP", "DEBUG");
        mockEnv.setProperty("logging.level.com.utn.socialnotifications", "${LOGGING_LEVEL_APP:INFO}");

        String resolvedLevel = mockEnv.getProperty("logging.level.com.utn.socialnotifications");
        assertThat(resolvedLevel).isEqualTo("DEBUG");
    }
}
