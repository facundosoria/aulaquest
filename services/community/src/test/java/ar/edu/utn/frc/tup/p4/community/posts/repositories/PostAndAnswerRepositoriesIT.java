package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.posts.domain.VoteCounts;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionTemplate;

class PostAndAnswerRepositoriesIT extends AbstractIntegrationTest {

    @Autowired
    private PostJpaRepository postRepository;

    @Autowired
    private PostAnswerJpaRepository answerRepository;

    @Autowired
    private PostCommentJpaRepository commentRepository;

    @Autowired
    private PostVoteJpaRepository postVoteRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private UUID cohortId;
    private UUID forumId;
    private UUID authorId;
    private UUID postId;

    @BeforeEach
    void setUpTestData() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        postId = UUID.randomUUID();

        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, 'Cohorte', 'ACTIVE', ?)",
                cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, description, display_order, is_official, is_archived, created_by_user_id) "
                + "VALUES (?, ?, 'Consultas', 'Desc', 1, true, false, ?)", forumId, cohortId, authorId);
        jdbc.update("INSERT INTO posts (id, forum_id, cohort_id, author_user_id, post_type, title, content_markdown, is_deleted, "
                + "score, upvotes_count, downvotes_count, answers_count, views_count) "
                + "VALUES (?, ?, ?, ?, 'QUESTION', 'Pregunta 1', 'Detalle', false, 0, 0, 0, 0, 0)",
                postId, forumId, cohortId, authorId);
    }

    @Test
    @DisplayName("postRepository incrementAndGetViewsCount updates atomically")
    void postRepository_incrementViews() {
        final int v1 = postRepository.incrementAndGetViewsCount(postId);
        final int v2 = postRepository.incrementAndGetViewsCount(postId);

        assertThat(v1).isEqualTo(1);
        assertThat(v2).isEqualTo(2);

        final PostEntity post = postRepository.findById(postId).orElseThrow();
        assertThat(post.getViewsCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("postRepository increment and decrement answers count never drops below zero")
    void postRepository_answersCountAtomic() {
        assertThat(postRepository.incrementAndGetAnswersCount(postId)).isEqualTo(1);
        assertThat(postRepository.incrementAndGetAnswersCount(postId)).isEqualTo(2);
        assertThat(postRepository.decrementAndGetAnswersCount(postId)).isEqualTo(1);
        assertThat(postRepository.decrementAndGetAnswersCount(postId)).isZero();
        assertThat(postRepository.decrementAndGetAnswersCount(postId)).isZero();
    }

    @Test
    @DisplayName("postRepository updateVoteCounters atomically updates score, upvotes and downvotes")
    void postRepository_updateVoteCounters() {
        final VoteCounts c1 = postRepository.updateVoteCounters(postId, 1, 1, 0);
        assertThat(c1.score()).isEqualTo(1);
        assertThat(c1.upvotesCount()).isEqualTo(1);
        assertThat(c1.downvotesCount()).isZero();

        final VoteCounts c2 = postRepository.updateVoteCounters(postId, -2, -1, 1);
        assertThat(c2.score()).isEqualTo(-1);
        assertThat(c2.upvotesCount()).isZero();
        assertThat(c2.downvotesCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("postRepository lockForumArchived tells whether forum is archived")
    void postRepository_lockForumArchived() {
        transactionTemplate.execute(status -> {
            final Optional<Boolean> archived = postRepository.lockForumArchived(postId);
            assertThat(archived).contains(false);
            return null;
        });

        jdbc.update("UPDATE forums SET is_archived = true WHERE id = ?", forumId);

        transactionTemplate.execute(status -> {
            final Optional<Boolean> archived = postRepository.lockForumArchived(postId);
            assertThat(archived).contains(true);
            return null;
        });

        transactionTemplate.execute(status -> {
            final Optional<Boolean> archived = postRepository.lockForumArchived(UUID.randomUUID());
            assertThat(archived).isEmpty();
            return null;
        });
    }

    @Test
    @DisplayName("postAnswerRepository answers order: isAccepted DESC, isTeacherValidated DESC, score DESC, createdAt ASC")
    void answerRepository_ordering() {
        final Instant baseTime = Instant.parse("2026-10-25T10:00:00Z");

        final UUID a1 = UUID.randomUUID(); // regular
        final UUID a2 = UUID.randomUUID(); // accepted
        final UUID a3 = UUID.randomUUID(); // teacher validated
        final UUID a4 = UUID.randomUUID(); // higher score

        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, is_teacher_validated, score, created_at) "
                + "VALUES (?, ?, ?, 'Ans 1', false, false, 0, ?)", a1, postId, authorId, java.sql.Timestamp.from(baseTime.plusSeconds(10)));
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, is_teacher_validated, score, created_at) "
                + "VALUES (?, ?, ?, 'Ans 2', true, false, 0, ?)", a2, postId, authorId, java.sql.Timestamp.from(baseTime.plusSeconds(20)));
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, is_teacher_validated, score, created_at) "
                + "VALUES (?, ?, ?, 'Ans 3', false, true, 0, ?)", a3, postId, authorId, java.sql.Timestamp.from(baseTime.plusSeconds(30)));
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, is_teacher_validated, score, created_at) "
                + "VALUES (?, ?, ?, 'Ans 4', false, false, 5, ?)", a4, postId, authorId, java.sql.Timestamp.from(baseTime.plusSeconds(40)));

        final Page<PostAnswerEntity> page = answerRepository.findAnswersByPostId(postId, PageRequest.of(0, 10));
        final List<UUID> ids = page.getContent().stream().map(PostAnswerEntity::getId).toList();

        // 1st: accepted (a2)
        // 2nd: teacher validated (a3)
        // 3rd: highest score (a4)
        // 4th: regular (a1)
        assertThat(ids).containsExactly(a2, a3, a4, a1);
    }

    @Test
    @DisplayName("answerRepository findPostIdById ignores soft deleted answers")
    void answerRepository_findPostIdById_softDelete() {
        final UUID answerId = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_deleted) "
                + "VALUES (?, ?, ?, 'Content', false)", answerId, postId, authorId);

        assertThat(answerRepository.findPostIdById(answerId)).contains(postId);

        jdbc.update("UPDATE post_answers SET is_deleted = true WHERE id = ?", answerId);
        assertThat(answerRepository.findPostIdById(answerId)).isEmpty();
    }

    @Test
    @DisplayName("answerRepository findByPostIdAndIsAcceptedTrue finds accepted answer")
    void answerRepository_findAccepted() {
        final UUID answerId = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted) "
                + "VALUES (?, ?, ?, 'Accepted', true)", answerId, postId, authorId);

        final Optional<PostAnswerEntity> accepted = answerRepository.findByPostIdAndIsAcceptedTrue(postId);
        assertThat(accepted).isPresent();
        assertThat(accepted.get().getId()).isEqualTo(answerId);
        assertThat(accepted.get().isAccepted()).isTrue();
    }

    @Test
    @DisplayName("answerRepository updateVoteCounters atomically updates score, upvotes and downvotes")
    void answerRepository_updateVoteCounters() {
        final UUID answerId = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, score, upvotes_count, downvotes_count) "
                + "VALUES (?, ?, ?, 'Answer Vote Test', 0, 0, 0)", answerId, postId, authorId);

        final VoteCounts c1 = answerRepository.updateVoteCounters(answerId, 1, 1, 0);
        assertThat(c1.score()).isEqualTo(1);
        assertThat(c1.upvotesCount()).isEqualTo(1);
        assertThat(c1.downvotesCount()).isZero();

        final VoteCounts c2 = answerRepository.updateVoteCounters(answerId, -2, -1, 1);
        assertThat(c2.score()).isEqualTo(-1);
        assertThat(c2.upvotesCount()).isZero();
        assertThat(c2.downvotesCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("postCommentRepository distinguishes direct post comments from answer child comments")
    void commentRepository_commentsQuery() {
        final UUID a1 = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, 'Ans')",
                a1, postId, authorId);

        final UUID cDirect1 = UUID.randomUUID();
        final UUID cDirect2 = UUID.randomUUID();
        final UUID cChild = UUID.randomUUID();

        final Instant now = Instant.now();
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text, created_at) "
                + "VALUES (?, ?, ?, NULL, ?, 'Direct 1', ?)", cDirect1, cohortId, postId, authorId, java.sql.Timestamp.from(now.minusSeconds(10)));
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text, created_at) "
                + "VALUES (?, ?, ?, NULL, ?, 'Direct 2', ?)", cDirect2, cohortId, postId, authorId, java.sql.Timestamp.from(now));
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text, created_at) "
                + "VALUES (?, ?, ?, ?, ?, 'Child Ans 1', ?)", cChild, cohortId, postId, a1, authorId, java.sql.Timestamp.from(now));

        final List<PostCommentEntity> directComments = commentRepository.findDirectCommentsByPostId(postId);
        assertThat(directComments).hasSize(2);
        assertThat(directComments.get(0).getId()).isEqualTo(cDirect1);
        assertThat(directComments.get(1).getId()).isEqualTo(cDirect2);

        final List<PostCommentEntity> answerComments = commentRepository.findCommentsByPostIdAndAnswerIds(postId, List.of(a1));
        assertThat(answerComments).hasSize(1);
        assertThat(answerComments.get(0).getId()).isEqualTo(cChild);
    }

    @Test
    @DisplayName("post_votes rejects a second vote of the same user on the same post (composite primary key)")
    void postVoteRepository_compositePrimaryKey() {
        // Raw SQL: save() on an existing id would merge into an UPDATE and never reach the constraint.
        final String insertVote = "INSERT INTO post_votes (post_id, user_id, vote_value) VALUES (?, ?, ?)";
        jdbc.update(insertVote, postId, authorId, 1);

        assertThatThrownBy(() -> jdbc.update(insertVote, postId, authorId, -1))
                .isInstanceOf(DataIntegrityViolationException.class);

        // The same user may vote on another post, and another user on the same post.
        final UUID otherPostId = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, forum_id, cohort_id, author_user_id, post_type, title, content_markdown, is_deleted) "
                + "VALUES (?, ?, ?, ?, 'QUESTION', 'Pregunta 2', 'Detalle', false)", otherPostId, forumId, cohortId, authorId);
        jdbc.update(insertVote, otherPostId, authorId, 1);
        jdbc.update(insertVote, postId, UUID.randomUUID(), 1);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_votes WHERE post_id = ?", Integer.class, postId))
                .isEqualTo(2);
        assertThat(postVoteRepository.findByPostIdAndUserId(postId, authorId))
                .hasValueSatisfying(vote -> assertThat(vote.getVoteValue()).isEqualTo((short) 1));
    }
}
