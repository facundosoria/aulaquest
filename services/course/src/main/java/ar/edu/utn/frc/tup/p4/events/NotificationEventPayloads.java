package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;
import java.util.UUID;

/** Payload contracts for events published to notifications.events. */
public interface NotificationEventPayloads {

    // Only ids travel: names live in the users service. details is Spanish copy.
    record EnrollmentRequestPending(
            @JsonProperty("docente_id")
            @JsonAlias({"recipient_id", "recipientId"})
            UUID docenteId,
            UUID courseCohortId,
            UUID enrollmentId,
            UUID requestedByStudentId,
            String details) {

        /**
         * Backward-compatible alias for recipient.
         *
         * @return docenteId
         */
        public UUID recipientId() {
            return docenteId;
        }
    }

    // The student reached the absence threshold of a cohort.
    // targetUrl is where the bell takes them.
    record StudentAbsenceAlert(
            UUID studentId,
            UUID courseCohortId,
            String courseName,
            int absences,
            String thresholdType,
            int thresholdValue,
            String targetUrl) {
    }

    // E6: asks Notifications to mail a professor; the template takes the variables.
    record EmailCohortInvitationAlert(
            String to,
            Map<String, String> variables,
            String correlationId) {
    }
}
