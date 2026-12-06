package com.utn.socialnotifications.chat.conversation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ConversationPolicyTest {

    private static final UUID ADA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID BEA = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID TEO = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final UUID ANA = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");
    private static final UUID GUY = UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee");
    private static final UUID COURSE = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private ConversationPolicy policy;
    private Person ada;
    private Person bea;
    private Person teo;
    private Person ana;
    private Person guy;

    @BeforeEach
    void setUp() {
        policy = new ConversationPolicy();
        ada = new Person(ADA, ParticipantRole.STUDENT);
        bea = new Person(BEA, ParticipantRole.STUDENT);
        teo = new Person(TEO, ParticipantRole.PROFESSOR);
        ana = new Person(ANA, ParticipantRole.ADMIN);
        guy = new Person(GUY, ParticipantRole.GESTOR);
    }

    @Test
    void twoStudentsOfAnActiveCourseCanOpenASocialRoom() {
        OpenOutcome outcome = policy.openDirect(ada, bea, course(CoursePhase.ACTIVE));

        assertTrue(outcome.isAllowed());
        assertEquals(RoomKind.STUDENT_PAIR, outcome.plan().kind());
        assertEquals(COURSE, outcome.plan().courseId());
        assertEquals(RoomAccess.OPEN, outcome.plan().access());
        assertEquals(ArchiveEffect.UNTOUCHED, outcome.plan().archiveEffect());
        assertTrue(outcome.plan().pendingModerationKept());
        assertFalse(outcome.plan().aiInteractionsPreserved());
    }

    @Test
    void twoStudentsCannotStartARoomOnceTheCourseIsInactive() {
        OpenOutcome outcome = policy.openDirect(ada, bea, course(CoursePhase.INACTIVE));

        assertFalse(outcome.isAllowed());
        assertEquals(DenyReason.COURSE_INACTIVE, outcome.reason());
        assertEquals(RoomKind.STUDENT_PAIR, outcome.kind());
    }

    @Test
    void twoStudentsCannotStartARoomOnceTheCourseIsArchived() {
        OpenOutcome outcome = policy.openDirect(ada, bea, course(CoursePhase.ARCHIVED));

        assertFalse(outcome.isAllowed());
        assertEquals(DenyReason.COURSE_ARCHIVED, outcome.reason());
    }

    @Test
    void aStudentOutsideTheCourseIsNotAPeer() {
        Person outsider = new Person(UUID.randomUUID(), ParticipantRole.STUDENT);

        OpenOutcome outcome = policy.openDirect(ada, outsider, course(CoursePhase.ACTIVE));

        assertEquals(DenyReason.NOT_A_MEMBER, outcome.reason());
    }

    @Test
    void aStudentCanTalkToTheirTeacherWhileTheCourseIsInactive() {
        OpenOutcome outcome = policy.openDirect(ada, teo, course(CoursePhase.INACTIVE));

        assertTrue(outcome.isAllowed());
        assertEquals(RoomKind.STUDENT_TEACHER, outcome.plan().kind());
        assertEquals(RoomAccess.OPEN, outcome.plan().access());
        assertEquals(ArchiveEffect.RETAIN_UNDER_REGIME, outcome.plan().archiveEffect());
    }

    @Test
    void aTeacherOpensWithAStudentEvenAfterTheCourseIsArchived() {
        OpenOutcome outcome = policy.openDirect(teo, ada, course(CoursePhase.ARCHIVED));

        assertTrue(outcome.isAllowed());
        assertEquals(RoomKind.STUDENT_TEACHER, outcome.plan().kind());
        assertEquals(RoomAccess.OPEN, outcome.plan().access());
        assertEquals(ArchiveEffect.RETAIN_UNDER_REGIME, outcome.plan().archiveEffect());
    }

    @Test
    void aStudentCannotStartTheTeacherRoomOnceTheCourseIsArchived() {
        OpenOutcome outcome = policy.openDirect(ada, teo, course(CoursePhase.ARCHIVED));

        assertEquals(DenyReason.COURSE_ARCHIVED, outcome.reason());
        assertEquals(RoomKind.STUDENT_TEACHER, outcome.kind());
    }

    @Test
    void staffDoNotNeedASharedCourse() {
        OpenOutcome outcome = policy.openDirect(teo, guy, null);

        assertTrue(outcome.isAllowed());
        assertEquals(RoomKind.STAFF, outcome.plan().kind());
        assertNull(outcome.plan().courseId());
        assertEquals(ArchiveEffect.UNTOUCHED, outcome.plan().archiveEffect());
    }

    @Test
    void anAdminOpensWithAnyUserAndTheMessageIsStillANormalRoom() {
        OpenOutcome outcome = policy.openDirect(ana, ada, course(CoursePhase.ARCHIVED));

        assertTrue(outcome.isAllowed());
        assertEquals(RoomKind.ADMIN_DIRECT, outcome.plan().kind());
        assertNull(outcome.plan().courseId());
        assertEquals(ArchiveEffect.UNTOUCHED, outcome.plan().archiveEffect());
    }

    @Test
    void aStudentCannotOpenTheAdminChannel() {
        OpenOutcome outcome = policy.openDirect(ada, ana, null);

        assertEquals(DenyReason.NOT_ALLOWED, outcome.reason());
    }

    @Test
    void anInactiveCourseClosesThePairAndTheGroupButNotTheTeacher() {
        assertEquals(RoomAccess.CLOSED, policy.accessAfter(RoomKind.STUDENT_PAIR, CoursePhase.INACTIVE));
        assertEquals(RoomAccess.CLOSED, policy.accessAfter(RoomKind.GROUP, CoursePhase.INACTIVE));
        assertEquals(RoomAccess.OPEN, policy.accessAfter(RoomKind.STUDENT_TEACHER, CoursePhase.INACTIVE));
        assertEquals(RoomAccess.OPEN, policy.accessAfter(RoomKind.STAFF, CoursePhase.ARCHIVED));
    }

    @Test
    void archiveHidesStudentPairAndGroupButKeepsTeacherRoomsWritable() {
        assertEquals(RoomAccess.HIDDEN, policy.accessAfter(RoomKind.STUDENT_PAIR, CoursePhase.ARCHIVED));
        assertEquals(RoomAccess.OPEN, policy.accessAfter(RoomKind.STUDENT_TEACHER, CoursePhase.ARCHIVED));
        assertEquals(RoomAccess.HIDDEN, policy.accessAfter(RoomKind.GROUP, CoursePhase.ARCHIVED));
        assertTrue(policy.canWrite(RoomAccess.OPEN));
        assertFalse(policy.canWrite(RoomAccess.CLOSED));
        assertFalse(policy.canWrite(RoomAccess.HIDDEN));
    }

    @Test
    void theGroupRoomPreservesAgentTurnsWhenSocialChatIsPurged() {
        DirectPlan group = policy.group(course(CoursePhase.ACTIVE));

        assertEquals(RoomKind.GROUP, group.kind());
        assertEquals(RoomAccess.OPEN, group.access());
        assertEquals(ArchiveEffect.UNTOUCHED, group.archiveEffect());
        assertTrue(group.aiInteractionsPreserved());
        assertTrue(group.pendingModerationKept());
        assertEquals(RoomAccess.HIDDEN, policy.group(course(CoursePhase.ARCHIVED)).access());
    }

    @Test
    void aStudentDirectoryOffersClassmatesTeachersAndTheGroup() {
        List<ConversationOffer> offers = policy.offers(ada, people(), List.of(course(CoursePhase.ACTIVE)));

        assertTrue(offers.stream().anyMatch(offer -> BEA.equals(offer.peerId())
                && offer.kind() == RoomKind.STUDENT_PAIR));
        assertTrue(offers.stream().anyMatch(offer -> TEO.equals(offer.peerId())
                && offer.kind() == RoomKind.STUDENT_TEACHER));
        assertTrue(offers.stream().anyMatch(offer -> offer.kind() == RoomKind.GROUP
                && offer.access() == RoomAccess.OPEN));
        assertFalse(offers.stream().anyMatch(offer -> ANA.equals(offer.peerId())));
    }

    @Test
    void anInactiveCourseDropsClassmatesAndClosesTheGroup() {
        List<ConversationOffer> offers = policy.offers(ada, people(), List.of(course(CoursePhase.INACTIVE)));

        assertFalse(offers.stream().anyMatch(offer -> offer.kind() == RoomKind.STUDENT_PAIR));
        assertTrue(offers.stream().anyMatch(offer -> TEO.equals(offer.peerId())
                && offer.access() == RoomAccess.OPEN));
        assertTrue(offers.stream().anyMatch(offer -> offer.kind() == RoomKind.GROUP
                && offer.access() == RoomAccess.CLOSED));
    }

    @Test
    void anArchivedCourseDropsTheStudentDirectory() {
        List<ConversationOffer> offers = policy.offers(ada, people(), List.of(course(CoursePhase.ARCHIVED)));

        assertTrue(offers.isEmpty());
    }

    @Test
    void aTeacherSeesStudentsStaffAndTheGroup() {
        List<ConversationOffer> offers = policy.offers(teo, people(), List.of(course(CoursePhase.ACTIVE)));

        assertTrue(offers.stream().anyMatch(offer -> ADA.equals(offer.peerId())
                && offer.kind() == RoomKind.STUDENT_TEACHER));
        assertTrue(offers.stream().anyMatch(offer -> GUY.equals(offer.peerId())
                && offer.kind() == RoomKind.STAFF && offer.courseId() == null));
        assertTrue(offers.stream().anyMatch(offer -> offer.kind() == RoomKind.GROUP));
    }

    @Test
    void anAdminIsOfferedEveryUserWithoutACourse() {
        List<ConversationOffer> offers = policy.offers(ana, people(), List.of());

        assertTrue(offers.stream().anyMatch(offer -> ADA.equals(offer.peerId())
                && offer.kind() == RoomKind.ADMIN_DIRECT && offer.courseId() == null));
        assertTrue(offers.stream().anyMatch(offer -> TEO.equals(offer.peerId())
                && offer.kind() == RoomKind.STAFF));
        assertFalse(offers.stream().anyMatch(offer -> ANA.equals(offer.peerId())));
    }

    private CourseSnapshot course(final CoursePhase phase) {
        return new CourseSnapshot(COURSE, phase, Set.of(ADA, BEA), Set.of(TEO));
    }

    private List<Person> people() {
        return List.of(ada, bea, teo, ana, guy);
    }
}
