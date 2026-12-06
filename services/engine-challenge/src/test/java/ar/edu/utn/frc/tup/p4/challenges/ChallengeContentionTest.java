package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.platform.config.HttpClientConfig;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.TheoreticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import com.sun.net.httpserver.HttpServer;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Exercises lock contention and real HTTP deadlines, not live platform integration. */
@SpringBootTest(classes = {ChallengeWebFixture.class, ChallengesConfiguration.class,
        ChallengeContentionTest.Transport.class}, properties = {
    "app.challenges.write-lock-timeout-ms=500",
    "app.challenges.write-slow-threshold-ms=100",
    "app.http.connect-timeout-ms=1000",
    "app.http.read-timeout-ms=2000",
    "app.theoretical-challenge.content-exists-path=/content/{id}",
    "app.theoretical-challenge.service-id=theoretical",
    "app.theoretical-challenge.scope=content.read",
    "spring.datasource.hikari.maximum-pool-size=3",
    "spring.jpa.show-sql=false"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ChallengeContentionTest {
    /** Template the Tema 04 call is observed by: the route plus the organization scope, never an id. */
    private static final String CONTENT_URI_TEMPLATE = "/content/{id}?organization_id={organizationId}";
    private static final String BASE = "/api/engine-challenge/challenges/";
    private static final UUID OWNER = UUID.randomUUID();
    private static final ControlledHttp HTTP = new ControlledHttp();
    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(ChallengeContentionTest.class);
    @Autowired MockMvc http;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired MeterRegistry meters;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired PracticalContentReceiptRepository receipts;
    @MockitoBean GatewayServiceTokenProvider tokens;
    @MockitoBean CourseParametersProvider parameters;
    @MockitoBean GatewayPracticalChallengeClient practical;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
        properties.add("app.gateway-url", HTTP::url);
    }

    @BeforeEach
    void prepare() {
        jdbc.execute("TRUNCATE challenge, practical_content_receipt CASCADE");
        HTTP.reset();
        when(tokens.tokenFor("theoretical", "content.read")).thenReturn("test-token");
        when(parameters.current()).thenReturn(CourseParametersFixtures.global());
    }

    @AfterEach
    void releaseRemoteCall() {
        HTTP.release.countDown();
    }

    @AfterAll
    static void closeTransport() {
        HTTP.close();
    }

    @Test
    void waitingWriterTimesOutWithoutPartialWritesAndCanRetryAfterPublication() throws Exception {
        UUID id = draft();
        long committed = count("engine.challenge.write.duration", "committed");
        long rolledBack = count("engine.challenge.write.duration", "rolled_back");
        try (var pool = Executors.newFixedThreadPool(2)) {
            var publication = pool.submit(() -> publish(id));
            try {
                assertThat(HTTP.entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(meters.get("engine.challenge.write.active").longTaskTimer().activeTasks()).isEqualTo(1);
                var waiting = pool.submit(() -> edit(id));
                await().pollInterval(10, TimeUnit.MILLISECONDS).atMost(2, TimeUnit.SECONDS).until(() ->
                        jdbc.queryForObject("""
                                SELECT COUNT(*) FROM pg_stat_activity
                                WHERE datname = current_database() AND wait_event_type = 'Lock'
                                  AND query LIKE '%challenge%'
                                """, Long.class) > 0);
                assertThat(meters.get("engine.challenge.lock.active").longTaskTimer().activeTasks()).isEqualTo(1);
                waiting.get(5, TimeUnit.SECONDS).andExpect(status().isServiceUnavailable())
                        .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));
                assertThat(challenges.findById(id).orElseThrow().getStatus()).isEqualTo(ChallengeStatus.DRAFT);
                assertThat(versions.findByChallengeIdAndVersionNumber(id, 1).orElseThrow().getContentReference()).isNull();
                assertThat(receipts.findById(id)).isEmpty();
                assertThat(count("engine.challenge.lock.acquisition", "timeout")).isEqualTo(1);
                assertThat(count("engine.challenge.write.duration", "rolled_back")).isEqualTo(rolledBack + 1);
                assertThat(meters.get("engine.challenge.write.active").longTaskTimer().activeTasks()).isEqualTo(1);
                assertThat(jdbc.queryForObject("SHOW lock_timeout", String.class)).isEqualTo("0");
            } finally {
                HTTP.release.countDown();
            }
            publication.get(5, TimeUnit.SECONDS).andExpect(status().isOk());
        }
        assertThat(count("engine.challenge.write.duration", "committed")).isEqualTo(committed + 1);
        assertThat(receipts.findById(id)).isPresent();
        edit(id).andExpect(status().isOk()).andExpect(jsonPath("$.current_version").value(2));
        assertThat(challenges.findById(id).orElseThrow().getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertIdleTelemetryAndPool();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void remoteReadTimeoutRollsBackPublicationReleasesTheLockAndRecordsHttpFailure(boolean headersBeforeBody)
            throws Exception {
        HTTP.headersBeforeBody = headersBeforeBody;
        UUID id = draft();
        long rolledBack = count("engine.challenge.write.duration", "rolled_back");
        long httpFailures = httpFailureCount();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var publication = pool.submit(() -> publish(id));
            assertThat(HTTP.entered.await(5, TimeUnit.SECONDS)).isTrue();
            publication.get(5, TimeUnit.SECONDS).andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));
        }
        assertThat(challenges.findById(id).orElseThrow().getStatus()).isEqualTo(ChallengeStatus.DRAFT);
        assertThat(receipts.findById(id)).isEmpty();
        assertThat(versions.findByChallengeIdAndVersionNumber(id, 1).orElseThrow().getContentReference()).isNull();
        assertThat(count("engine.challenge.write.duration", "rolled_back")).isEqualTo(rolledBack + 1);
        assertThat(httpFailureCount()).isEqualTo(httpFailures + 1);
        assertThat(meters.getMeters()).allSatisfy(meter -> assertThat(meter.getId().getTags())
                .noneSatisfy(tag -> assertThat(tag.getValue()).contains(id.toString())));
        edit(id).andExpect(status().isOk()).andExpect(jsonPath("$.current_version").value(2));
        assertThat(jdbc.queryForObject("SHOW lock_timeout", String.class)).isEqualTo("0");
        assertIdleTelemetryAndPool();
    }

    private void assertIdleTelemetryAndPool() {
        assertThat(meters.get("engine.challenge.write.active").longTaskTimer().activeTasks()).isZero();
        assertThat(meters.get("engine.challenge.lock.active").longTaskTimer().activeTasks()).isZero();
        assertThat(((HikariDataSource) dataSource).getHikariPoolMXBean().getActiveConnections()).isZero();
    }


    private long httpFailureCount() {
        return meters.find("http.client.requests").tag("uri", CONTENT_URI_TEMPLATE).timers().stream()
                .filter(timer -> timer.getId().getTag("exception") != null
                        && !"none".equals(timer.getId().getTag("exception")))
                .mapToLong(Timer::count).sum();
    }

    private long count(String metric, String outcome) {
        Timer timer = meters.find(metric).tag("outcome", outcome).timer();
        return timer == null ? 0 : timer.count();
    }

    private UUID draft() {
        UUID id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id).authorId(OWNER).createdBy(OWNER).createdAt(now)
                .type(ChallengeType.THEORETICAL).status(ChallengeStatus.DRAFT).currentVersion(1).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(id).versionNumber(1)
                .title("Controlled content").difficulty(ChallengeDifficulty.BASIC).mandatory(true).retries(0)
                .approvalThreshold(60).changedFields(Set.of()).createdBy(OWNER).createdAt(now).build());
        return id;
    }

    private ResultActions publish(UUID id) throws Exception {
        return http.perform(patch(BASE + id + "/estado").header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, OWNER.toString()).header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                .contentType("application/json").content("{\"status\":\"PUBLISHED\"}"));
    }

    private ResultActions edit(UUID id) throws Exception {
        return http.perform(put(BASE + id).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, OWNER.toString()).header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                .contentType("application/json")
                .content("{\"title\":\"Edited content\",\"difficulty\":\"BASIC\",\"retries\":0,"
                        + "\"approval_threshold\":60,\"base_version\":1}"));
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({HttpClientConfig.class, GatewayTheoreticalChallengeClient.class})
    @EnableConfigurationProperties(TheoreticalChallengeGatewayProperties.class)
    static class Transport {
    }

    private static final class ControlledHttp implements AutoCloseable {
        private final HttpServer server;
        private final ExecutorService workers = Executors.newFixedThreadPool(2);
        private volatile CountDownLatch entered;
        private volatile CountDownLatch release;
        private volatile boolean headersBeforeBody;

        private ControlledHttp() {
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            } catch (IOException failure) {
                throw new IllegalStateException("Cannot start controlled HTTP transport", failure);
            }
            server.setExecutor(workers);
            server.createContext("/content/", exchange -> {
                CountDownLatch currentRelease = release;
                boolean headersSent = headersBeforeBody;
                try {
                    if (headersSent) {
                        exchange.getResponseHeaders().set("Content-Type", "application/json");
                        exchange.sendResponseHeaders(200, 0);
                    }
                    entered.countDown();
                    if (currentRelease.await(5, TimeUnit.SECONDS)) {
                        String id = exchange.getRequestURI().getPath().substring("/content/".length());
                        byte[] body = ("{\"challenge_id\":\"" + id + "\",\"content_exists\":true}")
                                .getBytes(StandardCharsets.UTF_8);
                        if (!headersSent) {
                            exchange.getResponseHeaders().set("Content-Type", "application/json");
                            exchange.sendResponseHeaders(200, body.length);
                        }
                        exchange.getResponseBody().write(body);
                    }
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                } catch (IOException disconnectedClient) {
                    // Expected when the test deliberately exceeds the client's read deadline.
                } finally {
                    exchange.close();
                }
            });
            server.start();
        }

        private String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        private void reset() {
            entered = new CountDownLatch(1);
            release = new CountDownLatch(1);
            headersBeforeBody = false;
        }

        @Override
        public void close() {
            server.stop(0);
            workers.shutdownNow();
        }
    }
}
