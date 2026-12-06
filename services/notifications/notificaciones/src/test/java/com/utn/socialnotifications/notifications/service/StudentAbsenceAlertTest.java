package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;

/** STUDENT_ABSENCE_ALERT reaches only the student and carries the link to the course. */
class StudentAbsenceAlertTest {

    private static final UUID STUDENT = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID COHORT = UUID.fromString("c7d8e9f0-4444-4a1b-8c2d-000000000030");
    private static final UUID ADMIN = UUID.fromString("11111111-2222-4333-8444-555555555555");

    private static Map<String, Object> payload() {
        return Map.of(
                "student_id", STUDENT.toString(),
                "course_cohort_id", COHORT.toString(),
                "course_name", "Programación III",
                "absences", 10,
                "threshold_type", "COUNT",
                "threshold_value", 10,
                "target_url", "/courses/" + COHORT);
    }

    @Test
    void onlyTheStudentIsNotified() {
        NotificationRecipientResolver resolver =
                new NotificationRecipientResolver(Organizations.acceptingDirectory());

        assertEquals(RecipientPolicy.STUDENT, RecipientPolicy.forEventType("STUDENT_ABSENCE_ALERT"));
        assertEquals(List.of(STUDENT),
                resolver.resolve(EventEnvelope.create("STUDENT_ABSENCE_ALERT", "tema-02-cursos-matricula", Organizations.ORG_A, payload())));
    }

    @Test
    void theBellRowOpensTheCourse() {
        UserNotificationRepository repository = mock(UserNotificationRepository.class);
        ObjectMapper mapper = new ObjectMapper();
        InAppChannel channel = new InAppChannel(repository, mock(UserNotificationService.class), mapper);
        Notification source = Notification.from(
                EventEnvelope.create("STUDENT_ABSENCE_ALERT", "tema-02-cursos-matricula", Organizations.ORG_A, payload()),
                STUDENT, Organizations.ORG_A, mapper);

        channel.send(source);

        ArgumentCaptor<UserNotification> captor = ArgumentCaptor.forClass(UserNotification.class);
        verify(repository).save(captor.capture());
        assertEquals("/courses/" + COHORT, captor.getValue().getTargetUrl());
        assertEquals(STUDENT, captor.getValue().getUserId());
    }

    @Test
    void seedMigrationCreatesTheTriggerAndTheApprovedTemplate() {
        String sql = read("db/migration/V76__seed_student_absence_alert.sql");

        assertTrue(sql.contains("'STUDENT_ABSENCE_ALERT', 'Alerta de faltas'"));
        assertTrue(sql.contains("'TPL_STUDENT_ABSENCE_ALERT', 1, 'STUDENT_ABSENCE_ALERT'"));
        assertTrue(sql.contains("'APROBADA'"));
        assertTrue(sql.contains("Estás en alerta por faltas"));
        assertTrue(sql.contains("{{course_name}}"));
        assertTrue(sql.contains("'[\"course_name\"]'"));
        assertFalse(sql.contains("límite"));
    }

    private static String read(final String migration) {
        try {
            return new ClassPathResource(migration).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read " + migration, exception);
        }
    }
}
