package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.EmailCohortInvitationAlert;

import java.util.UUID;

/**
 * One alert to one professor, on its way to the after-commit dispatcher.
 * @param professorId professor the mail is for, which keys the message
 * @param mail mail request Notifications turns into the alert
 */
public record InvitationAlert(UUID professorId, EmailCohortInvitationAlert mail) {
}
