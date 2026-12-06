package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.authz.ResourceOrgGuard;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.organization.RoadmapOrganizations;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapSummary;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.groups.RoadmapVisibilityService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit tests for organization resolution and roadmap visibility. */
class RoadmapResolverTest {

    private final UUID courseId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final RoadmapRepository roadmaps = mock(RoadmapRepository.class);
    private final RoadmapManagementService management = mock(RoadmapManagementService.class);
    private final RoadmapVisibilityService visibility = mock(RoadmapVisibilityService.class);
    private final RoadmapResolver resolver = new RoadmapResolver(roadmaps, new LegacyRolePlatformAccess(),
            management, visibility);

    @BeforeEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void clearContexts() {
        try {
            assertTrue(OrganizationContext.current().isEmpty());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void studentFallsBackToFirstVisibleRoadmapWhenPrimaryIsHidden() {
        UUID commissionRoadmapId = UUID.randomUUID();
        authenticate(Roles.STUDENT);
        when(roadmaps.findAllByCourseCohortId(courseId)).thenReturn(List.of(mock(RoadmapEntity.class)));
        when(management.visibleTo(courseId, studentId)).thenReturn(List.of(summary(commissionRoadmapId, false)));

        RoadmapRef resolved = resolver.ofCourse(courseId);

        assertThat(resolved).isEqualTo(RoadmapRef.primaryOf(courseId, commissionRoadmapId));
        verify(roadmaps, never()).findByCourseCohortIdAndPrimaryTrue(courseId);
    }

    @Test
    void studentPrefersVisiblePrimary() {
        UUID primaryId = UUID.randomUUID();
        authenticate(Roles.STUDENT);
        when(roadmaps.findAllByCourseCohortId(courseId)).thenReturn(List.of(mock(RoadmapEntity.class)));
        when(management.visibleTo(courseId, studentId)).thenReturn(List.of(
                summary(UUID.randomUUID(), false), summary(primaryId, true)));

        assertThat(resolver.ofCourse(courseId)).isEqualTo(RoadmapRef.primaryOf(courseId, primaryId));
    }

    @Test
    void studentWithoutVisibleRoadmapGetsForbidden() {
        authenticate(Roles.STUDENT);
        when(roadmaps.findAllByCourseCohortId(courseId)).thenReturn(List.of(mock(RoadmapEntity.class)));
        when(management.visibleTo(courseId, studentId)).thenReturn(List.of());

        assertThatThrownBy(() -> resolver.ofCourse(courseId))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> {
                    ApiException apiError = (ApiException) error;
                    assertThat(apiError.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(apiError.getMessageKey()).isEqualTo("roadmap.not-visible");
                });
    }

    @Test
    void studentWithNoRoadmapGetsAnEmptyReference() {
        authenticate(Roles.STUDENT);

        assertThat(resolver.ofCourse(courseId)).isEqualTo(RoadmapRef.primaryOf(courseId, null));
        verify(management, never()).visibleTo(courseId, studentId);
    }

    @Test
    void professorStillResolvesPrimary() {
        UUID primaryId = UUID.randomUUID();
        RoadmapEntity primary = mock(RoadmapEntity.class);
        authenticate(Roles.COURSE_PROFESSOR);
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId)).thenReturn(Optional.of(primary));
        when(primary.getId()).thenReturn(primaryId);

        assertThat(resolver.ofCourse(courseId)).isEqualTo(RoadmapRef.primaryOf(courseId, primaryId));
        verify(management, never()).visibleTo(courseId, studentId);
    }

    private RoadmapSummary summary(UUID roadmapId, boolean primary) {
        return new RoadmapSummary(roadmapId, courseId, "Roadmap", primary, ProgressScope.ROADMAP,
                SectionSource.OWN, RankingOrder.XP, false, Instant.EPOCH, false, List.of(), false);
    }

    private void authenticate(String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                studentId, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
