package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.domain.PostViewer;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostVisibilitySql;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * Unit tests for {@link PostVisibilityService} and {@link PostVisibilitySql} covering
 * average, boundary/edge, and null/error cases for post and resolution visibility (D8, D9, D18).
 */
class PostVisibilityServiceTest {

    private ChallengeReleaseService releaseService;
    private CohortCommunityJpaRepository cohortRepository;
    private PostVisibilityService visibilityService;

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        releaseService = mock(ChallengeReleaseService.class);
        cohortRepository = mock(CohortCommunityJpaRepository.class);
        visibilityService = new PostVisibilityService(releaseService, cohortRepository);
    }

    @Test
    @DisplayName("Un post eliminado nunca es visible en listados ni adjuntos")
    void deletedPostIsNotVisible() {
        final PostEntity post = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "QUESTION", null, true);
        final UserIdentity user = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));

        assertThat(visibilityService.canViewPost(post, user)).isFalse();
    }

    @Test
    @DisplayName("Una pregunta estandar no eliminada es visible")
    void regularQuestionIsVisible() {
        final PostEntity post = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "QUESTION", null, false);
        final UserIdentity user = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));

        assertThat(visibilityService.canViewPost(post, user)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR", "PROFESSOR", "PROFESSOR_READ_ONLY"})
    @DisplayName("Un administrador, gestor o docente siempre puede ver cualquier resolucion (D8/D18)")
    void adminAndStaffCanViewResolution(final String role) {
        final PostEntity post = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);
        final UserIdentity staff = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of(role));
        givenActiveCommunity();

        assertThat(visibilityService.canViewPost(post, staff)).isTrue();
        assertThat(visibilityService.canViewPostThread(post, staff)).isTrue();
        verifyNoInteractions(releaseService);
    }

    @Test
    @DisplayName("El autor de una resolucion siempre puede verla")
    void authorCanViewOwnResolution() {
        final PostEntity post = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);
        final UserIdentity author = new UserIdentity(AUTHOR_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        givenActiveCommunity();

        assertThat(visibilityService.canViewPost(post, author)).isTrue();
        assertThat(visibilityService.canViewPostThread(post, author)).isTrue();
        verifyNoInteractions(releaseService);
    }

    @Test
    @DisplayName("Alumno ve la resolucion cuando su desafio esta liberado en la cohorte (D18)")
    void studentCanViewResolutionOnceTheChallengeIsReleased() {
        final PostEntity post = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);
        final UserIdentity student = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));

        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID,
                        TestOrganizations.ORGANIZATION_ID, "Cohort", "ACTIVE")));
        when(releaseService.isReleased(COHORT_ID, CHALLENGE_ID)).thenReturn(true);

        assertThat(visibilityService.canViewPost(post, student)).isTrue();
        assertThat(visibilityService.canViewPostThread(post, student)).isTrue();
    }

    @Test
    @DisplayName("Alumno y alumno moderador no ven una resolucion sin liberar (D18)")
    void studentAndModeratorCannotViewUnreleasedResolution() {
        final PostEntity post = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);
        final UserIdentity student = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final UserIdentity moderator = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT", "STUDENT_MODERATOR"));

        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID,
                        TestOrganizations.ORGANIZATION_ID, "Cohort", "ACTIVE")));
        when(releaseService.isReleased(COHORT_ID, CHALLENGE_ID)).thenReturn(false);

        assertThat(visibilityService.canViewPost(post, student)).isFalse();
        assertThat(visibilityService.canViewPostThread(post, student)).isFalse();
        assertThat(visibilityService.canViewPost(post, moderator)).isFalse();
        assertThat(visibilityService.canViewPostThread(post, moderator)).isFalse();
    }

    @Test
    @DisplayName("Una resolucion de otra organizacion no es visible")
    void resolutionFromAnotherOrganizationIsNotVisible() {
        final UUID communityOrganizationId = UUID.randomUUID();
        final UUID callerOrganizationId = UUID.randomUUID();
        final PostEntity post = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);
        final UserIdentity student = new UserIdentity(USER_ID, callerOrganizationId, Set.of("STUDENT"));
        final PostVisibilityService scopedService = new PostVisibilityService(
                releaseService, cohortRepository, new OrganizationPolicy());
        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID,
                        communityOrganizationId, "Cohort", "ACTIVE")));

        assertThatThrownBy(() -> scopedService.canViewPost(post, student))
                .isInstanceOf(CommunityException.class)
                .hasMessage("Resource not found");
    }

    @Test
    @DisplayName("En comunidad READ_ONLY todos los miembros ven todas las resoluciones sin consultar challenge_releases (D18)")
    void allMembersCanViewResolutionsInReadOnlyCommunity() {
        final PostEntity post = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);
        final UserIdentity student = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final UserIdentity moderator = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT", "STUDENT_MODERATOR"));

        givenCommunity("READ_ONLY");

        assertThat(visibilityService.canViewPost(post, student)).isTrue();
        assertThat(visibilityService.canViewPostThread(post, student)).isTrue();
        assertThat(visibilityService.canViewPost(post, moderator)).isTrue();
        assertThat(visibilityService.canViewPostThread(post, moderator)).isTrue();
        verifyNoInteractions(releaseService);
    }

    private void givenActiveCommunity() {
        givenCommunity("ACTIVE");
    }

    private void givenCommunity(final String status) {
        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID,
                        TestOrganizations.ORGANIZATION_ID, "Cohort", status)));
    }

    @Test
    @DisplayName("Un post HIDDEN no es visible para un alumno regular ajeno a la publicacion")
    void hiddenPostIsNotVisibleToRegularStudent() {
        final PostEntity post = PostTestFactory.createWithStatus(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "QUESTION", null, "HIDDEN", false);
        final UserIdentity otherStudent = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));

        assertThat(visibilityService.canViewPost(post, otherStudent)).isFalse();
        assertThat(visibilityService.canViewPostThread(post, otherStudent)).isFalse();
    }

    @Test
    @DisplayName("Un post HIDDEN es visible para el alumno moderador pero no para su autor (HU-C6.2-T15)")
    void hiddenPostIsVisibleToStudentModeratorButNotToItsAuthor() {
        final PostEntity post = PostTestFactory.createWithStatus(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "QUESTION", null, "HIDDEN", false);
        final UserIdentity author = new UserIdentity(AUTHOR_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final UserIdentity moderator = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT", "STUDENT_MODERATOR"));

        assertThat(visibilityService.canViewPost(post, author)).isFalse();
        assertThat(visibilityService.canViewPostThread(post, author)).isFalse();
        assertThat(visibilityService.hidesFrom(post, author)).isTrue();
        assertThat(visibilityService.canViewPost(post, moderator)).isTrue();
        assertThat(visibilityService.canViewPostThread(post, moderator)).isTrue();
    }

    @Test
    @DisplayName("Una resolucion HIDDEN sin liberar NO es visible para alumno moderador pero SI tras liberarse (D18 + HU-C6.2)")
    void hiddenResolutionRequiresReleaseForStudentModeratorAndAlwaysBlocksRegularStudent() {
        final PostEntity hiddenResolution = PostTestFactory.createWithStatus(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, "HIDDEN", false);
        final UserIdentity student = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final UserIdentity moderator = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT", "STUDENT_MODERATOR"));

        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "ACTIVE")));
        when(releaseService.isReleased(COHORT_ID, CHALLENGE_ID)).thenReturn(false);

        assertThat(visibilityService.canViewPost(hiddenResolution, moderator)).isFalse();
        assertThat(visibilityService.canViewPostThread(hiddenResolution, moderator)).isFalse();

        when(releaseService.isReleased(COHORT_ID, CHALLENGE_ID)).thenReturn(true);
        assertThat(visibilityService.canViewPost(hiddenResolution, moderator)).isTrue();
        assertThat(visibilityService.canViewPostThread(hiddenResolution, moderator)).isTrue();
        assertThat(visibilityService.canViewPost(hiddenResolution, student)).isFalse();
        assertThat(visibilityService.canViewPostThread(hiddenResolution, student)).isFalse();
    }

    @Test
    @DisplayName("hidesFrom oculta un post HIDDEN a quien no ve contenido oculto, su autor incluido, sin consultar release")
    void hidesFromReadsOnlyTheHiddenState() {
        final PostEntity hidden = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);
        hidden.setStatus("HIDDEN");
        final PostEntity open = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);
        final UserIdentity student = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final UserIdentity author = new UserIdentity(AUTHOR_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final UserIdentity professor = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("PROFESSOR"));

        assertThat(visibilityService.hidesFrom(hidden, student)).isTrue();
        assertThat(visibilityService.hidesFrom(hidden, null)).isTrue();
        assertThat(visibilityService.hidesFrom(hidden, author)).isTrue();
        assertThat(visibilityService.hidesFrom(hidden, professor)).isFalse();
        assertThat(visibilityService.hidesFrom(open, student)).isFalse();
        verifyNoInteractions(releaseService);
    }

    @Test
    @DisplayName("seesHiddenContent solo habilita a docentes, administracion y moderadores")
    void seesHiddenContentOnlyForPrivilegedViewers() {
        final UserIdentity student = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final UserIdentity moderator = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT", "STUDENT_MODERATOR"));
        final UserIdentity professor = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("PROFESSOR"));

        assertThat(visibilityService.seesHiddenContent(student)).isFalse();
        assertThat(visibilityService.seesHiddenContent(moderator)).isTrue();
        assertThat(visibilityService.seesHiddenContent(professor)).isTrue();
        assertThat(visibilityService.seesHiddenContent(null)).isFalse();
    }

    @Test
    @DisplayName("Un post HIDDEN es visible para roles de staff y administracion")
    void hiddenPostIsVisibleToStaffOrAdmin() {
        final PostEntity post = PostTestFactory.createWithStatus(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "QUESTION", null, "HIDDEN", false);
        final UserIdentity admin = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN"));
        final UserIdentity professor = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("PROFESSOR"));
        final UserIdentity gestor = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("GESTOR"));
        final UserIdentity profReadOnly = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("PROFESSOR_READ_ONLY"));

        assertThat(visibilityService.canViewPost(post, admin)).isTrue();
        assertThat(visibilityService.canViewPost(post, professor)).isTrue();
        assertThat(visibilityService.canViewPost(post, gestor)).isTrue();
        assertThat(visibilityService.canViewPost(post, profReadOnly)).isTrue();
    }

    @Test
    @DisplayName("El hilo de un post borrado solo se abre para quien modera, y sigue sujeto a D18")
    void deletedPostThreadOpensOnlyForModeration() {
        final PostEntity deletedQuestion = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "QUESTION", null, true);
        final PostEntity deletedResolution = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, true);
        final UserIdentity student = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final UserIdentity author = new UserIdentity(AUTHOR_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final UserIdentity moderator = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID,
                Set.of("STUDENT_MODERATOR"));
        final UserIdentity professor = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("PROFESSOR"));

        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "ACTIVE")));
        when(releaseService.isReleased(COHORT_ID, CHALLENGE_ID)).thenReturn(false);

        assertThat(visibilityService.canViewPostThread(deletedQuestion, student)).isFalse();
        assertThat(visibilityService.canViewPostThread(deletedQuestion, author)).isFalse();
        assertThat(visibilityService.canViewPostThread(deletedQuestion, moderator)).isTrue();
        assertThat(visibilityService.canViewPostThread(deletedQuestion, professor)).isTrue();
        assertThat(visibilityService.canViewPostThread(deletedResolution, moderator)).isFalse();
        assertThat(visibilityService.canViewPostThread(deletedResolution, professor)).isTrue();
    }

    @Test
    @DisplayName("Casos borde de nulidad: post nulo, usuario nulo, userId nulo, cohorte inexistente o challengeId nulo")
    void nullAndBoundaryEdgeCases() {
        final UserIdentity student = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final UserIdentity nullUserIdIdentity = new UserIdentity(null, Set.of("STUDENT"));
        final PostEntity resolutionWithoutChallenge = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "CHALLENGE_RESOLUTION", null, false);
        final PostEntity resolutionWithChallenge = PostTestFactory.create(
                UUID.randomUUID(), COHORT_ID, AUTHOR_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, false);

        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.empty());
        when(releaseService.isReleased(COHORT_ID, CHALLENGE_ID)).thenReturn(false);

        assertThat(visibilityService.canViewPost(null, student)).isFalse();
        assertThat(visibilityService.canViewPostThread(null, student)).isFalse();
        assertThat(visibilityService.canViewPost(resolutionWithChallenge, null)).isFalse();
        assertThat(visibilityService.canViewPostThread(resolutionWithChallenge, null)).isFalse();
        assertThat(visibilityService.canViewPost(resolutionWithoutChallenge, nullUserIdIdentity)).isFalse();
        verifyNoInteractions(releaseService);
        assertThat(visibilityService.canViewPost(resolutionWithChallenge, student)).isFalse();
    }

    @Test
    @DisplayName("PostVisibilitySql.bind enlaza viewer_id y viewer_is_teacher; lo oculto no depende del viewer")
    void postVisibilitySqlBindsViewerParametersCorrectly() {
        final PostViewer studentViewer = new PostViewer(USER_ID, false);
        final MapSqlParameterSource params = PostVisibilitySql.bind(new MapSqlParameterSource(), studentViewer);

        assertThat(params.getValue("viewer_id")).isEqualTo(USER_ID);
        assertThat(params.hasValue("viewer_sees_hidden")).isFalse();
        assertThat(params.getValue("viewer_is_teacher")).isEqualTo(false);
        assertThat(PostVisibilitySql.PREDICATE).startsWith("p.status <> 'HIDDEN' AND ");
        assertThat(PostVisibilitySql.PREDICATE).contains("challenge_releases").contains("READ_ONLY");
        assertThat(PostVisibilitySql.LOCKED_RESOLUTION).contains("NOT ");
    }

    @Test
    @DisplayName("canViewHiddenContent habilita a quien ve contenido oculto y al autor")
    void canViewHiddenContentForPrivilegedViewersAndTheAuthor() {
        final UserIdentity student = new UserIdentity(USER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final UserIdentity moderator = new UserIdentity(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT_MODERATOR"));

        assertThat(visibilityService.canViewHiddenContent(student, AUTHOR_ID)).isFalse();
        assertThat(visibilityService.canViewHiddenContent(student, USER_ID)).isTrue();
        assertThat(visibilityService.canViewHiddenContent(moderator, AUTHOR_ID)).isTrue();
        assertThat(visibilityService.canViewHiddenContent(null, AUTHOR_ID)).isFalse();
    }
}
