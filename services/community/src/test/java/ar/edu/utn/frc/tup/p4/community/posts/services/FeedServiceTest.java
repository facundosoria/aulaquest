package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedAuthorScope;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedFilter;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedRequest;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.FeedRepository;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

class FeedServiceTest {

    private static final UUID COHORT = UUID.fromString("0a1b2c3d-0000-4000-8000-000000000001");
    private static final UUID CHALLENGE = UUID.fromString("b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2");
    private static final GatewayPrincipal CALLER = GatewayPrincipal.person(UUID.randomUUID(), Set.of());

    private FeedRepository repository;
    private CohortPermissionService permissions;
    private FeedReleaseSweep sweep;
    private FeedService service;

    @BeforeEach
    void setUp() {
        repository = mock(FeedRepository.class);
        permissions = mock(CohortPermissionService.class);
        sweep = mock(FeedReleaseSweep.class);
        final UserDisplayNames names = mock(UserDisplayNames.class);
        when(names.resolve(any())).thenReturn(Map.of());
        when(repository.page(any(), any())).thenReturn(List.of());
        when(repository.communityExists(COHORT)).thenReturn(true);
        service = new FeedService(repository, permissions, mock(CohortCommunityService.class),
                mock(PlatformTransactionManager.class), names, mock(ChallengeReleaseService.class), sweep);
    }

    private void list() {
        service.list(COHORT, new FeedRequest(null, null, null, null, null, null, null), CALLER);
    }

    @Test
    @DisplayName("A student sweeps the pending releases of the cohort, reading them lazily")
    void list_asStudent_sweepsThePendingReleases() {
        when(permissions.resolveRole(eq(COHORT), any())).thenReturn(CommunityRole.STUDENT);
        when(repository.unreleasedResolutionChallenges(COHORT)).thenReturn(List.of(CHALLENGE));

        list();

        @SuppressWarnings("unchecked")
        final ArgumentCaptor<Supplier<List<UUID>>> pending = ArgumentCaptor.forClass(Supplier.class);
        verify(sweep).sweep(eq(COHORT), pending.capture());
        verify(repository, never()).unreleasedResolutionChallenges(COHORT);
        assertThat(pending.getValue().get()).containsExactly(CHALLENGE);
    }

    @Test
    @DisplayName("Without author_scope the feed lists every author")
    void list_withoutAuthorScope_listsEveryAuthor() {
        when(permissions.resolveRole(eq(COHORT), any())).thenReturn(CommunityRole.STUDENT);

        list();

        assertThat(listedFilter().authorScope()).isEqualTo(FeedAuthorScope.ALL);
    }

    @Test
    @DisplayName("author_scope=students narrows the feed to students")
    void list_withStudentsScope_narrowsTheFilter() {
        when(permissions.resolveRole(eq(COHORT), any())).thenReturn(CommunityRole.STUDENT);

        service.list(COHORT, new FeedRequest(null, "unanswered", null, null, null, null, "students"), CALLER);

        assertThat(listedFilter().authorScope()).isEqualTo(FeedAuthorScope.STUDENTS);
    }

    private FeedFilter listedFilter() {
        final ArgumentCaptor<FeedFilter> filter = ArgumentCaptor.forClass(FeedFilter.class);
        verify(repository).page(filter.capture(), any());
        return filter.getValue();
    }

    @Test
    @DisplayName("A teacher skips the sweep entirely")
    void list_asTeacher_neverSweeps() {
        when(permissions.resolveRole(eq(COHORT), any())).thenReturn(CommunityRole.PROFESSOR);

        list();

        verifyNoInteractions(sweep);
    }
}
