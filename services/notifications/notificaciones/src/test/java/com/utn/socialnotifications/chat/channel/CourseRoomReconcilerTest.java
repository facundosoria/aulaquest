package com.utn.socialnotifications.chat.channel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Behavior of the pass over the active courses (HU3/29, T05): what it counts, what it leaves alone and what
 * a failing course does to the rest.
 */
@DisplayName("Course room reconciler")
@SuppressWarnings("PMD.CommentSize")
class CourseRoomReconcilerTest {

    /** Course projection. */
    private final CourseProjectionRepository courses = mock(CourseProjectionRepository.class);

    /** Group rooms. */
    private final ChatChannelRepository channels = mock(ChatChannelRepository.class);

    /** Provisioning of one course. */
    private final CourseChannelProvisioningService provisioning = mock(CourseChannelProvisioningService.class);

    /** Subject under test. */
    private final CourseRoomReconciler reconciler = new CourseRoomReconciler(courses, channels, provisioning);

    @Test
    @DisplayName("visits only the active courses and counts created and already aligned ones")
    void countsCreatedAndSkipped() {
        final UUID fresh = UUID.randomUUID();
        final UUID provisioned = UUID.randomUUID();
        when(courses.findByStatus(CourseStatus.ACTIVE)).thenReturn(List.of(course(fresh), course(provisioned)));
        when(channels.findByPairKey(ConversationKeys.group(provisioned))).thenReturn(Optional.of(mock(ChatChannel.class)));
        when(channels.findByPairKey(ConversationKeys.group(fresh))).thenReturn(Optional.empty());
        when(provisioning.isInSync(provisioned)).thenReturn(true);

        final CourseRoomReconciliationReport report = reconciler.reconcile(false);

        assertThat(report.dryRun()).isFalse();
        assertThat(report.processed()).isEqualTo(2);
        assertThat(report.created()).isEqualTo(1);
        assertThat(report.realigned()).isZero();
        assertThat(report.skipped()).isEqualTo(1);
        assertThat(report.failed()).isZero();
        assertThat(report.failures()).isEmpty();
        verify(provisioning).provision(fresh);
        verify(provisioning).provision(provisioned);
        verify(courses, never()).findByStatus(CourseStatus.ARCHIVED);
        verify(courses, never()).findByStatus(CourseStatus.DRAFT);
        verify(courses, never()).findByStatus(CourseStatus.DISABLED);
    }

    @Test
    @DisplayName("a room that exists but whose members differ from the roster is realigned, not skipped")
    void countsARoomWithDriftAsRealigned() {
        final UUID fresh = UUID.randomUUID();
        final UUID aligned = UUID.randomUUID();
        final UUID drifted = UUID.randomUUID();
        when(courses.findByStatus(CourseStatus.ACTIVE))
                .thenReturn(List.of(course(fresh), course(aligned), course(drifted)));
        when(channels.findByPairKey(ConversationKeys.group(fresh))).thenReturn(Optional.empty());
        when(channels.findByPairKey(ConversationKeys.group(aligned))).thenReturn(Optional.of(mock(ChatChannel.class)));
        when(channels.findByPairKey(ConversationKeys.group(drifted))).thenReturn(Optional.of(mock(ChatChannel.class)));
        when(provisioning.isInSync(aligned)).thenReturn(true);
        when(provisioning.isInSync(drifted)).thenReturn(false);

        final CourseRoomReconciliationReport report = reconciler.reconcile(false);

        assertThat(report.processed()).isEqualTo(3);
        assertThat(report.created()).isEqualTo(1);
        assertThat(report.realigned()).isEqualTo(1);
        assertThat(report.skipped()).isEqualTo(1);
        verify(provisioning).provision(fresh);
        verify(provisioning).provision(aligned);
        verify(provisioning).provision(drifted);
    }

    @Test
    @DisplayName("a course that fails is reported with its id and the next course is still processed")
    void failureDoesNotStopTheRest() {
        final UUID broken = UUID.randomUUID();
        final UUID healthy = UUID.randomUUID();
        when(courses.findByStatus(CourseStatus.ACTIVE)).thenReturn(List.of(course(broken), course(healthy)));
        when(channels.findByPairKey(any())).thenReturn(Optional.empty());
        doThrow(new IllegalStateException("boom")).when(provisioning).provision(broken);

        final CourseRoomReconciliationReport report = reconciler.reconcile(false);

        assertThat(report.processed()).isEqualTo(2);
        assertThat(report.created()).isEqualTo(1);
        assertThat(report.failed()).isEqualTo(1);
        assertThat(report.failures()).hasSize(1);
        assertThat(report.failures().get(0).courseId()).isEqualTo(broken);
        assertThat(report.failures().get(0).reason()).isEqualTo("IllegalStateException: boom");
        verify(provisioning).provision(healthy);
    }

    @Test
    @DisplayName("a dry run reports what it would create and realign, and never provisions")
    void dryRunWritesNothing() {
        final UUID fresh = UUID.randomUUID();
        final UUID provisioned = UUID.randomUUID();
        final UUID drifted = UUID.randomUUID();
        when(courses.findByStatus(CourseStatus.ACTIVE))
                .thenReturn(List.of(course(fresh), course(provisioned), course(drifted)));
        when(channels.findByPairKey(ConversationKeys.group(provisioned))).thenReturn(Optional.of(mock(ChatChannel.class)));
        when(channels.findByPairKey(ConversationKeys.group(drifted))).thenReturn(Optional.of(mock(ChatChannel.class)));
        when(channels.findByPairKey(ConversationKeys.group(fresh))).thenReturn(Optional.empty());
        when(provisioning.isInSync(provisioned)).thenReturn(true);
        when(provisioning.isInSync(drifted)).thenReturn(false);

        final CourseRoomReconciliationReport report = reconciler.reconcile(true);

        assertThat(report.dryRun()).isTrue();
        assertThat(report.processed()).isEqualTo(3);
        assertThat(report.created()).isEqualTo(1);
        assertThat(report.realigned()).isEqualTo(1);
        assertThat(report.skipped()).isEqualTo(1);
        verify(provisioning, never()).provision(any());
    }

    @Test
    @DisplayName("with no active course the report is empty")
    void emptyPass() {
        when(courses.findByStatus(CourseStatus.ACTIVE)).thenReturn(List.of());

        final CourseRoomReconciliationReport report = reconciler.reconcile(false);

        assertThat(report.processed()).isZero();
        assertThat(report.created()).isZero();
        assertThat(report.realigned()).isZero();
        assertThat(report.skipped()).isZero();
        assertThat(report.failed()).isZero();
        verify(provisioning, never()).provision(any());
    }

    private static CourseProjection course(final UUID courseId) {
        return new CourseProjection(courseId, UUID.fromString("0a000000-0000-4000-8000-00000000000a"),
                CourseStatus.ACTIVE, Instant.now());
    }
}
