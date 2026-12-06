package ar.edu.utn.frc.tup.p4.community.agentnotes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Rate-limit queries of the agent note repository against PostgreSQL (issue 248): the window count
 * leaves the rate-limited notes out, and storing the rate-limited note of a message is idempotent.
 */
class PostAgentNoteRepositoryIT extends AbstractIntegrationTest {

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
    private UUID userId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        postId = UUID.randomUUID();
        userId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", userId);
        final PostEntity post = PostTestFactory.createWithForum(postId, cohortId, forumId, userId,
                "QUESTION", null, "Que es un record", "@agente explicame los records", false);
        post.setStatus("OPEN");
        postRepository.saveAndFlush(post);
    }

    private PostAgentNoteEntity note(final UUID triggerId, final UUID requester, final String status,
                                     final Instant createdAt) {
        final PostAgentNoteEntity note = new PostAgentNoteEntity();
        note.setId(UUID.randomUUID());
        note.setCohortId(cohortId);
        note.setPostId(postId);
        note.setTriggerType("POST");
        note.setTriggerId(triggerId);
        note.setRequestedByUserId(requester);
        note.setStatus(status);
        note.setCreatedAt(createdAt);
        note.setUpdatedAt(createdAt);
        return note;
    }

    private boolean insertRateLimited(final PostAgentNoteEntity note) {
        note.setRateLimited(true);
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> noteRepository.insertRateLimitedIfAbsent(note)));
    }

    private long countSince(final UUID requester, final Instant since) {
        return noteRepository.countRequestsInWindow(postId, requester, since);
    }

    @Test
    @DisplayName("El conteo de la ventana deja afuera las notas rate_limited pero cuenta las LIMITED del agente")
    void windowCountExcludesRateLimitedNotes() {
        final Instant now = Instant.now();
        final Instant since = now.minus(1, ChronoUnit.HOURS);
        noteRepository.saveAndFlush(note(UUID.randomUUID(), userId, "READY", now));
        // llm-service decided LIMITED (quota, loop): it keeps counting.
        noteRepository.saveAndFlush(note(UUID.randomUUID(), userId, "LIMITED", now));
        assertThat(insertRateLimited(note(UUID.randomUUID(), userId, "LIMITED", now))).isTrue();
        assertThat(insertRateLimited(note(UUID.randomUUID(), userId, "LIMITED", now))).isTrue();

        assertThat(countSince(userId, since)).isEqualTo(2);
    }

    @Test
    @DisplayName("El conteo respeta el usuario, el hilo y el inicio de la ventana")
    void windowCountIsPerUserThreadAndWindow() {
        final Instant now = Instant.now();
        final Instant since = now.minus(1, ChronoUnit.HOURS);
        noteRepository.saveAndFlush(note(UUID.randomUUID(), userId, "READY", now));
        noteRepository.saveAndFlush(note(UUID.randomUUID(), userId, "READY", now.minus(2, ChronoUnit.HOURS)));
        noteRepository.saveAndFlush(note(UUID.randomUUID(), UUID.randomUUID(), "READY", now));

        assertThat(countSince(userId, since)).isEqualTo(1);
        assertThat(noteRepository.countRequestsInWindow(UUID.randomUUID(), userId, since)).isZero();
    }

    @Test
    @DisplayName("insertRateLimitedIfAbsent guarda la nota una sola vez por mensaje")
    void insertRateLimitedIfAbsentIsIdempotentPerTrigger() {
        final UUID triggerId = UUID.randomUUID();
        final Instant now = Instant.now();

        assertThat(insertRateLimited(note(triggerId, userId, "LIMITED", now))).isTrue();
        assertThat(insertRateLimited(note(triggerId, userId, "LIMITED", now))).isFalse();

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM post_agent_notes WHERE trigger_id = ? AND is_rate_limited", Integer.class,
                triggerId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT status FROM post_agent_notes WHERE trigger_id = ?", String.class, triggerId))
                .isEqualTo("LIMITED");
    }

    @Test
    @DisplayName("Una nota rate_limited no bloquea la nota PENDING del mismo mensaje")
    void rateLimitedNoteDoesNotBlockThePendingNoteOfTheSameMessage() {
        final UUID triggerId = UUID.randomUUID();
        final Instant now = Instant.now();
        assertThat(insertRateLimited(note(triggerId, userId, "LIMITED", now))).isTrue();

        final boolean pending = Boolean.TRUE.equals(transactionTemplate.execute(status ->
                noteRepository.insertPendingIfAbsent(note(triggerId, userId, "PENDING", now))));

        assertThat(pending).isTrue();
    }
}
