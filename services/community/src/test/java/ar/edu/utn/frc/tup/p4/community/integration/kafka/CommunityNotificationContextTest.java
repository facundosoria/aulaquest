package ar.edu.utn.frc.tup.p4.community.integration.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Verifies which thread context travels in a notice and the routes it points to. */
class CommunityNotificationContextTest {

    private static final UUID COHORT_ID = UUID.fromString("7d2c5e1a-9b3f-4c8d-a1e2-3f4b5c6d7e8f");
    private static final UUID POST_ID = UUID.fromString("9b1d7c3e-2222-4a8b-8c1d-000000000010");
    private static final String TITLE = "Titulo ofensivo";

    private PostJpaRepository posts;
    private CommunityNotificationContext context;

    @BeforeEach
    void setUp() {
        posts = mock(PostJpaRepository.class);
        context = new CommunityNotificationContext(posts, mock(PostAnswerJpaRepository.class),
                mock(PostCommentJpaRepository.class), mock(PostAgentNoteJpaRepository.class));
    }

    private PostEntity post(final String status, final boolean deleted) {
        final PostEntity post = PostTestFactory.create(POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, deleted);
        post.setTitle(TITLE);
        post.setStatus(status);
        when(posts.findById(POST_ID)).thenReturn(Optional.of(post));
        return post;
    }

    private static Map<String, Object> payload() {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("post_id", POST_ID);
        payload.put("post_title", TITLE);
        return payload;
    }

    @Test
    @DisplayName("un post oculto no viaja con su titulo ni su id y el link cae a la cohorte")
    void hiddenPostTitleIsNotInThePayload() {
        post("HIDDEN", false);
        final Map<String, Object> payload = payload();

        context.enrich(COHORT_ID, payload);

        assertThat(payload).doesNotContainKeys("post_title", "post_id");
        assertThat(payload).containsEntry("link", CommunityNotificationContext.cohortLink(COHORT_ID));
    }

    @Test
    @DisplayName("un post borrado no viaja con su titulo ni su id y el link cae a la cohorte")
    void deletedPostTitleIsNotInThePayload() {
        post("OPEN", true);
        final Map<String, Object> payload = payload();

        context.enrich(COHORT_ID, payload);

        assertThat(payload).doesNotContainKeys("post_title", "post_id");
        assertThat(payload).containsEntry("link", CommunityNotificationContext.cohortLink(COHORT_ID));
    }

    @Test
    @DisplayName("un post disponible viaja con su titulo, su id y su link")
    void availablePostKeepsTitleAndLink() {
        post("OPEN", false);
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("post_id", POST_ID);

        context.enrich(COHORT_ID, payload);

        assertThat(payload).containsEntry("post_title", TITLE).containsEntry("post_id", POST_ID)
                .containsEntry("link", "/courses/" + COHORT_ID + "/community/posts/" + POST_ID);
    }

    @Test
    @DisplayName("las rutas se arman en un solo lugar")
    void routesAreBuiltInOnePlace() {
        assertThat(CommunityNotificationContext.cohortLink(COHORT_ID)).isEqualTo("/courses/" + COHORT_ID + "/community");
        assertThat(CommunityNotificationContext.postLink(COHORT_ID, POST_ID))
                .isEqualTo("/courses/" + COHORT_ID + "/community/posts/" + POST_ID);
        assertThat(CommunityNotificationContext.moderationLink(COHORT_ID))
                .isEqualTo("/courses/" + COHORT_ID + "/community/moderation");
    }
}
