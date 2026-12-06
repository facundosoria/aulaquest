package ar.edu.utn.frc.tup.p4.community.agentnotes.repositories;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class PostAgentNoteRepositoryIT extends AbstractIntegrationTest {

    @Autowired
    private PostAgentNoteJpaRepository repository;

    @Autowired
    private CohortCommunityJpaRepository communityRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private UUID cohortId;
    private UUID forumId;
    private UUID authorId;
    private UUID postId;

    @BeforeEach
    void setUpCohortAndPost() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        postId = UUID.randomUUID();

        communityRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(),
                "Cohorte Notas", "ACTIVE"));

        jdbc.update("INSERT INTO forums (id, cohort_id, title, description, display_order, is_official, is_archived, created_by_user_id) "
                + "VALUES (?, ?, 'General', 'Desc', 1, true, false, ?)", forumId, cohortId, authorId);
        jdbc.update("INSERT INTO posts (id, forum_id, cohort_id, author_user_id, post_type, title, content_markdown) "
                + "VALUES (?, ?, ?, ?, 'QUESTION', 'Titulo', 'Cuerpo')", postId, forumId, cohortId, authorId);
    }

    @Test
    @DisplayName("insertPendingIfAbsent inserts first note and ignores duplicate pending trigger on same message")
    void insertPendingIfAbsent_deduplication() {
        final PostAgentNoteEntity note1 = new PostAgentNoteEntity();
        note1.setId(UUID.randomUUID());
        note1.setCohortId(cohortId);
        note1.setPostId(postId);
        note1.setTriggerType("POST");
        note1.setTriggerId(postId);
        note1.setRequestedByUserId(authorId);
        note1.setStatus("PENDING");
        note1.setCreatedAt(Instant.now());
        note1.setUpdatedAt(Instant.now());

        final boolean inserted1 = transactionTemplate.execute(status -> repository.insertPendingIfAbsent(note1));
        assertThat(inserted1).isTrue();

        final PostAgentNoteEntity note2 = new PostAgentNoteEntity();
        note2.setId(UUID.randomUUID());
        note2.setCohortId(cohortId);
        note2.setPostId(postId);
        note2.setTriggerType("POST");
        note2.setTriggerId(postId);
        note2.setRequestedByUserId(authorId);
        note2.setStatus("PENDING");
        note2.setCreatedAt(Instant.now());
        note2.setUpdatedAt(Instant.now());

        final boolean inserted2 = transactionTemplate.execute(status -> repository.insertPendingIfAbsent(note2));
        assertThat(inserted2).isFalse();

        final List<PostAgentNoteEntity> notes = repository.findByPostIdOrderByCreatedAtAsc(postId);
        assertThat(notes).hasSize(1);
        assertThat(notes.get(0).getId()).isEqualTo(note1.getId());
    }

    @Test
    @DisplayName("findByPostIdOrderByCreatedAtAsc orders notes oldest first")
    void findByPostIdOrderByCreatedAtAsc_ordering() {
        final Instant base = Instant.parse("2026-10-25T15:00:00Z");

        final PostAgentNoteEntity n1 = new PostAgentNoteEntity();
        n1.setId(UUID.randomUUID());
        n1.setCohortId(cohortId);
        n1.setPostId(postId);
        n1.setTriggerType("POST");
        n1.setTriggerId(postId);
        n1.setRequestedByUserId(authorId);
        n1.setStatus("READY");
        n1.setCreatedAt(base.plusSeconds(10));
        n1.setUpdatedAt(base.plusSeconds(10));
        repository.saveAndFlush(n1);

        final PostAgentNoteEntity n2 = new PostAgentNoteEntity();
        n2.setId(UUID.randomUUID());
        n2.setCohortId(cohortId);
        n2.setPostId(postId);
        n2.setTriggerType("POST");
        n2.setTriggerId(postId);
        n2.setRequestedByUserId(authorId);
        n2.setStatus("READY");
        n2.setCreatedAt(base.plusSeconds(50));
        n2.setUpdatedAt(base.plusSeconds(50));
        repository.saveAndFlush(n2);

        final List<PostAgentNoteEntity> list = repository.findByPostIdOrderByCreatedAtAsc(postId);
        assertThat(list).hasSize(2);
        assertThat(list.get(0).getId()).isEqualTo(n1.getId());
        assertThat(list.get(1).getId()).isEqualTo(n2.getId());
    }

    @Test
    @DisplayName("failPendingCreatedBefore marks FAILED only pending notes older than cutoff")
    void failPendingCreatedBefore_batchFail() {
        final Instant cutoff = Instant.parse("2026-10-25T16:00:00Z");
        final Instant now = Instant.parse("2026-10-25T16:05:00Z");

        // 1. Pending and old -> should fail
        final PostAgentNoteEntity oldPending = new PostAgentNoteEntity();
        oldPending.setId(UUID.randomUUID());
        oldPending.setCohortId(cohortId);
        oldPending.setPostId(postId);
        oldPending.setTriggerType("POST");
        oldPending.setTriggerId(postId);
        oldPending.setRequestedByUserId(authorId);
        oldPending.setStatus("PENDING");
        oldPending.setCreatedAt(cutoff.minusSeconds(60));
        oldPending.setUpdatedAt(cutoff.minusSeconds(60));
        repository.saveAndFlush(oldPending);

        // 2. Pending and new -> should stay pending
        final PostAgentNoteEntity newPending = new PostAgentNoteEntity();
        newPending.setId(UUID.randomUUID());
        newPending.setCohortId(cohortId);
        newPending.setPostId(postId);
        newPending.setTriggerType("POST");
        newPending.setTriggerId(UUID.randomUUID());
        newPending.setRequestedByUserId(authorId);
        newPending.setStatus("PENDING");
        newPending.setCreatedAt(cutoff.plusSeconds(30));
        newPending.setUpdatedAt(cutoff.plusSeconds(30));
        repository.saveAndFlush(newPending);

        // 3. Already READY and old -> should remain READY
        final PostAgentNoteEntity oldReady = new PostAgentNoteEntity();
        oldReady.setId(UUID.randomUUID());
        oldReady.setCohortId(cohortId);
        oldReady.setPostId(postId);
        oldReady.setTriggerType("POST");
        oldReady.setTriggerId(UUID.randomUUID());
        oldReady.setRequestedByUserId(authorId);
        oldReady.setStatus("READY");
        oldReady.setCreatedAt(cutoff.minusSeconds(100));
        oldReady.setUpdatedAt(cutoff.minusSeconds(100));
        repository.saveAndFlush(oldReady);

        final int failedCount = transactionTemplate.execute(status ->
                repository.failPendingCreatedBefore(cutoff, now)
        );
        assertThat(failedCount).isEqualTo(1);

        final PostAgentNoteEntity reloadedOld = repository.findById(oldPending.getId()).orElseThrow();
        assertThat(reloadedOld.getStatus()).isEqualTo("FAILED");
        assertThat(reloadedOld.getUpdatedAt()).isEqualTo(now);

        final PostAgentNoteEntity reloadedNew = repository.findById(newPending.getId()).orElseThrow();
        assertThat(reloadedNew.getStatus()).isEqualTo("PENDING");

        final PostAgentNoteEntity reloadedReady = repository.findById(oldReady.getId()).orElseThrow();
        assertThat(reloadedReady.getStatus()).isEqualTo("READY");
    }

    @Test
    @DisplayName("countRequestsInWindow counts notes by user on thread within time window")
    void countRequestedByUserIdSince_timeWindow() {
        final Instant since = Instant.parse("2026-10-25T17:00:00Z");

        // 1. Note inside window
        final PostAgentNoteEntity inside = new PostAgentNoteEntity();
        inside.setId(UUID.randomUUID());
        inside.setCohortId(cohortId);
        inside.setPostId(postId);
        inside.setTriggerType("POST");
        inside.setTriggerId(postId);
        inside.setRequestedByUserId(authorId);
        inside.setStatus("READY");
        inside.setCreatedAt(since.plusSeconds(10));
        inside.setUpdatedAt(since.plusSeconds(10));
        repository.saveAndFlush(inside);

        // 2. Note before window
        final PostAgentNoteEntity before = new PostAgentNoteEntity();
        before.setId(UUID.randomUUID());
        before.setCohortId(cohortId);
        before.setPostId(postId);
        before.setTriggerType("POST");
        before.setTriggerId(UUID.randomUUID());
        before.setRequestedByUserId(authorId);
        before.setStatus("READY");
        before.setCreatedAt(since.minusSeconds(10));
        before.setUpdatedAt(since.minusSeconds(10));
        repository.saveAndFlush(before);

        // 3. Note by different user inside window
        final PostAgentNoteEntity otherUser = new PostAgentNoteEntity();
        otherUser.setId(UUID.randomUUID());
        otherUser.setCohortId(cohortId);
        otherUser.setPostId(postId);
        otherUser.setTriggerType("POST");
        otherUser.setTriggerId(UUID.randomUUID());
        otherUser.setRequestedByUserId(UUID.randomUUID());
        otherUser.setStatus("READY");
        otherUser.setCreatedAt(since.plusSeconds(10));
        otherUser.setUpdatedAt(since.plusSeconds(10));
        repository.saveAndFlush(otherUser);

        final long count = repository.countRequestsInWindow(postId, authorId, since);
        assertThat(count).isEqualTo(1);
    }

    @Test
    @DisplayName("countRequestsInWindow excludes the since instant itself")
    void countRequestedByUserIdSince_excludesTheBoundaryInstant() {
        final Instant since = Instant.parse("2026-10-25T17:00:00Z");

        saveNote(authorId, since);
        saveNote(authorId, since.minusNanos(1_000_000L));
        saveNote(authorId, since.plusNanos(1_000_000L));

        final long count = repository.countRequestsInWindow(postId, authorId, since);

        assertThat(count).isEqualTo(1);
    }

    private PostAgentNoteEntity saveNote(final UUID requestedBy, final Instant createdAt) {
        final PostAgentNoteEntity note = new PostAgentNoteEntity();
        note.setId(UUID.randomUUID());
        note.setCohortId(cohortId);
        note.setPostId(postId);
        note.setTriggerType("POST");
        note.setTriggerId(UUID.randomUUID());
        note.setRequestedByUserId(requestedBy);
        note.setStatus("READY");
        note.setCreatedAt(createdAt);
        note.setUpdatedAt(createdAt);
        return repository.saveAndFlush(note);
    }

    @Test
    @DisplayName("findByIdForUpdate pessimistic lock returns note when present")
    void findByIdForUpdate_present() {
        final PostAgentNoteEntity note = new PostAgentNoteEntity();
        note.setId(UUID.randomUUID());
        note.setCohortId(cohortId);
        note.setPostId(postId);
        note.setTriggerType("POST");
        note.setTriggerId(postId);
        note.setRequestedByUserId(authorId);
        note.setStatus("PENDING");
        note.setCreatedAt(Instant.now());
        note.setUpdatedAt(Instant.now());
        repository.saveAndFlush(note);

        transactionTemplate.execute(status -> {
            final Optional<PostAgentNoteEntity> locked = repository.findByIdForUpdate(note.getId());
            assertThat(locked).isPresent();
            assertThat(locked.get().getStatus()).isEqualTo("PENDING");
            return null;
        });

        transactionTemplate.execute(status -> {
            final Optional<PostAgentNoteEntity> missing = repository.findByIdForUpdate(UUID.randomUUID());
            assertThat(missing).isEmpty();
            return null;
        });
    }
}
