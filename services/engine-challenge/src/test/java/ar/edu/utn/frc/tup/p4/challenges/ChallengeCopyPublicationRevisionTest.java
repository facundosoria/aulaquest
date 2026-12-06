package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalProvisioningWorker;
import ar.edu.utn.frc.tup.p4.challenges.integration.PracticalFreezePort;
import ar.edu.utn.frc.tup.p4.challenges.model.FreezeAnswer;
import ar.edu.utn.frc.tup.p4.challenges.model.PracticalIdentity;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCopyService;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CopyOperationStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalChallengeCopyRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalChallengeCopyResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * A copied practical draft must be frozen with Tema 05 before it is published when the
 * publication revision gate is on; otherwise publication fails with PRACTICAL_PUBLICATION_NOT_FROZEN.
 */
@SpringBootTest(properties = {
    "spring.kafka.listener.auto-startup=false",
    "eureka.client.enabled=false",
    "app.outbox.publisher-enabled=false",
    "app.practical-challenge.reconciliation.enabled=false",
    "app.theoretical-challenge.reconciliation.enabled=false",
    "app.challenge.opening.enabled=false",
    "app.challenge-copy.enabled=false",
    "app.challenge-copy.batch-size=50",
    "app.challenge-copy.base-delay-ms=5000",
    "app.challenge-copy.max-delay-ms=300000",
    "app.challenge.publication-revision.enabled=true"
})
@MockitoBean(types = {JwksRefreshJob.class, PracticalProvisioningWorker.class})
class ChallengeCopyPublicationRevisionTest {

    static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(ChallengeCopyPublicationRevisionTest.class);
    static final UUID ORGANIZATION = TestOrganizations.TEST_ORGANIZATION;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @TestConfiguration
    static class Courses {
        @Bean
        @Primary
        ChallengeCopyPersistenceTest.FakeCourses fakeCourses() {
            return new ChallengeCopyPersistenceTest.FakeCourses();
        }
    }

    @Autowired private ChallengeCopyPersistenceTest.FakeCourses courses;
    @Autowired private ChallengeCopyService copies;
    @Autowired private ChallengeRepository challenges;
    @Autowired private ChallengeVersionRepository versions;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private PracticalFreezePort peer;
    @MockitoBean private GatewayTheoreticalChallengeClient theoretical;
    @MockitoBean private GatewayPracticalChallengeClient practical;
    @MockitoBean private CourseParametersProvider parameters;

    private final UUID author = UUID.randomUUID();
    private final UUID professor = UUID.randomUUID();
    private final UUID sourceCohort = UUID.randomUUID();
    private final UUID destinationCohort = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE challenge, attempt, outbox_event, practical_content_receipt CASCADE");
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(5));
        when(practical.contentExists(any(), any())).thenReturn(true);
        when(practical.hasActiveGradingPlan(any(), any())).thenReturn(false);
        when(practical.copyChallenge(any(), any())).thenAnswer(invocation -> {
            PracticalChallengeCopyRequest request = invocation.getArgument(0);
            return new PracticalChallengeCopyResponse(request.destinationChallengeId(),
                    "https://git.example/" + request.destinationChallengeId(), "source-repo", "abc123");
        });
        courses.assign(professor, sourceCohort, "PROFESSOR");
        courses.assign(professor, destinationCohort, "PROFESSOR");
    }

    @Test
    @DisplayName("With the revision gate on, the copy is frozen and then published")
    void copiedDraftIsFrozenBeforePublication() {
        when(peer.freeze(any())).thenReturn(frozen());
        UUID source = seedPractical();

        ChallengeCopyService.CopyRequestResult result = copies.requestCopy(
                new CurrentUser(professor, false, ORGANIZATION), source, destinationCohort, "copy-key-8000");

        assertThat(result.operation().status()).isEqualTo(CopyOperationStatus.COMPLETED);
        UUID copy = result.operation().destinationId();
        assertThat(challenges.findById(copy).orElseThrow().getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM challenge_publication_revision WHERE challenge_id = ? AND status = 'CONFIRMED'",
                Integer.class, copy)).isEqualTo(1);
    }

    @Test
    @DisplayName("With the revision gate on and Tema 05 not freezing, the copy waits as a draft, then recovers")
    void unfrozenCopyStaysPendingThenRecovers() {
        when(peer.freeze(any())).thenReturn(FreezeAnswer.unavailable("down"));
        UUID source = seedPractical();

        ChallengeCopyService.CopyRequestResult pending = copies.requestCopy(
                new CurrentUser(professor, false, ORGANIZATION), source, destinationCohort, "copy-key-8001");

        assertThat(pending.operation().status()).isEqualTo(CopyOperationStatus.PENDING);
        UUID copy = pending.operation().destinationId();
        assertThat(challenges.findById(copy).orElseThrow().getStatus()).isEqualTo(ChallengeStatus.DRAFT);

        when(peer.freeze(any())).thenReturn(frozen());
        jdbc.update("UPDATE challenge_copy_operation SET next_retry_at = now() - interval '1 minute'");
        assertThat(copies.recoverDue()).isEqualTo(1);
        assertThat(challenges.findById(copy).orElseThrow().getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
    }

    private static FreezeAnswer frozen() {
        return new FreezeAnswer(FreezeAnswer.Outcome.FROZEN, UUID.randomUUID().toString(), "rev-1",
                new PracticalIdentity("main", "tests", UUID.randomUUID(), "comp", "eval"), List.of());
    }

    private UUID seedPractical() {
        UUID id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challenges.saveAndFlush(ChallengeEntity.builder().id(id).organizationId(ORGANIZATION)
                .authorId(author).courseCohortId(sourceCohort.toString())
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(author).createdAt(now).autoPublish(true).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(id)
                .versionNumber(1).title("Frozen copy").description("Statement")
                .difficulty(ChallengeDifficulty.MEDIUM).contentReference("content-" + id)
                .retries(2).approvalThreshold(60).createdBy(author).createdAt(now).build());
        return id;
    }
}
