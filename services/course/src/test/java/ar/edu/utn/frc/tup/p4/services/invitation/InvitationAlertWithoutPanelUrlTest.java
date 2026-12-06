package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.configs.InvitationProperties;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verifyNoInteractions;

/** Without the link to the panel the alert cannot say where to look, so it is not sent. */
@ExtendWith(MockitoExtension.class)
class InvitationAlertWithoutPanelUrlTest {

    @Mock
    private StudentRosterRepository rosterRepository;

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private CohortProfessorEmails professorEmails;

    @Mock
    private ApplicationEventPublisher events;

    private InvitationAlertService service(String panelUrl) {
        InvitationProperties properties = new InvitationProperties();
        properties.setPanelUrl(panelUrl);
        return new InvitationAlertService(
                rosterRepository, cohortRepository, professorEmails, events, properties);
    }

    @Test
    void doesNothingAndClaimsNothingWhenThePanelUrlIsNotConfigured() {
        assertEquals(0, service("").alertUnfinished(Instant.now()));
        assertEquals(0, service(null).alertUnfinished(Instant.now()));
        assertEquals(0, service("   ").alertUnfinished(Instant.now()));

        verifyNoInteractions(rosterRepository, cohortRepository, professorEmails, events);
    }
}
