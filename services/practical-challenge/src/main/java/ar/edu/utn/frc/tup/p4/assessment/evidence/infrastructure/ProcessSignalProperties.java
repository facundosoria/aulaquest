package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings of the writing-process signals. They are heuristics that have not been calibrated against real
 * attempts, so every one of them is off until a team turns it on.
 *
 * @param linear many characters added and almost none removed
 * @param firstRun a large body of code whose first run succeeds
 * @param returnBurst a writing burst, with no paste, right after a long absence
 */
@ConfigurationProperties(prefix = "app.assessment.evidence.process")
@SuppressWarnings("PMD.CommentSize")
public record ProcessSignalProperties(
        @DefaultValue Linear linear,
        @DefaultValue FirstRun firstRun,
        @DefaultValue ReturnBurst returnBurst) {

    /** Smallest accepted count. */
    private static final int FLOOR = 1;

    /**
     * Linear authorship.
     *
     * @param enabled whether the signal is evaluated
     * @param minAddedChars characters the attempt must add before the signal can apply
     * @param maxRemovalRatio highest removed-to-added ratio that still counts as "almost none removed"
     */
    public record Linear(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("2000") int minAddedChars,
            @DefaultValue("0.05") double maxRemovalRatio) {

        /** Validates the settings at startup. */
        public Linear {
            if (minAddedChars < FLOOR || maxRemovalRatio < 0 || maxRemovalRatio > 1) {
                throw new IllegalArgumentException("app.assessment.evidence.process.linear is invalid");
            }
        }
    }

    /**
     * First run success.
     *
     * @param enabled whether the signal is evaluated
     * @param minAddedChars characters written before the first run for the signal to apply
     */
    public record FirstRun(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("1500") int minAddedChars) {

        /** Validates the settings at startup. */
        public FirstRun {
            if (minAddedChars < FLOOR) {
                throw new IllegalArgumentException("app.assessment.evidence.process.first-run is invalid");
            }
        }
    }

    /**
     * Return then burst.
     *
     * @param enabled whether the signal is evaluated
     * @param minAbsence shortest absence of the app that counts as long
     * @param window how long after the return the burst is measured
     * @param minChars characters typed inside the window for the signal to apply
     */
    public record ReturnBurst(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("PT10M") Duration minAbsence,
            @DefaultValue("PT2M") Duration window,
            @DefaultValue("800") int minChars) {

        /** Validates the settings at startup. */
        public ReturnBurst {
            if (minChars < FLOOR || minAbsence == null || minAbsence.isNegative() || window == null
                    || window.isNegative() || window.isZero()) {
                throw new IllegalArgumentException("app.assessment.evidence.process.return-burst is invalid");
            }
        }
    }
}
