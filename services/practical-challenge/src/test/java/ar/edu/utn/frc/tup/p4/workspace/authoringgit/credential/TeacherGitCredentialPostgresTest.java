package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.IssuedTeacherGitBootstrap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapExchange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapInvalidException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitTokenGenerator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitTokenHasher;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapRequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

/**
 * Persistence and concurrency behaviour of the teacher Git credential on real
 * PostgreSQL and the credential schema: hash-only rows, exactly one winner of
 * a concurrent bootstrap exchange, atomic consume plus authorization, and
 * immediate revocation and expiry.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "eureka.client.enabled=false",
        "app.teacher-git.base-url=https://practicos.example.test",
        "app.teacher-git.bootstrap-ttl=PT5M",
        "app.teacher-git.credential-ttl=P180D"})
@org.springframework.test.annotation.DirtiesContext
class TeacherGitCredentialPostgresTest {

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String PROFESSOR = "professor-1";
    private static final String OTHER_PROFESSOR = "professor-2";
    private static final String REPOSITORY = "https://github.com/org/template";
    private static final int EXCHANGE_CALLERS = 2;
    private static final long WAIT_SECONDS = 30;
    private static final String HEX_64 = "[0-9a-f]{64}";

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(TeacherGitCredentialPostgresTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private TeacherGitCredentialService service;

    @MockitoSpyBean
    private TeacherGitAuthorizationJpaRepository authorizations;

    @Autowired
    private TeacherGitTokenGenerator generator;

    @Autowired
    private TeacherGitTokenHasher hasher;

    @Autowired
    private JdbcTemplate jdbc;

    private TestRequestIdentity requestIdentity;

    @BeforeEach
    void cleanSlate() {
        reset(authorizations);
        requestIdentity = TestRequestIdentity.service(TEST_ORGANIZATION_ID);
    }

    @AfterEach
    void restoresRequestIdentity() {
        requestIdentity.close();
    }

    @Test
    void concurrentExchangeOfOneBootstrapHasExactlyOneWinner() throws Exception {
        String challenge = challenge(PROFESSOR, REPOSITORY);
        IssuedTeacherGitBootstrap issued = service.createBootstrap(challenge, PROFESSOR, request("Laptop"));

        List<ExchangeOutcome> outcomes = race(issued.bootstrapCode());

        assertThat(outcomes).filteredOn(outcome -> outcome.exchange() != null).hasSize(1);
        assertThat(outcomes).filteredOn(outcome -> outcome.failure() != null).hasSize(1);
        assertThat(outcomes.stream().filter(outcome -> outcome.failure() != null)
                .map(ExchangeOutcome::failure)).allMatch(TeacherGitBootstrapInvalidException.class::isInstance);
        assertThat(countAuthorizations(challenge)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teacher_git_bootstrap WHERE challenge_id = ?"
                + " AND consumed_at IS NOT NULL", Integer.class, challenge)).isEqualTo(1);
    }

    @Test
    void exchangePersistsOnlyHashesAndNeverTheClearSecrets() {
        String challenge = challenge(PROFESSOR, REPOSITORY);
        IssuedTeacherGitBootstrap issued = service.createBootstrap(challenge, PROFESSOR, request("Laptop"));

        TeacherGitBootstrapExchange exchange = service.exchange(issued.bootstrapCode());

        Map<String, Object> bootstrap = jdbc.queryForMap(
                "SELECT bootstrap_hash FROM teacher_git_bootstrap WHERE bootstrap_id = ?", issued.bootstrapId());
        String storedBootstrapHash = (String) bootstrap.get("bootstrap_hash");
        assertThat(storedBootstrapHash).isEqualTo(hasher.hash(issued.bootstrapCode()))
                .isNotEqualTo(issued.bootstrapCode()).matches(HEX_64);

        Map<String, Object> authorization = jdbc.queryForMap(
                "SELECT token_hash FROM teacher_git_authorization WHERE authorization_id = ?",
                exchange.authorizationId());
        String storedTokenHash = (String) authorization.get("token_hash");
        assertThat(storedTokenHash).isEqualTo(hasher.hash(exchange.bearerToken()))
                .isNotEqualTo(exchange.bearerToken()).matches(HEX_64);
        assertThat(exchange.bearerToken()).hasSizeGreaterThanOrEqualTo(43);
        assertThat(issued.bootstrapCode()).hasSizeGreaterThanOrEqualTo(43);
    }

    @Test
    void aFailureAfterConsumingTheBootstrapRollsBackTheConsumeAndTheAuthorization() {
        String challenge = challenge(PROFESSOR, REPOSITORY);
        IssuedTeacherGitBootstrap issued = service.createBootstrap(challenge, PROFESSOR, request("Laptop"));
        doThrow(new IllegalStateException("authorization insert failed"))
                .when(authorizations).save(any(TeacherGitAuthorizationEntity.class));

        assertThatThrownBy(() -> service.exchange(issued.bootstrapCode()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("authorization insert failed");

        assertThat(countAuthorizations(challenge)).isZero();
        assertThat(jdbc.queryForObject("SELECT consumed_at FROM teacher_git_bootstrap WHERE bootstrap_id = ?",
                Timestamp.class, issued.bootstrapId())).isNull();
    }

    @Test
    void revocationIsImmediateAndIdempotent() {
        String challenge = challenge(PROFESSOR, REPOSITORY);
        IssuedTeacherGitBootstrap issued = service.createBootstrap(challenge, PROFESSOR, request("Laptop"));
        TeacherGitBootstrapExchange exchange = service.exchange(issued.bootstrapCode());
        assertThat(service.authenticate(exchange.bearerToken())).isPresent();

        service.revoke(challenge, PROFESSOR, exchange.authorizationId());
        service.revoke(challenge, PROFESSOR, exchange.authorizationId());

        assertThat(service.authenticate(exchange.bearerToken())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT revoked_at FROM teacher_git_authorization WHERE authorization_id = ?",
                Timestamp.class, exchange.authorizationId())).isNotNull();
    }

    @Test
    void anExpiredCredentialIsRefusedImmediately() {
        String challenge = challenge(PROFESSOR, REPOSITORY);
        String bearer = generator.generate();
        insertAuthorization(challenge, PROFESSOR, hasher.hash(bearer), Instant.now().minusSeconds(60));

        assertThat(service.authenticate(bearer)).isEmpty();
    }

    @Test
    void aCredentialOfAnotherProfessorOrOfAnotherChallengeIsNotAccepted() {
        String challenge = challenge(PROFESSOR, REPOSITORY);
        IssuedTeacherGitBootstrap issued = service.createBootstrap(challenge, PROFESSOR, request("Laptop"));
        TeacherGitBootstrapExchange exchange = service.exchange(issued.bootstrapCode());

        String otherChallenge = challenge(OTHER_PROFESSOR, REPOSITORY);
        service.createBootstrap(otherChallenge, OTHER_PROFESSOR, request("Other"));

        assertThat(service.authenticate(exchange.bearerToken())).isPresent();
        assertThat(service.authenticate(generator.generate())).isEmpty();
    }

    private List<ExchangeOutcome> race(String bootstrapCode) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(EXCHANGE_CALLERS);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<ExchangeOutcome>> futures = java.util.stream.IntStream.range(0, EXCHANGE_CALLERS)
                    .mapToObj(index -> pool.submit(() -> {
                        start.await();
                        try {
                            return new ExchangeOutcome(service.exchange(bootstrapCode), null);
                        } catch (RuntimeException failure) {
                            return new ExchangeOutcome(null, failure);
                        }
                    }))
                    .toList();
            start.countDown();
            List<ExchangeOutcome> outcomes = new java.util.ArrayList<>();
            for (Future<ExchangeOutcome> future : futures) {
                outcomes.add(future.get(WAIT_SECONDS, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private String challenge(String owner, String repositoryUrl) {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO languages (language_id, name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id, name, language_id, version, is_active)"
                + " VALUES (?, 'test', ?, 1, true)", profile, language);
        jdbc.update("INSERT INTO challenge_types (challenge_type_id, profile_id, modification_datetime,"
                + " version, is_active, allow_multifile) VALUES (?, ?, ?, 1, true, false)",
                type, profile, Timestamp.from(Instant.now()));
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, challenge_type_id, statement,"
                + " repository_url, version_commit_sha, user_creator_id, creation_datetime, version, organization_id)"
                + " VALUES (?, ?, 'statement', ?, 'sha', ?, ?, 1, ?)",
                challenge, type, repositoryUrl, owner, Timestamp.from(Instant.now()), TEST_ORGANIZATION_ID);
        return challenge;
    }

    private void insertAuthorization(String challenge, String owner, String tokenHash, Instant expiresAt) {
        jdbc.update("INSERT INTO teacher_git_authorization (authorization_id, owner_user_id, challenge_id,"
                + " device_label, repository_url, token_hash, created_at, expires_at)"
                + " VALUES (?, ?, ?, 'Laptop', ?, ?, ?, ?)",
                UUID.randomUUID(), owner, challenge, REPOSITORY, tokenHash,
                Timestamp.from(Instant.now().minusSeconds(120)), Timestamp.from(expiresAt));
    }

    private int countAuthorizations(String challenge) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teacher_git_authorization WHERE challenge_id = ?",
                Integer.class, challenge);
    }

    private record ExchangeOutcome(TeacherGitBootstrapExchange exchange, RuntimeException failure) {
    }

    private static TeacherGitBootstrapRequest request(String label) {
        TeacherGitBootstrapRequest request = new TeacherGitBootstrapRequest();
        request.setDeviceLabel(label);
        return request;
    }
}
