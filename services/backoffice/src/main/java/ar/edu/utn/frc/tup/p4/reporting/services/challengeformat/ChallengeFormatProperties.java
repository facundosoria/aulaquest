package ar.edu.utn.frc.tup.p4.reporting.services.challengeformat;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Cutover of the T03 challenge events to the contratos-kafka v8 wire format
 * (ingestion.challenge prefix). Empty by default: every event is read as v8.
 * When set, the events dated before it may still be read under their old names.
 */
@Getter
@Setter
@NoArgsConstructor
@Component
@ConfigurationProperties(prefix = "ingestion.challenge")
public class ChallengeFormatProperties {

    /** Instant the Engine starts publishing v8; null when unset. */
    private Instant v8Cutover;

    /**
     * Whether an event has to be read under the old field names too.
     *
     * @param occurredAt the envelope timestamp of the event, may be null
     * @return true only when a cutover is set and the event is dated before it
     */
    public boolean isLegacy(Instant occurredAt) {
        return v8Cutover != null && occurredAt != null && occurredAt.isBefore(v8Cutover);
    }
}
