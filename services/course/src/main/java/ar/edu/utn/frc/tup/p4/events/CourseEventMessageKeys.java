package ar.edu.utn.frc.tup.p4.events;

import java.util.UUID;

/** Message-key policy for the courses.events topic. */
public final class CourseEventMessageKeys {

    private CourseEventMessageKeys() {
    }

    /**
     * Builds the message key used to preserve event order for one cohort.
     *
     * @param courseCohortId cohort identifier
     * @return cohort identifier represented as a Kafka message key
     */
    public static String forCohort(UUID courseCohortId) {
        return courseCohortId.toString();
    }

    /**
     * Builds the message key used to preserve event order for one enrollment.
     *
     * @param enrollmentId enrollment identifier
     * @return enrollment identifier represented as a Kafka message key
     */
    public static String forEnrollment(UUID enrollmentId) {
        return enrollmentId.toString();
    }

    /**
     * Builds the message key of a notification: the recipient, as the
     * notifications.events contract asks.
     *
     * @param recipientId user that receives the notification
     * @return recipient identifier represented as a Kafka message key
     */
    public static String forRecipient(UUID recipientId) {
        return recipientId.toString();
    }
}
