package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.integration.users.AuthorSummary;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAuthorResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostDetailResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.ThreadAnswerResponse;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PostThreadAuthorServiceTest {

    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ASKER = UUID.randomUUID();
    private static final UUID POST_COMMENTER = UUID.randomUUID();
    private static final UUID FIRST_ANSWERER = UUID.randomUUID();
    private static final UUID SECOND_ANSWERER = UUID.randomUUID();
    private static final UUID ANSWER_COMMENTER = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-17T12:00:00Z");

    private UserDisplayNames displayNames;
    private PostThreadAuthorService service;

    @BeforeEach
    void setUp() {
        displayNames = mock(UserDisplayNames.class);
        service = new PostThreadAuthorService(displayNames);
        when(displayNames.resolve(anyCollection())).thenAnswer(call -> {
            final Collection<UUID> ids = call.getArgument(0);
            return ids.stream().distinct().collect(Collectors.toMap(Function.identity(),
                    id -> new AuthorSummary("Nombre " + id, "https://garage.test/avatars/" + id)));
        });
    }

    @Test
    void namesThePostItsCommentsItsAnswersAndTheirCommentsWithOneCall() {
        final PostDetailResponse thread = thread();

        final PostDetailResponse named = service.withAuthorNames(thread);

        verify(displayNames, times(1)).resolve(argThat(ids -> new HashSet<>(ids).equals(
                Set.of(ASKER, POST_COMMENTER, FIRST_ANSWERER, SECOND_ANSWERER, ANSWER_COMMENTER))));
        assertThat(named.author()).isEqualTo(
                new PostAuthorResponse(ASKER, "Nombre " + ASKER, "https://garage.test/avatars/" + ASKER));
        assertThat(named.comments().get(0).author().displayName()).isEqualTo("Nombre " + POST_COMMENTER);
        assertThat(named.answers()).extracting(answer -> answer.author().displayName())
                .containsExactly("Nombre " + FIRST_ANSWERER, "Nombre " + SECOND_ANSWERER);
        assertThat(named.answers().get(0).answer().comments()).extracting(comment -> comment.author().displayName())
                .containsExactly("Nombre " + ANSWER_COMMENTER, "Nombre " + ASKER);
    }

    @Test
    void namingChangesNothingButTheAuthors() {
        final PostDetailResponse thread = thread();

        final PostDetailResponse named = service.withAuthorNames(thread);

        assertThat(named).usingRecursiveComparison()
                .ignoringFieldsMatchingRegexes(".*author\\.(displayName|avatarUrl)")
                .isEqualTo(thread);
        assertThat(named.answers().get(0).answer().authorUserId()).isEqualTo(FIRST_ANSWERER);
        assertThat(named.answers().get(0).answer().comments().get(1).authorUserId()).isEqualTo(ASKER);
    }

    @Test
    void aThreadWithoutAnswersOrCommentsResolvesOnlyItsAuthor() {
        final PostDetailResponse thread = detail(List.of(), List.of());

        assertThat(service.withAuthorNames(thread).author().displayName()).isEqualTo("Nombre " + ASKER);
        verify(displayNames).resolve(List.of(ASKER));
    }

    @Test
    void resolvesAuthorForSingleAnswer() {
        final UUID answerId = UUID.randomUUID();
        final PostAnswerResponse ans = answer(answerId, FIRST_ANSWERER, List.of());

        final ThreadAnswerResponse response = service.withAuthorName(ans);

        assertThat(response).isNotNull();
        assertThat(response.answer()).isEqualTo(ans);
        assertThat(response.author()).isEqualTo(
                new PostAuthorResponse(FIRST_ANSWERER, "Nombre " + FIRST_ANSWERER, "https://garage.test/avatars/" + FIRST_ANSWERER));
        verify(displayNames).resolve(List.of(FIRST_ANSWERER));
    }

    private static PostDetailResponse thread() {
        final UUID firstAnswer = UUID.randomUUID();
        final List<PostCommentResponse> answerComments = List.of(
                comment(firstAnswer, ANSWER_COMMENTER, "Probaste con Optional?"),
                comment(firstAnswer, ASKER, "Gracias, funcionó"));
        return detail(List.of(comment(null, POST_COMMENTER, "Qué versión de Java?")), List.of(
                ThreadAnswerResponse.of(answer(firstAnswer, FIRST_ANSWERER, answerComments)),
                ThreadAnswerResponse.of(answer(UUID.randomUUID(), SECOND_ANSWERER, List.of()))));
    }

    private static PostDetailResponse detail(final List<PostCommentResponse> comments,
            final List<ThreadAnswerResponse> answers) {
        return new PostDetailResponse(POST_ID, UUID.randomUUID(), UUID.randomUUID(), ASKER,
                new PostAuthorResponse(ASKER), "QUESTION", null, "NullPointerException", "Detalle", "OPEN", null, null,
                3, 4, 1, 0, answers.size(), 10, false, false, false, NOW, NOW, List.of(), List.of(),
                comments, answers, 0, 50, answers.size(), 1, List.of(), null, false);
    }

    private static PostAnswerResponse answer(final UUID id, final UUID author,
            final List<PostCommentResponse> comments) {
        return new PostAnswerResponse(id, POST_ID, author, "Usá Objects.requireNonNull", 2, 2, 0, 0,
                false, false, false, false, NOW, NOW, comments, null);
    }

    private static PostCommentResponse comment(final UUID answerId, final UUID author, final String text) {
        return new PostCommentResponse(UUID.randomUUID(), UUID.randomUUID(), POST_ID, answerId, author,
                new PostAuthorResponse(author), text, false, false, NOW, null);
    }
}
