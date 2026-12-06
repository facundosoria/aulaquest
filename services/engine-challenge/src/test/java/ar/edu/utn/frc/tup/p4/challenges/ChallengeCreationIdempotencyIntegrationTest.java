package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeCreationIdempotencyEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeCreationIdempotencyRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Challenge creation with an Idempotency-Key against a real PostgreSQL (sheet row 79). */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false",
        "app.practical-challenge.reconciliation.enabled=false",
        "app.theoretical-challenge.reconciliation.enabled=false",
        "app.marketplace.copy.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ChallengeCreationIdempotencyIntegrationTest {
    static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(ChallengeCreationIdempotencyIntegrationTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("eureka.client.enabled", () -> "false");
    }

    @Autowired ChallengeLifecycle lifecycle;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeCreationIdempotencyRepository keys;
    @Autowired OutboxEventRepository outbox;
    @Autowired JdbcTemplate jdbc;
    /** The initial version is the last write of a creation: failing it fails the creation after the key is claimed. */
    @MockitoSpyBean ChallengeVersionRepository versions;
    /** Creating inside a course asks Courses whether the author may edit it. */
    @MockitoBean CourseAccessClient courseAccess;
    /** The retries limit (PAR-13) is a platform parameter that lives in Courses. */
    @MockitoBean CourseParametersProvider parameters;

    private final UUID authorId = UUID.randomUUID();
    private final CurrentUser author = new CurrentUser(authorId, false, TestOrganizations.TEST_ORGANIZATION);

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE challenge_creation_idempotency, outbox_event, challenge_version, challenge CASCADE");
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(3));
    }

    private ChallengeCreateRequest request(String title) {
        return new ChallengeCreateRequest(title, "description", "THEORETICAL", "BASIC", 0, 60, null, null, null, null);
    }

    private long versionRows() {
        return versions.count();
    }

    @Test
    void firstCreationWithKeyPersistsChallengeVersionAndKeyRow() {
        ChallengeResponse response = lifecycle.create(request("one"), author, "key-for-one");

        assertThat(response.id()).isNotNull();
        assertThat(challenges.count()).isEqualTo(1);
        assertThat(versionRows()).isEqualTo(1);
        assertThat(keys.findAll()).singleElement().satisfies(row -> {
            assertThat(row.getChallengeId()).isEqualTo(response.id());
            assertThat(row.getResponseBody()).isNotBlank();
        });
    }

    @Test
    void sameKeyAndSameBodyReplaysTheOriginalResponse() {
        ChallengeResponse first = lifecycle.create(request("one"), author, "key-for-one");
        long eventsAfterFirst = outbox.count();

        ChallengeResponse second = lifecycle.create(request("one"), author, "key-for-one");

        assertThat(second).isEqualTo(first);
        assertThat(challenges.count()).isEqualTo(1);
        assertThat(versionRows()).isEqualTo(1);
        assertThat(outbox.count()).isEqualTo(eventsAfterFirst);
        assertThat(keys.count()).isEqualTo(1);
    }

    @Test
    void sameKeyWithDifferentBodyIsRejectedAndCreatesNothing() {
        lifecycle.create(request("one"), author, "key-for-one");

        assertThatThrownBy(() -> lifecycle.create(request("two"), author, "key-for-one"))
                .isInstanceOf(IdempotencyKeyConflictException.class);

        assertThat(challenges.count()).isEqualTo(1);
        assertThat(keys.count()).isEqualTo(1);
    }

    @Test
    void identicalTitlesWithDifferentKeysCreateTwoChallenges() {
        ChallengeResponse first = lifecycle.create(request("same title"), author, "key-number-a");
        ChallengeResponse second = lifecycle.create(request("same title"), author, "key-number-b");

        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(challenges.count()).isEqualTo(2);
    }

    @Test
    void identicalTitlesWithoutKeyCreateTwoChallenges() {
        lifecycle.create(request("same title"), author, null);
        lifecycle.create(request("same title"), author, null);

        assertThat(challenges.count()).isEqualTo(2);
        assertThat(keys.count()).isZero();
    }

    @Test
    void legacyCreationWithoutKeyLeavesNoIdempotencyRow() {
        ChallengeResponse response = lifecycle.create(request("legacy"), author, null);

        assertThat(response.id()).isNotNull();
        assertThat(challenges.count()).isEqualTo(1);
        assertThat(keys.count()).isZero();
    }

    @Test
    void sameKeyFromAnotherAuthorOrOrganizationIsIndependent() {
        CurrentUser colleague = new CurrentUser(UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION);
        CurrentUser otherOrganization = new CurrentUser(UUID.randomUUID(), false, TestOrganizations.OTHER);

        ChallengeResponse mine = lifecycle.create(request("same title"), author, "shared-key-1");
        ChallengeResponse theirs = lifecycle.create(request("same title"), colleague, "shared-key-1");
        ChallengeResponse foreign = lifecycle.create(request("same title"), otherOrganization, "shared-key-1");

        assertThat(List.of(mine.id(), theirs.id(), foreign.id())).doesNotHaveDuplicates();
        assertThat(challenges.count()).isEqualTo(3);
        assertThat(keys.count()).isEqualTo(3);
    }

    @Test
    void failureAfterTheKeyIsClaimedRollsEverythingBack() {
        doThrow(new IllegalStateException("version write failed")).when(versions)
                .save(any(ChallengeVersionEntity.class));

        assertThatThrownBy(() -> lifecycle.create(request("one"), author, "key-for-one"))
                .isInstanceOf(RuntimeException.class).hasMessageContaining("version write failed");

        assertThat(challenges.count()).as("no orphan challenge").isZero();
        assertThat(versionRows()).isZero();
        assertThat(keys.count()).as("the key is released with the rollback").isZero();

        reset(versions);
        ChallengeResponse retried = lifecycle.create(request("one"), author, "key-for-one");

        assertThat(retried.id()).isNotNull();
        assertThat(challenges.count()).isEqualTo(1);
        assertThat(keys.findAll()).extracting(ChallengeCreationIdempotencyEntity::getChallengeId)
                .containsExactly(retried.id());
    }

    @Test
    void invalidKeyIsRejectedBeforeAnyWrite() {
        assertThatThrownBy(() -> lifecycle.create(request("bad"), author, "short"))
                .isInstanceOf(ValidationException.class);

        assertThat(challenges.count()).isZero();
        assertThat(keys.count()).isZero();
    }

    @Test
    void replayStillRunsTheAuthorizationPreflight() {
        String cohort = UUID.randomUUID().toString();
        ChallengeCreateRequest inCourse = new ChallengeCreateRequest("in a course", "description",
                "THEORETICAL", "BASIC", 0, 60, null, cohort, null, null);
        when(courseAccess.isEditorOf(any(), any(), any())).thenReturn(true);
        ChallengeResponse created = lifecycle.create(inCourse, author, "course-key-1");
        assertThat(created.id()).isNotNull();

        when(courseAccess.isEditorOf(any(), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> lifecycle.create(inCourse, author, "course-key-1"))
                .isInstanceOf(CourseAccessDeniedException.class);
        assertThat(challenges.count()).isEqualTo(1);
    }

    @Test
    void replayOrUpdateDoesNotChangeCreatedAtTimestamp() {
        ChallengeResponse first = lifecycle.create(request("one"), author, "key-for-created-at");
        assertThat(first.id()).isNotNull();

        ChallengeCreationIdempotencyEntity stored = keys.findAll().stream()
                .filter(row -> "key-for-created-at".equals(row.getIdempotencyKey()))
                .findFirst().orElseThrow();
        LocalDateTime originalCreatedAt = stored.getCreatedAt();
        assertThat(originalCreatedAt).isNotNull();

        // 1. Replay with the same key and same body
        ChallengeResponse replay = lifecycle.create(request("one"), author, "key-for-created-at");
        assertThat(replay.id()).isEqualTo(first.id());

        ChallengeCreationIdempotencyEntity afterReplay = keys.findAll().stream()
                .filter(row -> "key-for-created-at".equals(row.getIdempotencyKey()))
                .findFirst().orElseThrow();
        assertThat(afterReplay.getCreatedAt()).isEqualTo(originalCreatedAt);

        // 2. Direct entity save (Hibernate update) must not alter created_at
        afterReplay.setResponseBody("{\"updated\":true}");
        keys.saveAndFlush(afterReplay);

        LocalDateTime reloadedCreatedAt = jdbc.queryForObject(
                "SELECT created_at FROM challenge_creation_idempotency WHERE idempotency_key = ?",
                LocalDateTime.class, "key-for-created-at");
        assertThat(reloadedCreatedAt).isEqualTo(originalCreatedAt);
    }
}
