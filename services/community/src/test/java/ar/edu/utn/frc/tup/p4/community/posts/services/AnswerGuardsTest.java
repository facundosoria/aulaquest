package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateAnswerRequest;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class AnswerGuardsTest {

    private static final UUID AUTHOR = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();

    private static UserIdentity user(final UUID id) {
        return new UserIdentity(id, Set.of("STUDENT"));
    }

    private static PostEntity post(final String type, final String status) {
        final PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setAuthorUserId(AUTHOR);
        post.setPostType(type);
        post.setStatus(status);
        return post;
    }

    private static void assertStatus(final Throwable thrown, final HttpStatus status) {
        assertThat(thrown).isInstanceOfSatisfying(CommunityException.class,
                e -> assertThat(e.getStatus()).isEqualTo(status));
    }

    @Test
    @DisplayName("requireAccess returns the resolved role and rejects NONE with 403")
    void requireAccess() {
        final CohortPermissionService permissions = mock(CohortPermissionService.class);
        final UUID cohort = UUID.randomUUID();
        final UserIdentity caller = user(AUTHOR);
        when(permissions.resolveRole(cohort, caller)).thenReturn(CommunityRole.STUDENT);

        assertThat(AnswerGuards.requireAccess(permissions, cohort, caller)).isEqualTo(CommunityRole.STUDENT);

        when(permissions.resolveRole(cohort, caller)).thenReturn(CommunityRole.NONE);
        assertThatThrownBy(() -> AnswerGuards.requireAccess(permissions, cohort, caller))
                .satisfies(t -> assertStatus(t, HttpStatus.FORBIDDEN));
    }

    @Test
    @DisplayName("getLivePost hides both missing and soft-deleted posts behind the same 404")
    void getLivePost() {
        final PostJpaRepository posts = mock(PostJpaRepository.class);
        final PostEntity live = post("QUESTION", "OPEN");
        final PostEntity deleted = post("QUESTION", "OPEN");
        deleted.setDeleted(true);
        when(posts.findById(live.getId())).thenReturn(Optional.of(live));
        when(posts.findById(deleted.getId())).thenReturn(Optional.of(deleted));
        final UUID missing = UUID.randomUUID();
        when(posts.findById(missing)).thenReturn(Optional.empty());

        assertThat(AnswerGuards.getLivePost(posts, live.getId())).isSameAs(live);
        assertThatThrownBy(() -> AnswerGuards.getLivePost(posts, deleted.getId()))
                .satisfies(t -> assertStatus(t, HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> AnswerGuards.getLivePost(posts, missing))
                .satisfies(t -> assertStatus(t, HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("getActiveAnswer treats a soft-deleted answer as not found")
    void getActiveAnswer() {
        final PostAnswerJpaRepository answers = mock(PostAnswerJpaRepository.class);
        final PostAnswerEntity live = new PostAnswerEntity();
        live.setId(UUID.randomUUID());
        final PostAnswerEntity deleted = new PostAnswerEntity();
        deleted.setId(UUID.randomUUID());
        deleted.setDeleted(true);
        when(answers.findById(live.getId())).thenReturn(Optional.of(live));
        when(answers.findById(deleted.getId())).thenReturn(Optional.of(deleted));

        assertThat(AnswerGuards.getActiveAnswer(answers, live.getId())).isSameAs(live);
        assertThatThrownBy(() -> AnswerGuards.getActiveAnswer(answers, deleted.getId()))
                .satisfies(t -> assertStatus(t, HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("requireMayDelete lets the author and staff through but not other members")
    void requireMayDelete() {
        final PostAnswerEntity answer = new PostAnswerEntity();
        answer.setAuthorUserId(AUTHOR);

        assertThatCode(() -> AnswerGuards.requireMayDelete(CommunityRole.STUDENT, user(AUTHOR), answer))
                .doesNotThrowAnyException();
        assertThatCode(() -> AnswerGuards.requireMayDelete(CommunityRole.PROFESSOR, user(OTHER), answer))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> AnswerGuards.requireMayDelete(CommunityRole.STUDENT, user(OTHER), answer))
                .satisfies(t -> assertStatus(t, HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> AnswerGuards.requireMayDelete(CommunityRole.STUDENT_MODERATOR, user(OTHER), answer))
                .satisfies(t -> assertStatus(t, HttpStatus.FORBIDDEN));
    }

    @Test
    @DisplayName("requireMayDelete never treats a null caller id as the author of an orphaned answer")
    void requireMayDeleteWithNullIds() {
        final PostAnswerEntity orphan = new PostAnswerEntity();

        assertThatThrownBy(() -> AnswerGuards.requireMayDelete(CommunityRole.STUDENT, user(null), orphan))
                .satisfies(t -> assertStatus(t, HttpStatus.FORBIDDEN));
    }

    @Test
    @DisplayName("requireContent rejects blank markdown")
    void requireContent() {
        assertThatCode(() -> AnswerGuards.requireContent(new UpdateAnswerRequest("text"))).doesNotThrowAnyException();
        assertThatThrownBy(() -> AnswerGuards.requireContent(new UpdateAnswerRequest("   ")))
                .satisfies(t -> assertStatus(t, HttpStatus.UNPROCESSABLE_CONTENT));
    }

    @Test
    @DisplayName("A locked thread blocks edits for students but not for staff")
    void lockedThreadBlocksNonStaff() {
        final PostEntity locked = post("QUESTION", "locked");
        final UpdateAnswerRequest request = new UpdateAnswerRequest("new text");

        assertThatThrownBy(() -> AnswerGuards.validateUpdateAnswerPermissions(
                locked, CommunityRole.STUDENT, true, request))
                .satisfies(t -> assertStatus(t, HttpStatus.CONFLICT));
        assertThatCode(() -> AnswerGuards.validateUpdateAnswerPermissions(
                locked, CommunityRole.PROFESSOR, true, request)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Editing someone else's answer needs the right role and a reason")
    void editingThirdPartyContent() {
        final PostEntity open = post("QUESTION", "OPEN");

        assertThatThrownBy(() -> AnswerGuards.validateUpdateAnswerPermissions(
                open, CommunityRole.STUDENT_MODERATOR, false, new UpdateAnswerRequest("x", "why", null)))
                .satisfies(t -> assertStatus(t, HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> AnswerGuards.validateUpdateAnswerPermissions(
                open, CommunityRole.PROFESSOR, false, new UpdateAnswerRequest("x", "  ", null)))
                .satisfies(t -> assertStatus(t, HttpStatus.UNPROCESSABLE_CONTENT));
        assertThatThrownBy(() -> AnswerGuards.validateUpdateAnswerPermissions(
                open, CommunityRole.PROFESSOR, false, new UpdateAnswerRequest("x")))
                .satisfies(t -> assertStatus(t, HttpStatus.UNPROCESSABLE_CONTENT));
        assertThatCode(() -> AnswerGuards.validateUpdateAnswerPermissions(
                open, CommunityRole.PROFESSOR, false, new UpdateAnswerRequest("x", "typo fix", null)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Authors editing their own answer need no reason")
    void authorEditsWithoutReason() {
        assertThatCode(() -> AnswerGuards.validateUpdateAnswerPermissions(
                post("QUESTION", "OPEN"), CommunityRole.STUDENT, true, new UpdateAnswerRequest("x")))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Only the author of a QUESTION may accept an answer")
    void requireQuestionAuthor() {
        assertThatCode(() -> AnswerGuards.requireQuestionAuthor(post("question", "OPEN"), user(AUTHOR)))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> AnswerGuards.requireQuestionAuthor(post("POST", "OPEN"), user(AUTHOR)))
                .satisfies(t -> assertStatus(t, HttpStatus.CONFLICT));
        assertThatThrownBy(() -> AnswerGuards.requireQuestionAuthor(post("QUESTION", "OPEN"), user(OTHER)))
                .satisfies(t -> assertStatus(t, HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> AnswerGuards.requireQuestionAuthor(post("QUESTION", "OPEN"), user(null)))
                .satisfies(t -> assertStatus(t, HttpStatus.FORBIDDEN));
    }

    @Test
    @DisplayName("requireNotOwnAnswer allows accepting an answer written by another user")
    void requireNotOwnAnswerAllowsDifferentAuthor() {
        final PostAnswerEntity answer = new PostAnswerEntity();
        answer.setAuthorUserId(OTHER);

        assertThatCode(() -> AnswerGuards.requireNotOwnAnswer(answer, user(AUTHOR)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("requireNotOwnAnswer rejects accepting own answer with 422 Unprocessable Content")
    void requireNotOwnAnswerRejectsOwnAnswerWith422() {
        final PostAnswerEntity answer = new PostAnswerEntity();
        answer.setAuthorUserId(AUTHOR);

        assertThatThrownBy(() -> AnswerGuards.requireNotOwnAnswer(answer, user(AUTHOR)))
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
                    assertThat(e.getType()).isEqualTo(ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes.SELF_ACCEPTANCE);
                    assertThat(e.getCode()).isEqualTo(ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorCode.COMMUNITY_SELF_ACCEPTANCE);
                });
    }

    @Test
    @DisplayName("requireNotOwnAnswer does not trigger when user ID is null")
    void requireNotOwnAnswerAllowsNullUserId() {
        final PostAnswerEntity answer = new PostAnswerEntity();
        answer.setAuthorUserId(AUTHOR);

        assertThatCode(() -> AnswerGuards.requireNotOwnAnswer(answer, user(null)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("requireForumNotArchived fails only when the locking query reports an archived forum")
    void requireForumNotArchived() {
        final PostJpaRepository posts = mock(PostJpaRepository.class);
        final UUID archived = UUID.randomUUID();
        final UUID active = UUID.randomUUID();
        final UUID unknown = UUID.randomUUID();
        when(posts.lockForumArchived(archived)).thenReturn(Optional.of(true));
        when(posts.lockForumArchived(active)).thenReturn(Optional.of(false));
        when(posts.lockForumArchived(unknown)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> AnswerGuards.requireForumNotArchived(posts, archived))
                .satisfies(t -> assertStatus(t, HttpStatus.CONFLICT));
        assertThatCode(() -> AnswerGuards.requireForumNotArchived(posts, active)).doesNotThrowAnyException();
        assertThatCode(() -> AnswerGuards.requireForumNotArchived(posts, unknown)).doesNotThrowAnyException();
    }
}
