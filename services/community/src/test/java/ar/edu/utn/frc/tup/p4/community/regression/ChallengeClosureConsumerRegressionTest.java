package ar.edu.utn.frc.tup.p4.community.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.challenges.repositories.ChallengeClosureJpaRepository;
import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeClosureService;
import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeClientPort;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeSummary;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer.ChallengeEventsConsumer;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.services.ChallengeResolutionValidator;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

/**
 * Regression tests confirming interaction between {@link ChallengeEventsConsumer} closures,
 * {@link ChallengeResolutionValidator} publication rules, and {@link PostVisibilityService}
 * visibility rules under D9 and D18 (HU-C7.2-T4).
 */
@SuppressWarnings("PMD.CommentSize")
class ChallengeClosureConsumerRegressionTest {

    private static final String TOPIC = "challenges.events";
    private static final String PRODUCER = "tema-03-challenges-service";
    private static final UUID USER_ID = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID OTHER_AUTHOR_ID = UUID.fromString("b7d9e2f1-4c6a-4e8b-9d3f-1a2b3c4d5e6f");
    private static final UUID CHALLENGE_ID = UUID.fromString("e5f6a7b8-8888-4c9d-8e0f-000000000070");
    private static final UUID COHORT_ID = UUID.fromString("7d2c5e1a-9b3f-4c8d-a1e2-3f4b5c6d7e8f");
    private static final UUID ORGANIZATION_ID = TestOrganizations.ORGANIZATION_ID;
    private static final Instant NOW = Instant.parse("2026-10-21T18:00:00Z");

    private ObjectMapper objectMapper;
    private ChallengeClosureJpaRepository closureJpaRepository;
    private ProcessedEventRepository dedupRepository;
    private CohortCommunityService cohortCommunityService;
    private ChallengeClientPort challengeClientPort;
    private ChallengeReleaseService releaseService;
    private CohortCommunityJpaRepository cohortRepository;
    private ChallengeClosureService closureService;
    private ChallengeEventsConsumer consumer;
    private ChallengeResolutionValidator validator;
    private PostVisibilityService visibilityService;
    private Acknowledgment acknowledgment;

    private Set<String> insertedClosures;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        closureJpaRepository = mock(ChallengeClosureJpaRepository.class);
        dedupRepository = mock(ProcessedEventRepository.class);
        cohortCommunityService = mock(CohortCommunityService.class);
        challengeClientPort = mock(ChallengeClientPort.class);
        releaseService = mock(ChallengeReleaseService.class);
        cohortRepository = mock(CohortCommunityJpaRepository.class);
        acknowledgment = mock(Acknowledgment.class);
        insertedClosures = new HashSet<>();

        when(dedupRepository.markProcessed(any(), any(), any())).thenReturn(true);
        when(closureJpaRepository.insertIfAbsent(any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    final UUID u = invocation.getArgument(0);
                    final UUID ch = invocation.getArgument(1);
                    final UUID co = invocation.getArgument(2);
                    final String type = invocation.getArgument(5);
                    insertedClosures.add(u + ":" + ch + ":" + co + ":" + type);
                    return 1;
                });

