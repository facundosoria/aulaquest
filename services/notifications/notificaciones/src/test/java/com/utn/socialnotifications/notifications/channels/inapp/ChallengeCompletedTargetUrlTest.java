package com.utn.socialnotifications.notifications.channels.inapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.text.TargetUrlNormalizer;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * A completed challenge opens the review of the attempt that just finished: the same routes the webapp
 * uses in "Mis intentos → Revisar", built from Motor's {@code CHALLENGE_COMPLETED} payload.
 */
class ChallengeCompletedTargetUrlTest {

    private static final String ATTEMPT = "55555555-5555-5555-5555-555555555555";
    private static final String CHALLENGE = "11111111-1111-1111-1111-111111111111";

    private final ObjectMapper mapper = new ObjectMapper();
    private final UserNotificationRepository repository = mock(UserNotificationRepository.class);
    private final InAppChannel channel = new InAppChannel(repository, mock(UserNotificationService.class), mapper);

    @Test
    void aPracticalChallengeOpensTheAttemptReviewOfItsChallenge() throws Exception {
        channel.send(completed("\"id_attempt\":\"" + ATTEMPT + "\",\"challenge_id\":\"" + CHALLENGE + "\","
                + "\"content_type\":\"PRACTICAL\""));

        assertThat(saved().getTargetUrl()).isEqualTo("/attempts/" + ATTEMPT + "/review?challengeId=" + CHALLENGE);
    }

    @Test
    void aTheoreticalChallengeOpensTheAnswersOfTheAttempt() throws Exception {
        channel.send(completed("\"id_attempt\":\"" + ATTEMPT + "\",\"challenge_id\":\"" + CHALLENGE + "\","
                + "\"content_type\":\"THEORETICAL\""));

        assertThat(saved().getTargetUrl()).isEqualTo("/challenges/theoretical/attempts/" + ATTEMPT + "/review");
    }

    @Test
    void withoutAnAttemptTheNotificationKeepsNoLink() throws Exception {
        channel.send(completed("\"challenge_id\":\"" + CHALLENGE + "\",\"content_type\":\"PRACTICAL\""));

        final UserNotification saved = saved();
        assertThat(saved.getTargetUrl()).isNull();
        assertThat(saved.getNotificationType()).isEqualTo("CHALLENGE_COMPLETED");
    }

    @Test
    void withoutAContentTypeTheNotificationKeepsNoLink() throws Exception {
        channel.send(completed("\"id_attempt\":\"" + ATTEMPT + "\",\"challenge_id\":\"" + CHALLENGE + "\""));

        assertThat(saved().getTargetUrl()).isNull();
    }

    @Test
    void anUnknownContentTypeKeepsNoLink() throws Exception {
        channel.send(completed("\"id_attempt\":\"" + ATTEMPT + "\",\"content_type\":\"PROJECT\""));

        assertThat(saved().getTargetUrl()).isNull();
    }

    @Test
    void idsThatAreNotUuidsNeverReachTheLink() throws Exception {
        channel.send(completed("\"id_attempt\":\"../admin\",\"challenge_id\":\"" + CHALLENGE + "\","
                + "\"content_type\":\"PRACTICAL\""));

        assertThat(saved().getTargetUrl()).isNull();
    }

    @Test
    void aPracticalChallengeWithoutItsChallengeKeepsNoLink() throws Exception {
        channel.send(completed("\"id_attempt\":\"" + ATTEMPT + "\",\"content_type\":\"practical\""));

        assertThat(saved().getTargetUrl()).isNull();
    }

    @Test
    void otherEventsDoNotGetAChallengeLink() throws Exception {
        channel.send(event("CHALLENGE_PUBLISHED", "\"id_attempt\":\"" + ATTEMPT + "\",\"challenge_id\":\""
                + CHALLENGE + "\",\"content_type\":\"PRACTICAL\""));

        assertThat(saved().getTargetUrl()).isNull();
    }

    @Test
    void anExplicitTargetUrlStillWins() throws Exception {
        channel.send(completed("\"target_url\":\"/courses/x\",\"id_attempt\":\"" + ATTEMPT + "\","
                + "\"content_type\":\"THEORETICAL\""));

        assertThat(saved().getTargetUrl()).isEqualTo("/courses/x");
    }

    @Test
    void theLinksPassTheTargetUrlNormalizer() {
        final String practical = "/attempts/" + ATTEMPT + "/review?challengeId=" + CHALLENGE;
        final String theoretical = "/challenges/theoretical/attempts/" + ATTEMPT + "/review";

        assertThat(TargetUrlNormalizer.normalize(practical)).isEqualTo(practical);
        assertThat(TargetUrlNormalizer.normalize(theoretical)).isEqualTo(theoretical);
    }

    private Notification completed(final String payloadFields) throws Exception {
        return event("CHALLENGE_COMPLETED", payloadFields);
    }

    private Notification event(final String type, final String payloadFields) throws Exception {
        final String payload = "{\"id_user\":\"44444444-4444-4444-4444-444444444444\","
                + "\"id_course\":\"22222222-2222-2222-2222-222222222222\"," + payloadFields + "}";
        final UUID organization = UUID.randomUUID();
        final EventEnvelope<Map<?, ?>> envelope = new EventEnvelope<>(UUID.randomUUID(), type, 1,
                Instant.parse("2026-10-30T12:00:00Z"), "tema-03-challenges-service", organization,
                mapper.readValue(payload, Map.class));
        return Notification.rendered(envelope, UUID.fromString("44444444-4444-4444-4444-444444444444"),
                organization, "Desafío completado",
                "Completaste un desafío. Revisá tu resultado en la plataforma.", mapper);
    }

    private UserNotification saved() {
        final ArgumentCaptor<UserNotification> captor = ArgumentCaptor.forClass(UserNotification.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }
}
