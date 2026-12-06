package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.configs.InvitationProperties;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.EmailCohortInvitationAlert;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortInvitationRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tells the professors of a cohort that students invited days ago still have
 * not finished. One mail per professor and cohort, with how many students and
 * a link to the panel, so a hundred stalled students are one alert and not a
 * hundred. The entries are claimed in the database before anybody is mailed:
 * the alert goes out once even with several instances, and an entry is never
 * marked alerted unless someone could actually be told.
 */
@Service
public class InvitationAlertService {

    /** Records what stops an alert from going out. */
    private static final Logger LOG = LoggerFactory.getLogger(InvitationAlertService.class);

    /** Roster persistence access. */
    private final StudentRosterRepository rosterRepository;

    /** Course Cohort persistence access. */
    private final CourseCohortRepository cohortRepository;

    /** Finds the professors to alert and their email. */
    private final CohortProfessorEmails professorEmails;

    /** Carries each alert to the after-commit dispatcher. */
    private final ApplicationEventPublisher events;

    /** Link to the panel. */
    private final InvitationProperties properties;

    /**
     * Creates the alert service.
     * @param rosters roster persistence access
     * @param cohorts Course Cohort persistence access
     * @param emails finds the professors to alert and their email
     * @param applicationEvents Spring application event publisher
     * @param invitationProperties invitation settings
     */
    public InvitationAlertService(StudentRosterRepository rosters, CourseCohortRepository cohorts,
                                  CohortProfessorEmails emails, ApplicationEventPublisher applicationEvents,
                                  InvitationProperties invitationProperties) {
        this.rosterRepository = rosters;
        this.cohortRepository = cohorts;
        this.professorEmails = emails;
        this.events = applicationEvents;
        this.properties = invitationProperties;
    }

    /**
     * Alerts the professors of every cohort with students who did not finish.
     * @param now moment the job runs
     * @return number of alerts handed to the dispatcher
     */
    @Transactional
    public int alertUnfinished(Instant now) {
        if (properties.getPanelUrl() == null || properties.getPanelUrl().isBlank()) {
            LOG.warn("Invitation alerts skipped: app.invitations.panel-url is not configured");
            return 0;
        }
        Instant moment = now.truncatedTo(ChronoUnit.MICROS);
        int alerts = 0;
        for (UUID cohortId : rosterRepository.findCohortIdsWithUnalertedEntries(InvitationPanelService.WAITING)) {
            alerts += alertCohort(cohortId, moment);
        }
        return alerts;
    }

    private int alertCohort(UUID cohortId, Instant moment) {
        CourseCohort cohort = cohortRepository.findById(cohortId).orElse(null);
        if (cohort == null || cohort.getStatus() != CohortStatus.ACTIVE) {
            return 0;
        }
        Instant threshold = moment.minus(CohortInvitationRules.from(cohort.getSettings()).registrationAlertDelay());
        List<StudentRoster> unfinished = rosterRepository.findUnalerted(
                cohortId, InvitationPanelService.WAITING, threshold);
        if (unfinished.isEmpty()) {
            return 0;
        }
        Map<UUID, String> recipients = professorEmails.of(cohortId);
        if (recipients.isEmpty()) {
            LOG.warn("Cohort {} has {} unfinished invitations but no professor could be mailed; "
                    + "they will be tried again", cohortId, unfinished.size());
            return 0;
        }
        // Antes de reclamar: el update limpia el contexto.
        String courseName = InvitationRequests.courseName(cohort);
        int claimed = rosterRepository.claimForAlert(unfinished.stream().map(StudentRoster::getId).toList(), moment);
        if (claimed == 0) {
            return 0;
        }
        Map<String, String> variables = new LinkedHashMap<>();
        variables.put("materia", courseName);
        variables.put("cantidad", String.valueOf(claimed));
        variables.put("enlace_panel", properties.getPanelUrl().replace("{courseCohortId}", cohortId.toString()));
        recipients.forEach((professorId, email) -> events.publishEvent(new InvitationAlert(professorId,
                new EmailCohortInvitationAlert(email, variables, cohortId.toString()))));
        return recipients.size();
    }
}
