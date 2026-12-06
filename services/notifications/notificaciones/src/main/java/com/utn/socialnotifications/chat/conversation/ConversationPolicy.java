package com.utn.socialnotifications.chat.conversation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Who may open a room, how it is listed, and what archive does to it.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class ConversationPolicy {

    /**
     * Decides whether two people may open a direct room.
     *
     * @param actor person starting the conversation.
     * @param peer the other person.
     * @param course course facts. Null for staff and for an admin talking to anyone.
     * @return allowed plan, or a denial that still names the kind when the pair matches a rule.
     */
    public OpenOutcome openDirect(final Person actor, final Person peer, final CourseSnapshot course) {
        if (actor == null || peer == null || actor.id().equals(peer.id())) {
            return OpenOutcome.denied(null, DenyReason.SAME_ACTOR);
        }
        if (isStaff(actor.role()) && isStaff(peer.role())) {
            return OpenOutcome.allowed(staffPlan());
        }
        if (actor.role() == ParticipantRole.ADMIN) {
            return OpenOutcome.allowed(adminPlan());
        }
        if (isStudentPair(actor, peer)) {
            return studentPair(actor, peer, course);
        }
        if (isStudentTeacher(actor, peer)) {
            return studentTeacher(actor, peer, course);
        }
        return OpenOutcome.denied(null, DenyReason.NOT_ALLOWED);
    }

    /**
     * Access of an existing room after the course changes phase.
     *
     * @param kind room kind.
     * @param phase new course phase.
     * @return the listing state. Staff and admin rooms stay open.
     */
    public RoomAccess accessAfter(final RoomKind kind, final CoursePhase phase) {
        if (kind == RoomKind.STAFF || kind == RoomKind.ADMIN_DIRECT
                || kind == RoomKind.DIRECT || kind == RoomKind.FRIEND_GROUP) {
            return RoomAccess.OPEN;
        }
        // A teacher-student room is retained and stays writable no matter the course state (HU3/4):
        // the teacher writes in an archived or disabled course, and the student's reply is gated by
        // the authorization chain, not by the room access.
        if (kind == RoomKind.STUDENT_TEACHER) {
            return RoomAccess.OPEN;
        }
        if (phase == CoursePhase.ARCHIVED) {
            return RoomAccess.HIDDEN;
        }
        if (phase == CoursePhase.INACTIVE) {
            return RoomAccess.CLOSED;
        }
        return RoomAccess.OPEN;
    }

    /**
     * Returns whether a participant may post in a room with this access.
     *
     * @param access current listing state.
     * @return true only while the room is open.
     */
    public boolean canWrite(final RoomAccess access) {
        return access == RoomAccess.OPEN;
    }

    /**
     * Plans the global direct room of two people: bound to no course, so no course phase closes it
     * and no course purge reaches it.
     *
     * @return the plan.
     */
    public DirectPlan globalDirect() {
        return new DirectPlan(RoomKind.DIRECT, null, RoomAccess.OPEN, ArchiveEffect.UNTOUCHED, false, false, false);
    }

    /**
     * Plans a social group of friends: bound to no course, so no course phase closes it.
     *
     * @return the plan.
     */
    public DirectPlan friendGroup() {
        return new DirectPlan(RoomKind.FRIEND_GROUP, null, RoomAccess.OPEN, ArchiveEffect.UNTOUCHED, false, false,
                false);
    }

    /**
     * Plans the single group room of a course.
     *
     * @param course course facts.
     * @return the group plan, with no archive effect and the kept @agente turns.
     */
    public DirectPlan group(final CourseSnapshot course) {
        return new DirectPlan(
                RoomKind.GROUP,
                course.id(),
                accessAfter(RoomKind.GROUP, course.phase()),
                ArchiveEffect.UNTOUCHED,
                true,
                true,
                true);
    }

    /**
     * People and group rooms the actor is offered. Existing closed rows are not invented here.
     *
     * @param actor person looking at the directory.
     * @param people users the caller already knows.
     * @param courses courses the caller already knows.
     * @return offers. A peer already covered by a course room is not offered again as admin.
     */
    public List<ConversationOffer> offers(final Person actor, final List<Person> people,
                                          final List<CourseSnapshot> courses) {
        if (actor == null) {
            return List.of();
        }
        List<Person> roster = people == null ? List.of() : people;
        List<CourseSnapshot> knownCourses = courses == null ? List.of() : courses;
        List<ConversationOffer> offers = new ArrayList<>();
        Set<UUID> coveredPeers = new HashSet<>();
        addCourseOffers(actor, roster, knownCourses, offers, coveredPeers);
        addUnboundOffers(actor, roster, offers, coveredPeers);
        return List.copyOf(offers);
    }

    /**
     * Adds course-bound peers and the group room for courses the actor belongs to.
     *
     * @param actor person looking.
     * @param roster known users.
     * @param courses known courses.
     * @param offers destination.
     * @param coveredPeers peers already given a course-bound room.
     */
    private void addCourseOffers(final Person actor, final List<Person> roster,
                                 final List<CourseSnapshot> courses, final List<ConversationOffer> offers,
                                 final Set<UUID> coveredPeers) {
        for (CourseSnapshot course : courses) {
            if (!belongs(actor, course)) {
                continue;
            }
            for (Person peer : roster) {
                addCoursePeer(actor, peer, course, offers, coveredPeers);
            }
            addGroupOffer(course, offers);
        }
    }

    /**
     * Adds one course-bound peer when the rules allow that room.
     *
     * @param actor person looking.
     * @param peer candidate.
     * @param course course facts.
     * @param offers destination.
     * @param coveredPeers peers already given a course-bound room.
     */
    private void addCoursePeer(final Person actor, final Person peer, final CourseSnapshot course,
                               final List<ConversationOffer> offers, final Set<UUID> coveredPeers) {
        if (peer.id().equals(actor.id())) {
            return;
        }
        OpenOutcome outcome = openDirect(actor, peer, course);
        if (!outcome.isAllowed() || outcome.plan().courseId() == null) {
            return;
        }
        DirectPlan plan = outcome.plan();
        offers.add(new ConversationOffer(plan.kind(), plan.courseId(), peer.id(), plan.access()));
        coveredPeers.add(peer.id());
    }

    /**
     * Adds the group room while the course is not archived.
     *
     * @param course course facts.
     * @param offers destination.
     */
    private void addGroupOffer(final CourseSnapshot course, final List<ConversationOffer> offers) {
        if (course.phase() == CoursePhase.ARCHIVED) {
            return;
        }
        RoomAccess access = accessAfter(RoomKind.GROUP, course.phase());
        offers.add(new ConversationOffer(RoomKind.GROUP, course.id(), null, access));
    }

    /**
     * Adds staff and admin rooms that are not tied to a course.
     *
     * @param actor person looking.
     * @param roster known users.
     * @param offers destination.
     * @param coveredPeers peers already given a course-bound room.
     */
    private void addUnboundOffers(final Person actor, final List<Person> roster,
                                  final List<ConversationOffer> offers, final Set<UUID> coveredPeers) {
        if (!isStaff(actor.role())) {
            return;
        }
        for (Person peer : roster) {
            addUnboundPeer(actor, peer, offers, coveredPeers);
        }
    }

    /**
     * Adds one unbound peer when the rules allow it and no course room already covers them.
     *
     * @param actor person looking.
     * @param peer candidate.
     * @param offers destination.
     * @param coveredPeers peers already given a course-bound room.
     */
    private void addUnboundPeer(final Person actor, final Person peer,
                                final List<ConversationOffer> offers, final Set<UUID> coveredPeers) {
        if (peer.id().equals(actor.id()) || coveredPeers.contains(peer.id())) {
            return;
        }
        OpenOutcome outcome = openDirect(actor, peer, null);
        if (!outcome.isAllowed()) {
            return;
        }
        DirectPlan plan = outcome.plan();
        offers.add(new ConversationOffer(plan.kind(), null, peer.id(), plan.access()));
    }

    /**
     * Student pair, including the inactive and archived denials.
     *
     * @param actor one student.
     * @param peer the other student.
     * @param course course facts, possibly null.
     * @return the outcome.
     */
    private OpenOutcome studentPair(final Person actor, final Person peer, final CourseSnapshot course) {
        if (!bothEnrolled(actor, peer, course)) {
            return OpenOutcome.denied(RoomKind.STUDENT_PAIR, DenyReason.NOT_A_MEMBER);
        }
        if (course.phase() == CoursePhase.ARCHIVED) {
            return OpenOutcome.denied(RoomKind.STUDENT_PAIR, DenyReason.COURSE_ARCHIVED);
        }
        if (course.phase() == CoursePhase.INACTIVE) {
            return OpenOutcome.denied(RoomKind.STUDENT_PAIR, DenyReason.COURSE_INACTIVE);
        }
        return OpenOutcome.allowed(new DirectPlan(
                RoomKind.STUDENT_PAIR, course.id(), RoomAccess.OPEN,
                ArchiveEffect.UNTOUCHED, false, true, false));
    }

    /**
     * Student and teacher of the same course. Inactive still allows the room.
     *
     * @param actor one side.
     * @param peer the other side.
     * @param course course facts, possibly null.
     * @return the outcome.
     */
    private OpenOutcome studentTeacher(final Person actor, final Person peer, final CourseSnapshot course) {
        if (!teacherPairEnrolled(actor, peer, course)) {
            return OpenOutcome.denied(RoomKind.STUDENT_TEACHER, DenyReason.NOT_A_MEMBER);
        }
        // Asymmetry (HU3/4, CA4): in an archived course the teacher opens the conversation, so a
        // student cannot start one. The teacher is allowed in every state, and so is the student in a
        // merely inactive course.
        if (course.phase() == CoursePhase.ARCHIVED && actor.role() == ParticipantRole.STUDENT) {
            return OpenOutcome.denied(RoomKind.STUDENT_TEACHER, DenyReason.COURSE_ARCHIVED);
        }
        return OpenOutcome.allowed(new DirectPlan(
                RoomKind.STUDENT_TEACHER, course.id(), RoomAccess.OPEN,
                ArchiveEffect.RETAIN_UNDER_REGIME, false, false, true));
    }

    /**
     * Returns whether both students are on the course roster.
     *
     * @param actor one student.
     * @param peer the other student.
     * @param course course facts, possibly null.
     * @return true when both are enrolled.
     */
    private boolean bothEnrolled(final Person actor, final Person peer, final CourseSnapshot course) {
        return course != null && course.hasStudent(actor.id()) && course.hasStudent(peer.id());
    }

    /**
     * Returns whether the student and the teacher both belong to the course.
     *
     * @param actor one side.
     * @param peer the other side.
     * @param course course facts, possibly null.
     * @return true when the enrollment matches.
     */
    private boolean teacherPairEnrolled(final Person actor, final Person peer, final CourseSnapshot course) {
        Person student = actor.role() == ParticipantRole.STUDENT ? actor : peer;
        Person teacher = actor.role() == ParticipantRole.PROFESSOR ? actor : peer;
        return course != null && course.hasStudent(student.id()) && course.hasTeacher(teacher.id());
    }

    /**
     * Returns whether the actor is on the course roster.
     *
     * @param actor person looking.
     * @param course course facts.
     * @return true when the actor is a student or a teacher of the course.
     */
    private boolean belongs(final Person actor, final CourseSnapshot course) {
        return course.hasStudent(actor.id()) || course.hasTeacher(actor.id());
    }

    /**
     * Returns whether both roles are students.
     *
     * @param actor one side.
     * @param peer the other side.
     * @return true when both are students.
     */
    private boolean isStudentPair(final Person actor, final Person peer) {
        return actor.role() == ParticipantRole.STUDENT && peer.role() == ParticipantRole.STUDENT;
    }

    /**
     * Returns whether the pair is one student and one teacher.
     *
     * @param actor one side.
     * @param peer the other side.
     * @return true when the roles match a student-teacher room.
     */
    private boolean isStudentTeacher(final Person actor, final Person peer) {
        boolean actorStudent = actor.role() == ParticipantRole.STUDENT;
        boolean peerTeacher = peer.role() == ParticipantRole.PROFESSOR;
        boolean actorTeacher = actor.role() == ParticipantRole.PROFESSOR;
        boolean peerStudent = peer.role() == ParticipantRole.STUDENT;
        return (actorStudent && peerTeacher) || (actorTeacher && peerStudent);
    }

    /**
     * Returns whether the role counts as staff.
     *
     * @param role participant role.
     * @return true for teacher, admin and manager.
     */
    private boolean isStaff(final ParticipantRole role) {
        return role == ParticipantRole.PROFESSOR || role == ParticipantRole.ADMIN || role == ParticipantRole.GESTOR;
    }

    /**
     * Staff room. Archive does not apply.
     *
     * @return the plan.
     */
    private DirectPlan staffPlan() {
        return new DirectPlan(RoomKind.STAFF, null, RoomAccess.OPEN, ArchiveEffect.UNTOUCHED, false, false, false);
    }

    /**
     * Admin room with a non-staff user. The admin's own messages are still moderated later.
     *
     * @return the plan.
     */
    private DirectPlan adminPlan() {
        return new DirectPlan(RoomKind.ADMIN_DIRECT, null, RoomAccess.OPEN, ArchiveEffect.UNTOUCHED, false, false,
                true);
    }
}
