package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.configs.InvitationProperties;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The numbers an operator watches: entries per status, stuck entries and the silence of Notifications. */
@ExtendWith(MockitoExtension.class)
class InvitationMetricsTest {

    @Mock
    private StudentRosterRepository rosterRepository;

    private SimpleMeterRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        new InvitationMetrics(rosterRepository, new InvitationProperties()).bindTo(registry);
    }

    private double gauge(String name, String... tags) {
        return registry.get(name).tags(tags).gauge().value();
    }

    @Test
    void exposesTheEntriesOfEachStatusIncludingTheEmptyOnes() {
        when(rosterRepository.countAllByInvitationStatus()).thenReturn(List.of(
                new Object[] {InvitationStatus.SENT, 7L}, new Object[] {InvitationStatus.FAILED, 2L}));

        assertEquals(7, gauge("invitations.entries", "status", "SENT"));
        assertEquals(2, gauge("invitations.entries", "status", "FAILED"));
        assertEquals(0, gauge("invitations.entries", "status", "QUEUED"));
    }

    @Test
    void exposesTheEntriesStuckWaitingForTheUsersService() {
        when(rosterRepository.countStalledPending(any())).thenReturn(4L);

        assertEquals(4, gauge("invitations.pending_send.stalled"));
    }

    @Test
    void exposesHowLongAgoNotificationsLastReportedAMail() {
        when(rosterRepository.findLatestSentAt()).thenReturn(Instant.now().minus(2, ChronoUnit.HOURS));

        double age = gauge("invitations.last_delivery_result.age.seconds");

        assertTrue(age >= 7200 && age < 7300, "age was " + age);
    }

    @Test
    void reportsMinusOneWhenNotificationsNeverReportedAnything() {
        when(rosterRepository.findLatestSentAt()).thenReturn(null);

        assertEquals(-1, gauge("invitations.last_delivery_result.age.seconds"));
    }

    @Test
    void readsTheDatabaseOncePerScrapeNoMatterHowManyGaugesAreRead() {
        gauge("invitations.entries", "status", "SENT");
        gauge("invitations.entries", "status", "FAILED");
        gauge("invitations.pending_send.stalled");
        gauge("invitations.last_delivery_result.age.seconds");

        verify(rosterRepository, times(1)).countAllByInvitationStatus();
        verify(rosterRepository, times(1)).findLatestSentAt();
    }
}
