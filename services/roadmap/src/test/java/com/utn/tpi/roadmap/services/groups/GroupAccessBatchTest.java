package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsProperties;
import com.utn.tpi.roadmap.clients.courses.RestrictionsUnavailableException;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.DateWindow;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Batch access has the gate's semantics and a bounded remote-call budget. */
class GroupAccessBatchTest {
    private final CourseGroupsClient groups = mock(CourseGroupsClient.class);
    private final CourseRestrictionsClient restrictions = mock(CourseRestrictionsClient.class);
    private final UUID course = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final UUID group = UUID.randomUUID();
    private GroupAccessService service;

    @BeforeEach
    void setUp() {
        service = new GroupAccessService(groups, restrictions,
                new CourseRestrictionsProperties("http://gateway", "/sections/{courseSectionId}",
                        "/activities/{courseActivityId}", Duration.ofSeconds(2), null, null,
                        ClientMode.STUB, "America/Argentina/Buenos_Aires"));
    }

    @Test
    void emptyBatchDoesNotCallCourses() {
        assertThat(service.accessBySectionIncludingDates(course, student, List.of())).isEmpty();
        verifyNoInteractions(groups, restrictions);
    }

    @Test
    void duplicateSectionsAreReadOnceWithoutMembershipsForGeneralUnits() {
        when(restrictions.restrictionsOf(Set.of(first))).thenReturn(Map.of(first, SectionGroupRestriction.NONE));
        assertThat(service.accessBySectionIncludingDates(course, student, List.of(first, first)))
                .containsExactlyEntriesOf(Map.of(first, UnitAccess.ALLOWED));
        verify(restrictions, times(1)).restrictionsOf(Set.of(first));
        verifyNoInteractions(groups);
    }

    @Test
    void missingSectionIsUnresolvedRatherThanUnrestricted() {
        when(restrictions.restrictionsOf(Set.of(first, second)))
                .thenReturn(Map.of(first, SectionGroupRestriction.NONE));
        assertThat(service.accessBySectionIncludingDates(course, student, List.of(first, second)))
                .containsEntry(first, UnitAccess.ALLOWED).containsEntry(second, UnitAccess.UNRESOLVED);
        verifyNoInteractions(groups);
    }

    @ParameterizedTest
    @EnumSource(Operator.class)
    void dateOnlyBatchMatchesSingleGateDecisions(Operator operator) {
        SectionGroupRestriction future = new SectionGroupRestriction(operator, List.of(),
                List.of(new DateWindow(LocalDateTime.now().plusDays(5), null)));
        SectionGroupRestriction open = new SectionGroupRestriction(operator, List.of(),
                List.of(new DateWindow(null, LocalDateTime.now().plusDays(5))));
        when(restrictions.restrictionsOf(Set.of(first, second))).thenReturn(Map.of(first, future, second, open));
        when(restrictions.restrictionsOf(List.of(first))).thenReturn(Map.of(first, future));
        when(restrictions.restrictionsOf(List.of(second))).thenReturn(Map.of(second, open));
        Map<UUID, UnitAccess> batch = service.accessBySectionIncludingDates(course, student, List.of(first, second));
        assertThat(batch.get(first)).isEqualTo(UnitAccess.DATE_RESTRICTED)
                .isEqualTo(service.accessIncludingDates(course, student, first, null));
        assertThat(batch.get(second)).isEqualTo(UnitAccess.ALLOWED)
                .isEqualTo(service.accessIncludingDates(course, student, second, null));
        verifyNoInteractions(groups);
    }

    @ParameterizedTest
    @EnumSource(Operator.class)
    void groupAndDateConditionsKeepAllAnySemanticsWithOneMembershipRead(Operator operator) {
        SectionGroupRestriction condition = new SectionGroupRestriction(operator, List.of(group),
                List.of(new DateWindow(LocalDateTime.now().plusDays(5), null)));
        when(restrictions.restrictionsOf(Set.of(first, second)))
                .thenReturn(Map.of(first, condition, second, condition));
        when(groups.groupsByStudent(course)).thenReturn(Map.of(student, List.of(new CourseGroup(group, "2W1"))));
        UnitAccess expected = operator == Operator.ANY ? UnitAccess.ALLOWED : UnitAccess.DATE_RESTRICTED;
        assertThat(service.accessBySectionIncludingDates(course, student, List.of(first, second)))
                .containsEntry(first, expected).containsEntry(second, expected);
        verify(groups, times(1)).groupsByStudent(course);
        verify(restrictions, times(1)).restrictionsOf(Set.of(first, second));
    }

    @Test
    void restrictionsOutageNeverBecomesAnAllowedBatch() {
        RestrictionsUnavailableException failure = new RestrictionsUnavailableException(new IllegalStateException());
        when(restrictions.restrictionsOf(Set.of(first))).thenThrow(failure);
        assertThatThrownBy(() -> service.accessBySectionIncludingDates(course, student, List.of(first)))
                .isSameAs(failure);
        verifyNoInteractions(groups);
    }
}
