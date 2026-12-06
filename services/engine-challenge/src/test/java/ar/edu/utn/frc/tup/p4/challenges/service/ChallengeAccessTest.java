package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.persistence.ChallengeWriteLock;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.error.ArchivedChallengeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeWriteContentionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

/** Ownership and locking boundaries for challenge mutations. */
@ExtendWith(MockitoExtension.class)
class ChallengeAccessTest {
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();

    @Mock
    private ChallengeRepository challenges;
    @Mock
    private ChallengeWriteLock writes;
    @Mock
    private CourseAccessClient courses;
    @Mock
    private ObjectProvider<CohortRoleMemo> memo;
    private ChallengeAccess access;

    @BeforeEach
    void setUp() {
        access = new ChallengeAccess(challenges, writes, courses, memo);
    }

    @Test
    void findAndFindForUpdateUseTheirDistinctPersistenceBoundaries() {
        ChallengeEntity challenge = challenge(ChallengeStatus.DRAFT);
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(writes.acquire(CHALLENGE_ID)).thenReturn(Optional.of(challenge));

        assertThat(access.find(CHALLENGE_ID)).isSameAs(challenge);
        assertThat(access.findForUpdate(CHALLENGE_ID)).isSameAs(challenge);

        verify(challenges).findById(CHALLENGE_ID);
        verify(writes).acquire(CHALLENGE_ID);
    }

    @Test
    void missingReadsKeepRepositoryAndLockFailuresEquivalent() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.empty());
        when(writes.acquire(CHALLENGE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> access.find(CHALLENGE_ID)).isInstanceOf(ChallengeNotFoundException.class);
        assertThatThrownBy(() -> access.findForUpdate(CHALLENGE_ID)).isInstanceOf(ChallengeNotFoundException.class);
    }

    @Test
    void ownerAndAdminMayMutateButForeignAuthorMayNot() {
        ChallengeEntity challenge = challenge(ChallengeStatus.PUBLISHED);
        when(writes.acquire(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(challenge));
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));

        assertThat(access.writableForUpdate(CHALLENGE_ID, new CurrentUser(AUTHOR_ID, false, TestOrganizations.TEST_ORGANIZATION))).isSameAs(challenge);
        assertThat(access.writableForUpdate(CHALLENGE_ID, new CurrentUser(UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION))).isSameAs(challenge);
        assertThatThrownBy(() -> access.writableForUpdate(CHALLENGE_ID, new CurrentUser(UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION)))
                .isInstanceOf(ChallengeOwnershipException.class);

        verify(writes, times(2)).acquire(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    void editableRejectsArchivedChallengeOnlyAfterOwnershipAndLockResolution() {
        ChallengeEntity archived = challenge(ChallengeStatus.ARCHIVED);
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(archived));
        when(writes.acquire(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(archived));

        assertThatThrownBy(() -> access.editable(CHALLENGE_ID, new CurrentUser(AUTHOR_ID, false, TestOrganizations.TEST_ORGANIZATION)))
                .isInstanceOf(ArchivedChallengeConflictException.class);
        verify(writes).acquire(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    void slowCohortLookupCompletesBeforeAcquiringTheWriteLock() {
        UUID cohort = UUID.randomUUID();
        ChallengeEntity row = ChallengeEntity.builder().id(CHALLENGE_ID).authorId(AUTHOR_ID)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).courseCohortId(cohort.toString())
                .status(ChallengeStatus.DRAFT).build();
        CurrentUser user = new CurrentUser(AUTHOR_ID, false, TestOrganizations.TEST_ORGANIZATION);
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(row));
        AtomicBoolean locked = new AtomicBoolean();
        when(courses.activeTeachingRole(AUTHOR_ID, cohort, user.organizationId())).thenAnswer(call -> {
            assertThat(locked.get()).isFalse();
            return Optional.of("PROFESSOR");
        });
        when(writes.acquire(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION)).thenAnswer(call -> {
            locked.set(true);
            return Optional.of(row);
        });
        assertThat(access.writableForUpdate(CHALLENGE_ID, user)).isSameAs(row);
    }

    @Test
    void aCohortChangeDuringPreflightRequiresARetryWithoutRemoteLookupUnderLock() {
        ChallengeEntity observed = challenge(ChallengeStatus.DRAFT);
        ChallengeEntity changed = ChallengeEntity.builder().id(CHALLENGE_ID).authorId(AUTHOR_ID)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).courseCohortId(UUID.randomUUID().toString())
                .status(ChallengeStatus.DRAFT).build();
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(observed));
        when(writes.acquire(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(changed));
        assertThatThrownBy(() -> access.writableForUpdate(CHALLENGE_ID,
                new CurrentUser(AUTHOR_ID, false, TestOrganizations.TEST_ORGANIZATION)))
                .isInstanceOf(ChallengeWriteContentionException.class);
        verifyNoInteractions(courses);
    }

    private static ChallengeEntity challenge(ChallengeStatus status) {
        return ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(CHALLENGE_ID).authorId(AUTHOR_ID).status(status).build();
    }
}
