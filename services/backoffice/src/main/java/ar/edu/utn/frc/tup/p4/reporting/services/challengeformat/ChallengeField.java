package ar.edu.utn.frc.tup.p4.reporting.services.challengeformat;

import java.util.ArrayList;
import java.util.List;

/**
 * The JSON pointers of a T03 closure event (CHALLENGE_COMPLETED and
 * CHALLENGE_ABORTED). Each field has one v8 name, the only one a live event is
 * read under, and the names older events were stored with. The old names live
 * here and nowhere else, so removing them is deleting the varargs.
 */
public enum ChallengeField {

    /** Course the attempt belongs to. */
    COURSE("/id_course", "/course_id", "/courseId"),

    /** Student who made the attempt. */
    STUDENT("/id_user", "/student_id", "/userId", "/studentId"),

    /** Challenge the attempt belongs to. */
    CHALLENGE("/challenge_id", "/challengeId", "/id_challenge", "/desafioId"),

    /** NORMAL, LIVES or LLM. */
    CHALLENGE_TYPE("/challenge_type", "/challengeType"),

    /** Verdict of the attempt; null on CHALLENGE_ABORTED. */
    STATUS("/result/status", "/resultado", "/result"),

    /** Instant the attempt closed. */
    COMPLETED_AT("/result/completed_at", "/result/completedAt"),

    /** Number of the attempt for its challenge. */
    ATTEMPT_NUMBER("/result/attempt_number", "/result/attemptNumber"),

    /** Attempts the challenge allows. */
    MAX_ATTEMPTS("/result/max_attempts", "/result/maxAttempts"),

    /** Whether the attempt used up the allowed ones. */
    LAST_ATTEMPT("/result/last_attempt", "/result/lastAttempt"),

    /** Seconds the student took. */
    RESOLUTION_TIME("/result/resolution_time", "/result/resolutionTime", "/resolution_time",
            "/resolutionTimeSeconds", "/tiempoResolucionSegundos"),

    /** XP awarded; resources is a sibling of result. */
    XP("/resources/xp", "/xpEarned", "/xpGanada"),

    /** Whether the attempt consumed a life; the definitive source of a lost life. */
    SUBTRACT_LIVE("/resources/subtract_live", "/resources/subtractLive");

    /** The v8 pointer. */
    private final String current;

    /** The pointers older events were stored with. */
    private final List<String> legacy;

    ChallengeField(String v8Pointer, String... legacyPointers) {
        this.current = v8Pointer;
        this.legacy = List.of(legacyPointers);
    }

    /**
     * Pointers to try, in order.
     *
     * @param legacyEvent whether the event predates the v8 cutover
     * @return the v8 pointer, followed by the old ones only for a legacy event
     */
    public List<String> paths(boolean legacyEvent) {
        List<String> paths = new ArrayList<>();
        paths.add(current);
        if (legacyEvent) {
            paths.addAll(legacy);
        }
        return paths;
    }
}
