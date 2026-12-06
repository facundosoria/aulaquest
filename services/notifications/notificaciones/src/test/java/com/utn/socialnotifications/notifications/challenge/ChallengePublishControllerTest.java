package com.utn.socialnotifications.notifications.challenge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.mock.desafios.dto.PublishChallengeMockRequest;
import com.utn.socialnotifications.mock.desafios.dto.PublishChallengeMockResponse;
import com.utn.socialnotifications.notifications.dto.ChallengeNotificationPreview;
import com.utn.socialnotifications.notifications.dto.ChallengePublishedPayload;
import com.utn.socialnotifications.notifications.service.ChallengePublishNotificationService;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ChallengePublishControllerTest {

    private ChallengePublishNotificationService service;
    private CommissionDocenteGuard guard;
    private ChallengePublishController controller;

    private final UUID docenteId = UUID.randomUUID();
    private final UUID comisionId = UUID.randomUUID();
    private final UUID desafioId = UUID.randomUUID();
    private final UUID student1 = UUID.randomUUID();
    private final UUID student2 = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = mock(ChallengePublishNotificationService.class);
        guard = mock(CommissionDocenteGuard.class);
        controller = new ChallengePublishController(service, guard);
    }

    @Test
    @DisplayName("Preview returns composed notification preview when caller is the titular docente")
    void previewComposesNotification() {
        GatewayPrincipal principal = new GatewayPrincipal("user", docenteId.toString());
        PublishChallengeMockRequest request = new PublishChallengeMockRequest(
                docenteId, comisionId, "Desafío Test", Instant.now().plusSeconds(3600),
                "Mensaje docente", List.of(student1, student2));

        ChallengeNotificationPreview expectedPreview = new ChallengeNotificationPreview(
                "Título Notif", "Cuerpo Notif", "http://deep.link", 1, 300);
        when(service.compose(any(ChallengePublishedPayload.class))).thenReturn(expectedPreview);

        ChallengeNotificationPreview preview = controller.preview(desafioId, request, principal);

        assertNotNull(preview);
        assertEquals(expectedPreview, preview);
        verify(guard).requireTitular(comisionId, docenteId);
    }

    @Test
    @DisplayName("Publish processes notification envelope and returns response with student count")
    void publishFansOutNotification() {
        GatewayPrincipal principal = new GatewayPrincipal("user", docenteId.toString());
        PublishChallengeMockRequest request = new PublishChallengeMockRequest(
                docenteId, comisionId, "Desafío Test", Instant.now().plusSeconds(3600),
                "Mensaje docente", List.of(student1, student2));

        PublishChallengeMockResponse response = controller.publish(desafioId, request, principal, Organizations.ORG_A);

        assertNotNull(response);
        assertNotNull(response.eventId());
        assertEquals(2, response.notifiedCount());
        verify(guard).requireTitular(comisionId, docenteId);
        verify(service).process(any(), any());
    }

    @Test
    @DisplayName("Preview throws ApiException when principal does not match docente in request")
    void previewMismatchedPrincipalThrows() {
        GatewayPrincipal principal = new GatewayPrincipal("user", UUID.randomUUID().toString());
        PublishChallengeMockRequest request = new PublishChallengeMockRequest(
                docenteId, comisionId, "Desafío Test", Instant.now().plusSeconds(3600),
                null, List.of(student1));

        assertThrows(ApiException.class, () -> controller.preview(desafioId, request, principal));
    }

    @Test
    @DisplayName("Publish throws ApiException when principal is null")
    void publishNullPrincipalThrows() {
        PublishChallengeMockRequest request = new PublishChallengeMockRequest(
                docenteId, comisionId, "Desafío Test", Instant.now().plusSeconds(3600),
                null, List.of(student1));

        assertThrows(ApiException.class, () -> controller.publish(desafioId, request, null, Organizations.ORG_A));
    }
}
