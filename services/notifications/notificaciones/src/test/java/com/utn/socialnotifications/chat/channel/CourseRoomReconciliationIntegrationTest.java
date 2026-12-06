package com.utn.socialnotifications.chat.channel;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.course.listener.CourseLifecycleEventListener;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Acceptance of the course room reconciliation (HU3/29, T05): the pass gives every active course its room,
 * a second pass changes nothing, a dry run writes nothing, and members follow the roster.
 *
 * <p>Courses that existed before the feature are simulated by removing a room after its course event
 * created it. The class is not transactional on purpose: the pass runs each course in its own transaction.</p>
 */
@SpringBootTest
@DisplayName("Course room reconciliation over real commits")
@SuppressWarnings("PMD.CommentSize")
class CourseRoomReconciliationIntegrationTest {

    /** Consumer of the courses topic, called as Kafka would call it. */
    @Autowired
    private CourseLifecycleEventListener listener;

    /** The pass under test. */
    @Autowired
    private CourseRoomReconciler reconciler;

    /** Rooms. */
    @Autowired
    private ChatChannelRepository channels;

    /** Room members. */
    @Autowired
    private ChatChannelMemberRepository members;

    /** Roster as the courses service reported it. */
    @Autowired
    private CourseMembershipProjectionRepository roster;

    @Test
    @DisplayName("gives each active course without a room its room, and a second pass changes nothing")
    void createsMissingRoomsAndIsIdempotent() {
        final UUID first = activeCourseWithoutRoom();
        final UUID second = activeCourseWithoutRoom();
        final UUID student = UUID.randomUUID();
        send("STUDENT_ENROLLED", first, student);
        removeRoom(first);

        final CourseRoomReconciliationReport run = reconciler.reconcile(false);

        assertThat(run.dryRun()).isFalse();
        assertThat(run.created()).isGreaterThanOrEqualTo(2);
        assertThat(run.failed()).isZero();
        assertThat(room(first)).isPresent();
        assertThat(room(second)).isPresent();
        assertThat(activeMemberIds(room(first).orElseThrow())).containsExactly(student);
        final long roomsAfterFirstRun = channels.count();
        final long membersAfterFirstRun = members.count();

        final CourseRoomReconciliationReport again = reconciler.reconcile(false);

        assertThat(again.created()).isZero();
        assertThat(again.realigned()).isZero();
        assertThat(again.failed()).isZero();
        assertThat(again.skipped()).isEqualTo(again.processed());
        assertThat(channels.count()).isEqualTo(roomsAfterFirstRun);
        assertThat(members.count()).isEqualTo(membersAfterFirstRun);
    }

    @Test
    @DisplayName("a dry run reports the missing room and writes nothing")
    void dryRunWritesNothing() {
        final UUID course = activeCourseWithoutRoom();
        final long roomsBefore = channels.count();

        final CourseRoomReconciliationReport report = reconciler.reconcile(true);

        assertThat(report.dryRun()).isTrue();
        assertThat(report.created()).isGreaterThanOrEqualTo(1);
        assertThat(room(course)).isEmpty();
        assertThat(channels.count()).isEqualTo(roomsBefore);
    }

    @Test
    @DisplayName("a dry run sees the room whose members drifted from the roster, and a real pass realigns it")
    void dryRunSeesRosterDrift() {
        final UUID course = UUID.randomUUID();
        final UUID stays = UUID.randomUUID();
        final UUID leaves = UUID.randomUUID();
        send("COURSE_COHORT_ACTIVATED", course, null);
        send("STUDENT_ENROLLED", course, stays);
        send("STUDENT_ENROLLED", course, leaves);
        roster.findByCourseIdAndUserId(course, leaves).ifPresent(roster::delete);
        final ChatChannel room = room(course).orElseThrow();

        final CourseRoomReconciliationReport preview = reconciler.reconcile(true);

        assertThat(preview.realigned()).isGreaterThanOrEqualTo(1);
        assertThat(activeMemberIds(room)).containsExactlyInAnyOrder(stays, leaves);

        final CourseRoomReconciliationReport run = reconciler.reconcile(false);

        assertThat(run.realigned()).isGreaterThanOrEqualTo(1);
        assertThat(activeMemberIds(room)).containsExactly(stays);
    }

    @Test
    @DisplayName("draft and archived courses are left without a room")
    void inactiveCoursesAreNotTouched() {
        final UUID draft = UUID.randomUUID();
        final UUID archived = UUID.randomUUID();
        send("COURSE_COHORT_CREATED", draft, null);
        send("COURSE_COHORT_ARCHIVED", archived, null);
        removeRoom(draft);
        removeRoom(archived);

        reconciler.reconcile(false);

        assertThat(room(draft)).isEmpty();
        assertThat(room(archived)).isEmpty();
    }

    @Test
    @DisplayName("a student who left the roster loses access and the room keeps their membership record")
    void membersFollowTheRoster() {
        final UUID course = UUID.randomUUID();
        final UUID stays = UUID.randomUUID();
        final UUID leaves = UUID.randomUUID();
        send("COURSE_COHORT_ACTIVATED", course, null);
        send("STUDENT_ENROLLED", course, stays);
        send("STUDENT_ENROLLED", course, leaves);
        // The courses service dropped the student but the event never reached the chat.
        roster.findByCourseIdAndUserId(course, leaves).ifPresent(roster::delete);

        reconciler.reconcile(false);

        final ChatChannel room = room(course).orElseThrow();
        assertThat(activeMemberIds(room)).containsExactly(stays);
        assertThat(members.findAll().stream()
                .filter(member -> member.getChannelId().equals(room.getId()))
                .filter(member -> member.getUserId().equals(leaves))
                .filter(member -> member.getLeftAt() != null)).hasSize(1);
    }

    private UUID activeCourseWithoutRoom() {
        final UUID course = UUID.randomUUID();
        send("COURSE_COHORT_ACTIVATED", course, null);
        removeRoom(course);
        return course;
    }

    private void removeRoom(final UUID course) {
        room(course).ifPresent(room -> {
            members.deleteAll(members.findAll().stream()
                    .filter(member -> member.getChannelId().equals(room.getId()))
                    .toList());
            channels.delete(room);
        });
    }

    private Optional<ChatChannel> room(final UUID course) {
        return channels.findByPairKey(ConversationKeys.group(course));
    }

    private List<UUID> activeMemberIds(final ChatChannel room) {
        return members.findByChannelIdAndLeftAtIsNull(room.getId()).stream()
                .map(ChatChannelMember::getUserId)
                .toList();
    }

    private void send(final String type, final UUID courseId, final UUID studentId) {
        final String student = studentId == null ? "" : ",\"student_id\":\"" + studentId + "\"";
        final String json = "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"" + type
                + "\",\"event_version\":1,\"organization_id\":\"" + Organizations.ORG_A + "\",\"payload\":{\"course_cohort_id\":\"" + courseId + "\"" + student + "}}";
        listener.onCourseEvent(json, () -> { });
    }
}
