package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseRecorder;

/** Cohort ownership checks when Courses does or does not report the owner organization. */
class CohortCommunityOwnerTest {

    private static final UUID UBA = UUID.fromString("74835f35-da31-47a0-afff-607eea7e6ec1");
    private final UUID cohortId = UUID.randomUUID();
    private final UUID courseBaseId = UUID.randomUUID();
    private final CohortCommunityJpaRepository repository = mock(CohortCommunityJpaRepository.class);
    private final CourseClient courseClient = mock(CourseClient.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final CohortCommunityService service = new CohortCommunityService(
            repository, mock(CohortAccessGuard.class), courseClient, transactions, new OrganizationPolicy(), mock(ChallengeReleaseRecorder.class));

    @Test
    void whenCoursesDoesNotReportTheOwnerTheCohortIsProvisionedForTheRequestedOrganization() {
        when(repository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, UBA))
                .thenReturn(new CourseClient.CourseCohort(courseBaseId, "Curso", "ACTIVE"));
        when(repository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(transactions.execute(any())).thenAnswer(invocation -> {
            final TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(null);
        });

        final CohortCommunityEntity community = service.ensureProvisioned(cohortId, UBA);

        assertThat(community.getOrganizationId()).isEqualTo(UBA);
        assertThat(community.getCohortId()).isEqualTo(cohortId);
        verify(repository).saveAndFlush(any());
    }

    @Test
    void whenCoursesReportsTheSameOwnerTheCohortIsProvisioned() {
        when(repository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, UBA))
                .thenReturn(new CourseClient.CourseCohort(courseBaseId, "Curso", "ACTIVE", UBA));
        when(repository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(transactions.execute(any())).thenAnswer(invocation -> {
            final TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(null);
        });

        assertThat(service.ensureProvisioned(cohortId, UBA).getOrganizationId()).isEqualTo(UBA);
    }

    @Test
    void whenCoursesAnswersNotFoundForTheOrganizationNothingIsPersisted() {
        when(repository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, UBA)).thenThrow(CommunityException.notFound("not found"));

        assertThatThrownBy(() -> service.ensureProvisioned(cohortId, UBA))
                .isInstanceOf(CommunityException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void whenCoursesDoesNotReportTheOwnerAnEventOrganizationIsAccepted() {
        when(repository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, UBA))
                .thenReturn(new CourseClient.CourseCohort(courseBaseId, "Curso", "ACTIVE"));

        assertThatCode(() -> service.validateEventOrganization(cohortId, UBA)).doesNotThrowAnyException();
    }

    @Test
    void whenCoursesReportsAnotherOwnerTheCohortLooksMissing() {
        when(repository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, UBA)).thenReturn(new CourseClient.CourseCohort(
                courseBaseId, "Curso", "ACTIVE", TestOrganizations.ORGANIZATION_ID));

        assertThatThrownBy(() -> service.ensureProvisioned(cohortId, UBA))
                .isInstanceOf(CommunityException.class);
    }
}
