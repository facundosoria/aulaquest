package ar.edu.utn.frc.tup.p4.community.agentnotes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentMention;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteTrigger;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteExpirationJob;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteRequestService;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Pending agent notes against PostgreSQL (D19): a second request on the same message must not
 * break the transaction that stores the message, and a note that never gets an answer must not
 * stay pending forever.
 */
class AgentNotePendingIT extends AbstractIntegrationTest {

    private static final int REQUESTS = 2;
    private static final String TEXT = "@agente explicame los records";

    @Autowired
    private AgentNoteRequestService requestService;

    @Autowired
    private PostAgentNoteJpaRepository noteRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private PostJpaRepository postRepository;

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID cohortId;
    private UUID postId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        postId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        final UUID authorUserId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", authorUserId);
        final PostEntity post = PostTestFactory.createWithForum(postId, cohortId, forumId, authorUserId,
                "QUESTION", null, "Que es un record", TEXT, false);
        post.setStatus("OPEN");
        postRepository.saveAndFlush(post);
    }

    private AgentMention postMention() {
        return new AgentMention(cohortId, postId, "QUESTION", "OPEN", "Que es un record",
                AgentNoteTrigger.POST, postId, null, null, TEXT, null);
    }

    private Boolean requestInOwnTransaction() {
        // A different requester per request, so the rate limit never hides the duplicate.
        final UserIdentity requester = new UserIdentity(UUID.randomUUID(), Set.of("STUDENT"));
        return transactionTemplate.execute(status ->
                requestService.onNewMessage(postMention(), requester, CommunityRole.STUDENT));
    }

    private int pendingNotesOf(final UUID triggerId) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM post_agent_notes WHERE trigger_id = ? AND status = 'PENDING'",
                Integer.class, triggerId);
    }

    private int mentionEvents() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM outbox_events WHERE event_type = 'COMMUNITY_AGENT_MENTIONED'",
                Integer.class);
    }

    private UUID insertNote(final UUID triggerId, final String status, final Instant createdAt) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO post_agent_notes (id, cohort_id, post_id, trigger_type, trigger_id, "
                        + "requested_by_user_id, status, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, cohortId, postId, "POST", triggerId, UUID.randomUUID(), status,
                Timestamp.from(createdAt), Timestamp.from(createdAt));
        return id;
    }

    private String statusOf(final UUID noteId) {
        return jdbc.queryForObject("SELECT status FROM post_agent_notes WHERE id = ?", String.class, noteId);
    }

    @Test
    @DisplayName("Dos pedidos simultaneos sobre el mismo mensaje dejan una sola nota PENDING y ninguno falla")
    void concurrentMentionsOnTheSameMessageDoNotFailTheWriteTransaction() throws Exception {
        final CountDownLatch ready = new CountDownLatch(REQUESTS);
        final CountDownLatch go = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(REQUESTS);
        final List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < REQUESTS; i++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return requestInOwnTransaction();
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            // Both transactions must commit; get() rethrows a violation of uq_agent_notes_one_pending.
            int created = 0;
            for (final Future<Boolean> result : results) {
                created += Boolean.TRUE.equals(result.get(10, TimeUnit.SECONDS)) ? 1 : 0;
            }
            assertThat(created).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        assertThat(pendingNotesOf(postId)).isEqualTo(1);
        assertThat(mentionEvents()).as("one event per stored note").isEqualTo(1);
    }

    @Test
    @DisplayName("Con una nota PENDING ya guardada, otro pedido sobre el mismo mensaje no rompe la transaccion")
    void requestOnAMessageWithAPendingNoteCommits() {
        insertNote(postId, "PENDING", Instant.now());

        assertThat(requestInOwnTransaction()).isFalse();

        assertThat(pendingNotesOf(postId)).isEqualTo(1);
        assertThat(mentionEvents()).isZero();
    }

    @Test
    @DisplayName("Una nota PENDING vencida pasa a FAILED y el mensaje puede volver a llamar al agente")
    void expiredPendingNoteFailsAndFreesTheMessage() {
        final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        final UUID expired = insertNote(postId, "PENDING", now.minus(Duration.ofMinutes(11)));
        final UUID recent = insertNote(UUID.randomUUID(), "PENDING", now.minus(Duration.ofMinutes(9)));
        final UUID answered = insertNote(UUID.randomUUID(), "READY", now.minus(Duration.ofHours(1)));
        final AgentNoteExpirationJob job = new AgentNoteExpirationJob(
                noteRepository, Clock.fixed(now, ZoneOffset.UTC), Duration.ofMinutes(10));

        transactionTemplate.executeWithoutResult(status -> job.expirePending());

        assertThat(statusOf(expired)).isEqualTo("FAILED");
        assertThat(statusOf(recent)).isEqualTo("PENDING");
        assertThat(statusOf(answered)).isEqualTo("READY");
        assertThat(requestInOwnTransaction()).as("the unique pending index no longer blocks the message").isTrue();
    }
}
