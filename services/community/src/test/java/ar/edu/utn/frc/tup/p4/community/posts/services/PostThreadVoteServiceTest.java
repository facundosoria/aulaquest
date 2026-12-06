package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.posts.entities.AnswerVoteEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostVoteEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.AnswerVoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostVoteJpaRepository;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PostThreadVoteServiceTest {

    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID_1 = UUID.randomUUID();
    private static final UUID ANSWER_ID_2 = UUID.randomUUID();

    private PostVoteJpaRepository postVoteJpaRepository;
    private AnswerVoteJpaRepository answerVoteJpaRepository;
    private PostThreadVoteService service;

    @BeforeEach
    void setUp() {
        postVoteJpaRepository = mock(PostVoteJpaRepository.class);
        answerVoteJpaRepository = mock(AnswerVoteJpaRepository.class);
        service = new PostThreadVoteService(postVoteJpaRepository, answerVoteJpaRepository);
    }

    @Test
    @DisplayName("getPostVote returns 0 immediately when userId is null")
    void getPostVote_whenUserIsNull_returnsZeroImmediately() {
        final int vote = service.getPostVote(POST_ID, null);

        assertThat(vote).isEqualTo(0);
        verifyNoInteractions(postVoteJpaRepository);
    }

    @Test
    @DisplayName("getPostVote returns 1 when user voted up")
    void getPostVote_whenUserVotedUp_returnsPositiveOne() {
        final PostVoteEntity entity = new PostVoteEntity(POST_ID, USER_ID, (short) 1, Instant.now());
        when(postVoteJpaRepository.findByPostIdAndUserId(POST_ID, USER_ID)).thenReturn(Optional.of(entity));

        final int vote = service.getPostVote(POST_ID, USER_ID);

        assertThat(vote).isEqualTo(1);
    }

    @Test
    @DisplayName("getPostVote returns -1 when user voted down")
    void getPostVote_whenUserVotedDown_returnsNegativeOne() {
        final PostVoteEntity entity = new PostVoteEntity(POST_ID, USER_ID, (short) -1, Instant.now());
        when(postVoteJpaRepository.findByPostIdAndUserId(POST_ID, USER_ID)).thenReturn(Optional.of(entity));

        final int vote = service.getPostVote(POST_ID, USER_ID);

        assertThat(vote).isEqualTo(-1);
    }

    @Test
    @DisplayName("getPostVote returns 0 when no vote is present in repository")
    void getPostVote_whenNoVotePresent_returnsZero() {
        when(postVoteJpaRepository.findByPostIdAndUserId(POST_ID, USER_ID)).thenReturn(Optional.empty());

        final int vote = service.getPostVote(POST_ID, USER_ID);

        assertThat(vote).isEqualTo(0);
    }

    @Test
    @DisplayName("getAnswerVotes returns empty map when userId is null or answerIds is empty or null")
    void getAnswerVotes_whenIdsEmptyOrUserNull_returnsEmptyMap() {
        assertThat(service.getAnswerVotes(null, List.of(ANSWER_ID_1))).isEmpty();
        assertThat(service.getAnswerVotes(USER_ID, null)).isEmpty();
        assertThat(service.getAnswerVotes(USER_ID, Collections.emptyList())).isEmpty();
        verifyNoInteractions(answerVoteJpaRepository);
    }

    @Test
    @DisplayName("getAnswerVotes resolves duplicate answers silently by keeping the first element")
    void getAnswerVotes_whenDuplicateAnswersReturned_resolvesSilently() {
        final AnswerVoteEntity vote1 = new AnswerVoteEntity(ANSWER_ID_1, USER_ID, (short) 1, Instant.now());
        final AnswerVoteEntity vote2 = new AnswerVoteEntity(ANSWER_ID_1, USER_ID, (short) -1, Instant.now());
        when(answerVoteJpaRepository.findByUserIdAndAnswerIdIn(USER_ID, List.of(ANSWER_ID_1)))
                .thenReturn(List.of(vote1, vote2));

        final Map<UUID, Integer> result = service.getAnswerVotes(USER_ID, List.of(ANSWER_ID_1));

        assertThat(result).hasSize(1);
        assertThat(result.get(ANSWER_ID_1)).isEqualTo(1);
    }

    @Test
    @DisplayName("getAnswerVotes returns active votes across multiple answers")
    void getAnswerVotes_withMultipleAnswers_returnsMapWithVotes() {
        final AnswerVoteEntity vote1 = new AnswerVoteEntity(ANSWER_ID_1, USER_ID, (short) 1, Instant.now());
        final AnswerVoteEntity vote2 = new AnswerVoteEntity(ANSWER_ID_2, USER_ID, (short) -1, Instant.now());
        when(answerVoteJpaRepository.findByUserIdAndAnswerIdIn(USER_ID, List.of(ANSWER_ID_1, ANSWER_ID_2)))
                .thenReturn(List.of(vote1, vote2));

        final Map<UUID, Integer> result = service.getAnswerVotes(USER_ID, List.of(ANSWER_ID_1, ANSWER_ID_2));

        assertThat(result)
                .containsEntry(ANSWER_ID_1, 1)
                .containsEntry(ANSWER_ID_2, -1);
    }
}
