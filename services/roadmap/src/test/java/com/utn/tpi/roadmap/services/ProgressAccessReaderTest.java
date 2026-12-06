package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.groups.GroupAccessService;
import com.utn.tpi.roadmap.services.groups.UnitAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Remote access is resolved outside the local progress transaction. */
class ProgressAccessReaderTest {
    private final RoadmapRepository roadmaps = mock(RoadmapRepository.class);
    private final GroupAccessService groups = mock(GroupAccessService.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final AtomicBoolean inTransaction = new AtomicBoolean();
    private final UUID course = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final UUID roadmapId = UUID.randomUUID();
    private final UUID courseSectionId = UUID.randomUUID();
    private final RoadmapRef ref = RoadmapRef.primaryOf(course, roadmapId);
    private final RoadmapEntity roadmap = new RoadmapEntity();
    private SectionEntity section;
    private ProgressAccessReader reader;

    @BeforeEach
    void setUp() {
        section = new SectionEntity();
        section.setCourseSectionId(courseSectionId);
        section.setRoadmap(roadmap);
        roadmap.getSections().add(section);
        when(roadmaps.findById(roadmapId)).thenReturn(Optional.of(roadmap));
        when(transactions.execute(any())).thenAnswer(invocation -> {
            TransactionCallback<?> callback = invocation.getArgument(0);
            inTransaction.set(true);
            try {
                return callback.doInTransaction(new SimpleTransactionStatus());
            } finally {
                inTransaction.set(false);
            }
        });
        doCallRealMethod().when(groups).requireResolved(any(UnitAccess.class), any());
        reader = new ProgressAccessReader(roadmaps, groups, transactions);
    }

    @Test
    void remoteReadHappensOutsideTransactionAndIsNotRepeatedByNodeEvaluation() {
        when(groups.accessBySectionIncludingDates(course, student, Set.of(courseSectionId))).thenAnswer(call -> {
            assertThat(inTransaction).isFalse();
            return Map.of(courseSectionId, UnitAccess.DATE_RESTRICTED);
        });
        Function<NodeEntity, UnitAccess> access = reader.resolve(ref, student, candidate -> true);
        assertThat(access.apply(node(section))).isEqualTo(UnitAccess.DATE_RESTRICTED);
        assertThat(access.apply(node(section))).isEqualTo(UnitAccess.DATE_RESTRICTED);
        verify(groups).accessBySectionIncludingDates(course, student, Set.of(courseSectionId));
    }

    @Test
    void archivedRoadmapDoesNotDependOnCourses() {
        roadmap.setArchived(true);
        assertThat(reader.resolve(ref, student, candidate -> true).apply(node(section))).isEqualTo(UnitAccess.ALLOWED);
        verify(groups, never()).accessBySectionIncludingDates(any(), any(), any());
    }

    @Test
    void filteredSectionsAreNotSentToCourses() {
        reader.resolve(ref, student, candidate -> false);
        verify(groups).accessBySectionIncludingDates(course, student, Set.of());
    }

    @Test
    void manualSectionHasNoRemoteRestriction() {
        section.setCourseSectionId(null);
        assertThat(reader.resolve(ref, student, candidate -> true).apply(node(section))).isEqualTo(UnitAccess.ALLOWED);
    }

    @Test
    void unresolvedOrConcurrentlyChangedSectionNeverDefaultsToAllowed() {
        when(groups.accessBySectionIncludingDates(course, student, Set.of(courseSectionId))).thenReturn(Map.of());
        Function<NodeEntity, UnitAccess> access = reader.resolve(ref, student, candidate -> true);
        assertThatThrownBy(() -> access.apply(node(section))).isInstanceOf(ApiException.class);
        section.setCourseSectionId(UUID.randomUUID());
        assertThatThrownBy(() -> access.apply(node(section))).isInstanceOf(ApiException.class);
    }

    @Test
    void unknownRoadmapFailsBeforeRemoteRead() {
        when(roadmaps.findById(roadmapId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> reader.resolve(ref, student, candidate -> true)).isInstanceOf(ApiException.class);
        verifyNoInteractions(groups);
    }

    private static NodeEntity node(SectionEntity owner) {
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setSection(owner);
        return node;
    }
}
