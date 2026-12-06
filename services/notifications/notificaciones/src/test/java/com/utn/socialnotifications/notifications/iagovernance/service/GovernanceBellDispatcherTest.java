package com.utn.socialnotifications.notifications.iagovernance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceRecipientType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class GovernanceBellDispatcherTest {

    private static final Instant NOW = Instant.parse("2026-10-08T12:00:00Z");

    private final InAppChannel inApp = mock(InAppChannel.class);
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void missing_calibration_warning_uses_fallback_copy_and_metadata() throws Exception {
        IaGovernanceAlert alert = IaGovernanceAlert.forMissingCalibration(UUID.randomUUID(),
                GovernanceRecipientType.DOCENTE, UUID.randomUUID(), GovernanceSeverity.ADVERTENCIA, NOW).inOrganization(Organizations.ORG_A);
        GovernanceBellDispatcher dispatcher = new GovernanceBellDispatcher(inApp, mapper, null);

        dispatcher.dispatch(alert);

        Notification notification = capturedNotification();
        assertThat(notification.getId()).isEqualTo(alert.getId());
        assertThat(notification.getRecipientId()).isEqualTo(alert.getRecipientId());
        assertThat(notification.getTitle()).isEqualTo("Curso próximo a iniciar sin calibración de IA");
        assertThat(notification.getBody()).contains("próximos días");
        @SuppressWarnings("unchecked")
        Map<String, Object> metadata = mapper.readValue(notification.getMetadata(), Map.class);
        assertThat(metadata).containsEntry("target_url", alert.getTargetUrl())
                .containsEntry("course_id", alert.getCourseId().toString())
                .containsEntry("severity", "ADVERTENCIA");
    }

    @Test
    void critical_missing_calibration_uses_urgent_copy() {
        IaGovernanceAlert alert = IaGovernanceAlert.forMissingCalibration(UUID.randomUUID(),
                GovernanceRecipientType.ADMIN, UUID.randomUUID(), GovernanceSeverity.CRITICA, NOW).inOrganization(Organizations.ORG_A);
        GovernanceBellDispatcher dispatcher = new GovernanceBellDispatcher(inApp, mapper, null);

        dispatcher.dispatch(alert);

        Notification notification = capturedNotification();
        assertThat(notification.getTitle()).isEqualTo("Urgente: curso sin calibración de IA aprobada");
        assertThat(notification.getBody()).contains("menos de 48 horas");
    }

    @Test
    void deviation_uses_template_when_available() {
        NotificationTemplateEngine templates = mock(NotificationTemplateEngine.class);
        when(templates.render(eq("EVALUATOR_RECALIBRATION_OUT_OF_TOLERANCE"),
                eq(Map.of("deviation_metric", "12.5"))))
                .thenReturn(RenderedNotification.success("event", "tpl", 1, "Título catálogo", "Cuerpo catálogo"));
        IaGovernanceAlert alert = IaGovernanceAlert.forDeviation(UUID.randomUUID(),
                GovernanceRecipientType.ADMIN, UUID.randomUUID(), 12.5, NOW).inOrganization(Organizations.ORG_A);

        new GovernanceBellDispatcher(inApp, mapper, templates).dispatch(alert);

        Notification notification = capturedNotification();
        assertThat(notification.getTitle()).isEqualTo("Título catálogo");
        assertThat(notification.getBody()).isEqualTo("Cuerpo catálogo");
        assertThat(notification.getMetadata()).contains("deviation_metric");
    }

    @Test
    void deviation_falls_back_when_template_is_missing_or_incomplete() {
        NotificationTemplateEngine templates = mock(NotificationTemplateEngine.class);
        when(templates.render(any(), any())).thenReturn(RenderedNotification.notFound("event"));
        IaGovernanceAlert alert = IaGovernanceAlert.forDeviation(UUID.randomUUID(),
                GovernanceRecipientType.ADMIN, UUID.randomUUID(), 3.0, NOW).inOrganization(Organizations.ORG_A);

        new GovernanceBellDispatcher(inApp, mapper, templates).dispatch(alert);

        Notification notification = capturedNotification();
        assertThat(notification.getTitle()).isEqualTo("Desvío en la calibración de IA");
        assertThat(notification.getBody()).contains("3.0 puntos");
    }

    @Test
    void dispatch_all_swallowing_delivery_and_metadata_errors() throws Exception {
        ObjectMapper failingMapper = mock(ObjectMapper.class);
        when(failingMapper.createObjectNode()).thenReturn(mapper.createObjectNode());
        when(failingMapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("bad") { });
        doThrow(new RuntimeException("down")).when(inApp).send(any(Notification.class));
        GovernanceBellDispatcher dispatcher = new GovernanceBellDispatcher(inApp, failingMapper, null);

        assertThatCode(() -> dispatcher.dispatchAll(List.of(
                IaGovernanceAlert.forMissingCalibration(UUID.randomUUID(), GovernanceRecipientType.ADMIN,
                        UUID.randomUUID(), GovernanceSeverity.ADVERTENCIA, NOW).inOrganization(Organizations.ORG_A),
                IaGovernanceAlert.forMissingCalibration(UUID.randomUUID(), GovernanceRecipientType.ADMIN,
                        UUID.randomUUID(), GovernanceSeverity.ADVERTENCIA, NOW).inOrganization(Organizations.ORG_A))))
                .doesNotThrowAnyException();

        verify(inApp, org.mockito.Mockito.times(2)).send(any(Notification.class));
    }

    private Notification capturedNotification() {
        ArgumentCaptor<Notification> notification = ArgumentCaptor.forClass(Notification.class);
        verify(inApp).send(notification.capture());
        return notification.getValue();
    }
}
