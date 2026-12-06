package com.utn.socialnotifications.chat.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.directory.global.DirectoryPerson;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.support.RequestIdentityScope;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The whole diffusion circuit against a real PostgreSQL, with nothing replaced: the campaign and its
 * messages, the rooms the people are written in, the messages that land in them, the idempotency
 * indexes and the isolation between senders. The unit tests mock the services around the campaign;
 * what a professor really gets from a roster of real people only shows up here.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals"})
class ChatBroadcastPostgresIntegrationTest extends ChatPostgresIntegrationTest {

    private static final UUID ORG = Organizations.ORG_A;
    private static final int STUDENTS = 3;
    private static final int THREADS_WAIT_SECONDS = 60;

    private final UUID professor = UUID.randomUUID();
    private final UUID otherProfessor = UUID.randomUUID();
    private final List<UUID> students = new ArrayList<>();
    private final UUID course = UUID.randomUUID();
    private final UUID endedCourse = UUID.randomUUID();

    @Autowired
    private ChatBroadcastService service;

    @Autowired
    private DirectoryPersonRepository directory;

    @Autowired
    private CourseProjectionRepository courses;

    @Autowired
    private CourseMembershipProjectionRepository memberships;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        RequestIdentityScope.install();
        person(professor, "PROFESSOR");
        person(otherProfessor, "PROFESSOR");
        for (int index = 0; index < STUDENTS; index++) {
            final UUID student = UUID.randomUUID();
            students.add(student);
            person(student, "STUDENT");
        }
        courses.save(new CourseProjection(course, ORG, CourseStatus.ACTIVE, Instant.now()));
        courses.save(new CourseProjection(endedCourse, ORG, CourseStatus.ARCHIVED, Instant.now()));
        join(course, professor, ParticipantRole.PROFESSOR);
        join(course, otherProfessor, ParticipantRole.PROFESSOR);
        students.forEach(student -> join(course, student, ParticipantRole.STUDENT));
    }

    @AfterEach
    void tearDown() {
        RequestIdentityScope.clear();
    }

    @Test
    void aCampaignGoesFromCreationToDeletionWithItsMessagesDeliveredToEveryone() {
        final BroadcastResponse created = create("Aviso de parcial", "Mañana hay parcial", null, roster(students));

        assertThat(created.recipientCount()).isEqualTo(STUDENTS);
        assertThat(created.message().sentCount()).isEqualTo(STUDENTS);
        assertThat(created.message().failedCount()).isZero();
        assertThat(created.message().recipients()).allSatisfy(recipient -> {
            assertThat(recipient.status()).isEqualTo(BroadcastRecipientStatus.SENT);
            assertThat(recipient.channelId()).isNotNull();
            assertThat(recipient.messageId()).isNotNull();
        });
        // Every person got the message in a room of their own, marked with the campaign that sent it.
        assertThat(messagesDeliveredBy(created.broadcastId())).isEqualTo(STUDENTS);
        // The text is stored encrypted: the table never holds what the professor wrote.
        assertThat(jdbc.queryForObject("SELECT body FROM chat_broadcast_message WHERE id = ?", String.class,
                created.message().messageId())).isNotEqualTo("Mañana hay parcial");

        final BroadcastPage history = service.history(professor, 0, 20);
        assertThat(history.content()).singleElement().satisfies(row -> {
            assertThat(row.name()).isEqualTo("Aviso de parcial");
            assertThat(row.recipientCount()).isEqualTo(STUDENTS);
            assertThat(row.messageCount()).isEqualTo(1);
            assertThat(row.lastMessage().body()).isEqualTo("Mañana hay parcial");
        });

        final BroadcastDetail detail = service.detail(professor, created.broadcastId());
        assertThat(detail.recipients()).extracting(BroadcastAudienceResponse::userId)
                .containsExactlyInAnyOrderElementsOf(students);

        final BroadcastMessageResponse second = service.appendMessage(professor, ParticipantRole.PROFESSOR, ORG,
                created.broadcastId(), new AppendBroadcastMessageRequest("Recordatorio"), null);
        assertThat(second.sentCount()).isEqualTo(STUDENTS);
        assertThat(messagesDeliveredBy(created.broadcastId())).isEqualTo(2 * STUDENTS);

        final BroadcastMessagePage messages = service.messagePage(professor, created.broadcastId(), 0, 20);
        assertThat(messages.content()).extracting(BroadcastMessageSummary::body)
                .containsExactly("Recordatorio", "Mañana hay parcial");

        service.delete(professor, created.broadcastId());

        assertThat(count("chat_broadcast", created.broadcastId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_broadcast_message WHERE broadcast_id = ?",
                Integer.class, created.broadcastId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_broadcast_recipient WHERE broadcast_id = ?",
                Integer.class, created.broadcastId())).isZero();
        // What already reached the rooms stays there.
        assertThat(messagesDeliveredBy(created.broadcastId())).isEqualTo(2 * STUDENTS);
        assertThat(service.history(professor, 0, 20).content()).isEmpty();
    }

    @Test
    void aRecipientCannotBeAddressedThroughACourseThatEnded() {
        final UUID student = students.get(0);
        join(endedCourse, professor, ParticipantRole.PROFESSOR);
        join(endedCourse, student, ParticipantRole.STUDENT);

        assertThatThrownBy(() -> create("Aviso", "Hola", null,
                List.of(new BroadcastRecipientRequest(student, endedCourse))))
                .isInstanceOf(InvalidChatRequestException.class);

        // The same person through the course that is running is fine.
        final BroadcastResponse created = create("Aviso", "Hola", null,
                List.of(new BroadcastRecipientRequest(student, course)));
        assertThat(created.message().sentCount()).isEqualTo(1);
    }

    @Test
    void aRecipientOfAnotherOrganizationCannotBeAddressed() {
        final UUID foreignCourse = UUID.randomUUID();
        final UUID foreigner = UUID.randomUUID();
        person(foreigner, "STUDENT");
        courses.save(new CourseProjection(foreignCourse, UUID.randomUUID(), CourseStatus.ACTIVE, Instant.now()));
        join(foreignCourse, professor, ParticipantRole.PROFESSOR);
        join(foreignCourse, foreigner, ParticipantRole.STUDENT);

        assertThatThrownBy(() -> create("Aviso", "Hola", null,
                List.of(new BroadcastRecipientRequest(foreigner, foreignCourse))))
                .isInstanceOf(InvalidChatRequestException.class);
        assertThat(service.history(professor, 0, 20).content()).isEmpty();
    }

    /**
     * Pins the contract the API has today: one recipient the server cannot accept rejects the whole
     * request, and nothing is created or sent. The front relies on it to tell a bad roster from a
     * delivery failure, so changing it is a decision for both sides.
     */
    @Test
    void oneRecipientWhoIsNotAnActiveMemberRejectsTheWholeCreateAndSendsNothing() {
        deactivate(course, students.get(2));

        assertThatThrownBy(() -> create("Aviso", "Hola", null, roster(students)))
                .isInstanceOf(InvalidChatRequestException.class)
                .satisfies(error -> assertThat(((InvalidChatRequestException) error).errors())
                        .singleElement().satisfies(entry -> assertThat(entry.get("field"))
                                .isEqualTo("recipients.user_id")));

        assertThat(service.history(professor, 0, 20).content()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_message WHERE author_id = ?", Integer.class,
                professor)).isZero();
    }

    @Test
    void aRecipientWhoLeftAfterTheCampaignIsReportedNotEligibleAndTheRestStillGetTheMessage() {
        final BroadcastResponse created = create("Aviso", "Hola", null, roster(students));
        final UUID leaver = students.get(1);
        deactivate(course, leaver);

        final BroadcastMessageResponse second = service.appendMessage(professor, ParticipantRole.PROFESSOR, ORG,
                created.broadcastId(), new AppendBroadcastMessageRequest("Segundo"), null);

        assertThat(second.sentCount()).isEqualTo(STUDENTS - 1);
        assertThat(second.failedCount()).isEqualTo(1);
        assertThat(second.recipients()).filteredOn(recipient -> recipient.userId().equals(leaver))
                .singleElement().satisfies(recipient -> {
                    assertThat(recipient.status()).isEqualTo(BroadcastRecipientStatus.FAILED);
                    assertThat(recipient.error()).isEqualTo("NOT_ELIGIBLE");
                });
        assertThat(messagesDeliveredBy(created.broadcastId())).isEqualTo(STUDENTS + STUDENTS - 1);
    }

    @Test
    void theSameRecipientCourseListedTwiceIsWrittenOnce() {
        final UUID student = students.get(0);

        final BroadcastResponse created = create("Aviso", "Hola", null, List.of(
                new BroadcastRecipientRequest(student, course), new BroadcastRecipientRequest(student, course)));

        assertThat(created.recipientCount()).isEqualTo(1);
        assertThat(messagesDeliveredBy(created.broadcastId())).isEqualTo(1);
    }

    @Test
    void retryingACreateWithTheSameKeyReturnsTheSameCampaignAndSendsNothingNew() {
        final BroadcastResponse first = create("Aviso", "Hola", "create-key", roster(students));
        final BroadcastResponse retry = create("Aviso", "Hola", "create-key", roster(students));

        assertThat(retry.broadcastId()).isEqualTo(first.broadcastId());
        assertThat(retry.message().messageId()).isEqualTo(first.message().messageId());
        assertThat(retry.message().sentCount()).isEqualTo(STUDENTS);
        assertThat(messagesDeliveredBy(first.broadcastId())).isEqualTo(STUDENTS);
        assertThat(service.history(professor, 0, 20).content()).hasSize(1);
    }

    @Test
    void retryingAnAppendWithTheSameKeyAddsOneMessageNotTwo() {
        final BroadcastResponse created = create("Aviso", "Hola", null, roster(students));
        final AppendBroadcastMessageRequest request = new AppendBroadcastMessageRequest("Otro");

        final BroadcastMessageResponse first = service.appendMessage(professor, ParticipantRole.PROFESSOR, ORG,
                created.broadcastId(), request, "append-key");
        final BroadcastMessageResponse retry = service.appendMessage(professor, ParticipantRole.PROFESSOR, ORG,
                created.broadcastId(), request, "append-key");

        assertThat(retry.messageId()).isEqualTo(first.messageId());
        assertThat(service.messagePage(professor, created.broadcastId(), 0, 20).totalElements()).isEqualTo(2);
        assertThat(messagesDeliveredBy(created.broadcastId())).isEqualTo(2 * STUDENTS);
    }

    @Test
    void twoRequestsWithTheSameKeyAtTheSameTimeNeverDuplicateACampaignOrAMessage() throws Exception {
        final Race<BroadcastResponse> race = raceTwice(() -> create("Aviso", "Hola", "double-click",
                roster(students)));

        // Whatever the loser was told, the database holds one campaign and one message per person.
        assertThat(race.answers()).isNotEmpty();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM chat_broadcast WHERE sender_id = ? AND request_id IS NOT NULL",
                Integer.class, professor)).isEqualTo(1);
        assertThat(messagesDeliveredBy(race.answers().get(0).broadcastId())).isEqualTo(STUDENTS);
    }

    /**
     * A double click that sends the same create twice at once: the request that loses the race is told
     * to retry with a conflict, never with a server error, and the retry it is asked for gets the
     * result the winner stored instead of sending again.
     */
    @Test
    void theCreateThatLosesTheRaceIsAConflictAndItsRetryGetsTheStoredResult() throws Exception {
        final Race<BroadcastResponse> race = raceTwice(() -> create("Aviso", "Hola", "double-click",
                roster(students)));

        assertThat(race.refusals()).allSatisfy(refusal -> assertThat(refusal)
                .isInstanceOf(BroadcastRequestInProgressException.class));
        final BroadcastResponse retry = create("Aviso", "Hola", "double-click", roster(students));
        assertThat(race.answers()).extracting(BroadcastResponse::broadcastId).containsOnly(retry.broadcastId());
        assertThat(messagesDeliveredBy(retry.broadcastId())).isEqualTo(STUDENTS);
    }

    @Test
    void twoAppendsWithTheSameKeyAtTheSameTimeNeverDuplicateTheMessageAndTheLoserIsAConflict() throws Exception {
        final UUID campaign = create("Aviso", "Hola", null, roster(students)).broadcastId();

        final Race<BroadcastMessageResponse> race = raceTwice(() -> service.appendMessage(professor,
                ParticipantRole.PROFESSOR, ORG, campaign, new AppendBroadcastMessageRequest("Otro"), "double-click"));

        assertThat(race.answers()).isNotEmpty();
        assertThat(race.refusals()).allSatisfy(refusal -> assertThat(refusal)
                .isInstanceOf(BroadcastRequestInProgressException.class));
        assertThat(service.messagePage(professor, campaign, 0, 20).totalElements()).isEqualTo(2);
        assertThat(messagesDeliveredBy(campaign)).isEqualTo(2 * STUDENTS);
    }

    private <T> Race<T> raceTwice(final Callable<T> request) throws Exception {
        final CyclicBarrier bothReady = new CyclicBarrier(2);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        final List<Future<T>> calls = new ArrayList<>();
        try {
            for (int attempt = 0; attempt < 2; attempt++) {
                calls.add(pool.submit(() -> {
                    RequestIdentityScope.install();
                    try {
                        bothReady.await(THREADS_WAIT_SECONDS, TimeUnit.SECONDS);
                        return request.call();
                    } finally {
                        RequestIdentityScope.clear();
                    }
                }));
            }
            final List<T> answers = new ArrayList<>();
            final List<Throwable> refusals = new ArrayList<>();
            for (Future<T> call : calls) {
                try {
                    answers.add(call.get(THREADS_WAIT_SECONDS, TimeUnit.SECONDS));
                } catch (ExecutionException failure) {
                    refusals.add(failure.getCause());
                }
            }
            return new Race<>(answers, refusals);
        } finally {
            pool.shutdownNow();
        }
    }

    /** What each of two simultaneous requests got: the answers and the failures. */
    private record Race<T>(List<T> answers, List<Throwable> refusals) {
    }

    @Test
    void anotherProfessorOfTheSameCourseCannotSeeOrTouchTheCampaign() {
        final BroadcastResponse created = create("Aviso", "Hola", null, roster(students));
        final UUID id = created.broadcastId();

        assertThat(service.history(otherProfessor, 0, 20).content()).isEmpty();
        assertThatThrownBy(() -> service.detail(otherProfessor, id)).isInstanceOf(BroadcastNotFoundException.class);
        assertThatThrownBy(() -> service.messagePage(otherProfessor, id, 0, 20))
                .isInstanceOf(BroadcastNotFoundException.class);
        assertThatThrownBy(() -> service.appendMessage(otherProfessor, ParticipantRole.PROFESSOR, ORG, id,
                new AppendBroadcastMessageRequest("Intruso"), null)).isInstanceOf(BroadcastNotFoundException.class);
        assertThatThrownBy(() -> service.delete(otherProfessor, id)).isInstanceOf(BroadcastNotFoundException.class);

        // Nothing of the owner's campaign changed.
        assertThat(service.detail(professor, id).messageCount()).isEqualTo(1);
        assertThat(messagesDeliveredBy(id)).isEqualTo(STUDENTS);
    }

    @Test
    void aSenderWhoIsNotAMemberOfTheCourseCannotWriteThroughIt() {
        final UUID outsider = UUID.randomUUID();
        person(outsider, "PROFESSOR");

        assertThatThrownBy(() -> service.broadcast(outsider, ParticipantRole.PROFESSOR, ORG,
                new CreateBroadcastRequest("Aviso", "Hola", roster(students)), null))
                .isInstanceOf(InvalidChatRequestException.class);
        assertThat(service.history(outsider, 0, 20).content()).isEmpty();
    }

    @Test
    void aCampaignThatNeverExistedIsNotFound() {
        assertThatThrownBy(() -> service.detail(professor, UUID.randomUUID()))
                .isInstanceOf(BroadcastNotFoundException.class);
        assertThatThrownBy(() -> service.appendMessage(professor, ParticipantRole.PROFESSOR, ORG, UUID.randomUUID(),
                new AppendBroadcastMessageRequest("Hola"), null)).isInstanceOf(BroadcastNotFoundException.class);
    }

    @Test
    void historyIsNewestFirstAndPagedWithTheSizeCap() {
        for (int index = 0; index < 3; index++) {
            create("Aviso " + index, "Hola " + index, null, roster(students.subList(0, 1)));
        }

        final BroadcastPage firstPage = service.history(professor, 0, 2);
        assertThat(firstPage.content()).extracting(BroadcastSummary::name).containsExactly("Aviso 2", "Aviso 1");
        assertThat(firstPage.totalElements()).isEqualTo(3);
        assertThat(firstPage.totalPages()).isEqualTo(2);
        assertThat(service.history(professor, 1, 2).content()).extracting(BroadcastSummary::name)
                .containsExactly("Aviso 0");
        // A page larger than the cap is cut to it, never honoured.
        assertThat(service.history(professor, 0, 10_000).size()).isEqualTo(ChatBroadcastService.MAX_PAGE_SIZE);
    }

    private BroadcastResponse create(final String name, final String body, final String key,
                                     final List<BroadcastRecipientRequest> recipients) {
        return service.broadcast(professor, ParticipantRole.PROFESSOR, ORG,
                new CreateBroadcastRequest(name, body, recipients), key);
    }

    private List<BroadcastRecipientRequest> roster(final List<UUID> people) {
        return people.stream().map(person -> new BroadcastRecipientRequest(person, course)).toList();
    }

    private int messagesDeliveredBy(final UUID campaign) {
        final Integer total = jdbc.queryForObject("SELECT count(*) FROM chat_message WHERE broadcast_id = ?",
                Integer.class, campaign);
        return total == null ? 0 : total;
    }

    private int count(final String table, final UUID id) {
        final Integer total = jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE id = ?", Integer.class,
                id);
        return total == null ? 0 : total;
    }

    private void person(final UUID id, final String role) {
        final DirectoryPerson row = new DirectoryPerson(id);
        row.apply("Nombre", "Apellido", role, DirectoryPerson.ACTIVE, Instant.now());
        directory.save(row);
    }

    private void join(final UUID courseId, final UUID user, final ParticipantRole role) {
        memberships.save(new CourseMembershipProjection(courseId, user, role, Instant.now()));
    }

    private void deactivate(final UUID courseId, final UUID user) {
        final CourseMembershipProjection membership = memberships.findByCourseIdAndUserId(courseId, user)
                .orElseThrow();
        membership.deactivate(Instant.now());
        memberships.save(membership);
    }
}
