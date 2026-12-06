package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.configs.InvitationProperties;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;

/**
 * What an operator needs to know about the invitations without opening the
 * database: how many entries are in each status, how many are stuck waiting
 * for the users service, and how long ago Notifications last reported a mail.
 * A stuck entry or a silent Notifications is the sign something is down, so
 * these are the numbers to alert on. The counters are read from the database
 * at most once every half minute, however often they are scraped.
 */
@Component
public final class InvitationMetrics implements MeterBinder {

    /** Seconds the last reading is reused before the database is asked again. */
    private static final Duration REFRESH_EVERY = Duration.ofSeconds(30);

    /** Roster persistence access. */
    private final StudentRosterRepository rosterRepository;

    /** Waiting time before an entry counts as stuck. */
    private final InvitationProperties properties;

    /** Last reading of the counters. */
    private volatile Reading reading = new Reading(Instant.MIN, new EnumMap<>(InvitationStatus.class), 0, null);

    /**
     * Creates the metrics.
     * @param rosters roster persistence access
     * @param invitationProperties invitation settings
     */
    public InvitationMetrics(StudentRosterRepository rosters, InvitationProperties invitationProperties) {
        this.rosterRepository = rosters;
        this.properties = invitationProperties;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        for (InvitationStatus status : InvitationStatus.values()) {
            Gauge.builder("invitations.entries", this, metrics -> metrics.read().byStatus().getOrDefault(status, 0L))
                    .description("Roster entries per invitation status")
                    .tag("status", status.name())
                    .register(registry);
        }
        Gauge.builder("invitations.pending_send.stalled", this, metrics -> metrics.read().stalled())
                .description("Entries still waiting for the users service after the retry time")
                .register(registry);
        Gauge.builder("invitations.last_delivery_result.age.seconds", this, InvitationMetrics::lastResultAge)
                .description("Seconds since Notifications last reported a mail as sent; -1 when never")
                .register(registry);
    }

    private double lastResultAge() {
        Instant latest = read().latestSentAt();
        return latest == null ? -1 : Duration.between(latest, Instant.now()).toSeconds();
    }

    private Reading read() {
        Reading current = reading;
        if (Duration.between(current.takenAt(), Instant.now()).compareTo(REFRESH_EVERY) < 0) {
            return current;
        }
        Map<InvitationStatus, Long> counts = new EnumMap<>(InvitationStatus.class);
        for (Object[] row : rosterRepository.countAllByInvitationStatus()) {
            counts.put((InvitationStatus) row[0], (Long) row[1]);
        }
        Instant threshold = Instant.now().minus(Duration.ofMinutes(properties.getRetryAfterMinutes()));
        reading = new Reading(Instant.now(), counts, rosterRepository.countStalledPending(threshold),
                rosterRepository.findLatestSentAt());
        return reading;
    }

    /**
     * One reading of the counters.
     * @param takenAt when it was read
     * @param byStatus entries per status
     * @param stalled entries stuck waiting for the users service
     * @param latestSentAt last mail reported as sent, null if none
     */
    private record Reading(Instant takenAt, Map<InvitationStatus, Long> byStatus, long stalled, Instant latestSentAt) {
    }
}
