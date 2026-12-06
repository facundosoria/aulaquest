package ar.edu.utn.frc.tup.p4.community.smoke;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeClosureService;
import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer.ChallengeEventsConsumer;
import ar.edu.utn.frc.tup.p4.community.posts.services.ChallengeResolutionValidator;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Smoke test validating Spring context wiring for challenge resolution closure, release,
 * publication validation, and visibility components, as well as authentication enforcement
 * on all resolution-bearing endpoints (HU-C7.2-T4).
 */
class ChallengeResolutionSmokeIT extends AbstractIntegrationTest {

    @Autowired
    private ChallengeEventsConsumer challengeEventsConsumer;

    @Autowired
    private ChallengeClosureService challengeClosureService;

    @Autowired
    private ChallengeReleaseService challengeReleaseService;

    @Autowired
    private ChallengeResolutionValidator challengeResolutionValidator;

    @Autowired
    private PostVisibilityService postVisibilityService;

    @Test
    @DisplayName("Smoke: Beans de cierre, liberacion, validacion y visibilidad de resoluciones estan inicializados")
    void resolutionVisibilityComponentsAreWired() {
        assertThat(challengeEventsConsumer).isNotNull();
        assertThat(challengeClosureService).isNotNull();
        assertThat(challengeReleaseService).isNotNull();
        assertThat(challengeResolutionValidator).isNotNull();
        assertThat(postVisibilityService).isNotNull();
    }

    @Test
    @DisplayName("Smoke: Peticiones anonimas a publicacion, feed, hilo y descarga de resoluciones responden 401 Unauthorized")
    void anonymousRequestsToResolutionEndpointsAreRejectedWith401() throws Exception {
        final UUID id = UUID.randomUUID();

        mvc.perform(post("/api/community/forums/{forumId}/posts", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Res\",\"content_markdown\":\"Body\",\"post_type\":\"CHALLENGE_RESOLUTION\"}"))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/community/cohorts/{cohortId}/posts", id).param("tab", "resolutions"))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/community/posts/{postId}", id))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/community/attachments/{attachmentId}/download-url", id))
                .andExpect(status().isUnauthorized());
    }
}