        when(closureJpaRepository.existsByUserIdAndChallengeIdAndCohortIdAndOrganizationIdAndSourceEventTypeIn(
                any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    final UUID u = invocation.getArgument(0);
                    final UUID ch = invocation.getArgument(1);
                    final UUID co = invocation.getArgument(2);
                    final Collection<String> types = invocation.getArgument(4);
                    return types != null && types.stream()
                            .anyMatch(t -> insertedClosures.contains(u + ":" + ch + ":" + co + ":" + t));
                });

        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "ACTIVE")));
        when(releaseService.isReleased(COHORT_ID, CHALLENGE_ID)).thenReturn(false);

        closureService = new ChallengeClosureService(closureJpaRepository, dedupRepository, releaseService);
        consumer = new ChallengeEventsConsumer(
                objectMapper, dedupRepository, closureService, cohortCommunityService, PRODUCER);

        validator = new ChallengeResolutionValidator(challengeClientPort, closureJpaRepository);
        visibilityService = new PostVisibilityService(releaseService, cohortRepository);

        final ChallengeSummary summary = new ChallengeSummary(
                CHALLENGE_ID, ChallengeStatus.PUBLISHED, 1, "CODE");
        when(challengeClientPort.findChallengeById(CHALLENGE_ID)).thenReturn(Optional.of(summary));
    }

    @Test
    @DisplayName("CHALLENGE_COMPLETED habilita al alumno a publicar su resolucion pero NO a ver las de otros (D18)")
    void publicationAllowedOnlyAfterCompletedEventAndNeverUnlocksOtherAuthorsResolutions() throws Exception {
        final PostEntity otherResolution = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, OTHER_AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);
        final PostEntity ownResolution = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, USER_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);
        final UserIdentity studentIdentity = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> validator.validateResolutionPublication(
                CHALLENGE_ID, COHORT_ID, USER_ID, ORGANIZATION_ID, CommunityRole.STUDENT))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("El alumno no ha cerrado su intento");

        final Envelope envelope = new Envelope(
                UUID.randomUUID().toString(),
                "CHALLENGE_COMPLETED",
                1,
                NOW.toString(),
                PRODUCER,
                objectMapper.valueToTree(Map.of(
                        "id_user", USER_ID.toString(),
                        "challenge_id", CHALLENGE_ID.toString(),
                        "id_course", COHORT_ID.toString())), TestOrganizations.ORGANIZATION_ID);
        consumer.handle(objectMapper.writeValueAsString(envelope), TOPIC, acknowledgment);

        // Student can now publish and view their own resolution
        assertThatCode(() -> validator.validateResolutionPublication(
                CHALLENGE_ID, COHORT_ID, USER_ID, ORGANIZATION_ID, CommunityRole.STUDENT))
                .doesNotThrowAnyException();
        assertThat(visibilityService.canViewPost(ownResolution, studentIdentity)).isTrue();
        assertThat(visibilityService.canViewPostThread(ownResolution, studentIdentity)).isTrue();

        // Student still cannot view another author's resolution and another student cannot publish
        assertThat(visibilityService.canViewPost(otherResolution, studentIdentity)).isFalse();
        assertThat(visibilityService.canViewPostThread(otherResolution, studentIdentity)).isFalse();
        assertThatThrownBy(() -> validator.validateResolutionPublication(
                CHALLENGE_ID, COHORT_ID, OTHER_AUTHOR_ID, ORGANIZATION_ID, CommunityRole.STUDENT))
                .isInstanceOf(CommunityException.class);
        assertThatThrownBy(() -> validator.validateResolutionPublication(
                CHALLENGE_ID, UUID.randomUUID(), USER_ID, ORGANIZATION_ID, CommunityRole.STUDENT))
                .isInstanceOf(CommunityException.class);
    }

    @Test
    @DisplayName("CHALLENGE_ABORTED procesado no habilita ni la publicacion ni la lectura de resoluciones (D9/D18)")
    void challengeAbortedEnablesNeitherPublicationNorVisibility() throws Exception {
        final PostEntity otherResolution = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, OTHER_AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);
        final UserIdentity studentIdentity = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));

        final Envelope envelope = new Envelope(
                UUID.randomUUID().toString(),
                "CHALLENGE_ABORTED",
                1,
                NOW.toString(),
                PRODUCER,
                objectMapper.valueToTree(Map.of(
                        "id_user", USER_ID.toString(),
                        "challenge_id", CHALLENGE_ID.toString(),
                        "id_course", COHORT_ID.toString())), TestOrganizations.ORGANIZATION_ID);
        consumer.handle(objectMapper.writeValueAsString(envelope), TOPIC, acknowledgment);

        verify(closureJpaRepository, never()).insertIfAbsent(any(), any(), any(), any(), any(), any());

        assertThatThrownBy(() -> validator.validateResolutionPublication(
                CHALLENGE_ID, COHORT_ID, USER_ID, ORGANIZATION_ID, CommunityRole.STUDENT))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("El alumno no ha cerrado su intento");
        assertThat(visibilityService.canViewPost(otherResolution, studentIdentity)).isFalse();
        assertThat(visibilityService.canViewPostThread(otherResolution, studentIdentity)).isFalse();
    }

    @Test
    @DisplayName("ATTEMPT_EXPIRED procesado no habilita ni la publicacion ni la lectura de resoluciones (D18)")
    void attemptExpiredEnablesNeitherPublicationNorVisibility() throws Exception {
        final PostEntity otherResolution = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, OTHER_AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);
        final UserIdentity studentIdentity = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));

        final Envelope envelope = new Envelope(
                UUID.randomUUID().toString(),
                "ATTEMPT_EXPIRED",
                1,
                NOW.toString(),
                PRODUCER,
                objectMapper.valueToTree(Map.of(
                        "id_user", USER_ID.toString(),
                        "challenge_id", CHALLENGE_ID.toString(),
                        "id_course", COHORT_ID.toString())), TestOrganizations.ORGANIZATION_ID);
        consumer.handle(objectMapper.writeValueAsString(envelope), TOPIC, acknowledgment);

        verify(closureJpaRepository, never()).insertIfAbsent(any(), any(), any(), any(), any(), any());

        assertThatThrownBy(() -> validator.validateResolutionPublication(
                CHALLENGE_ID, COHORT_ID, USER_ID, ORGANIZATION_ID, CommunityRole.STUDENT))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("El alumno no ha cerrado su intento");
        assertThat(visibilityService.canViewPost(otherResolution, studentIdentity)).isFalse();
        assertThat(visibilityService.canViewPostThread(otherResolution, studentIdentity)).isFalse();
    }
}
