package ar.edu.utn.frc.tup.p4.security;

/**
 * HU112 - Permission codes for this service and their legacy role equivalents.
 *
 * <p>Endpoint permissions retain their existing access. Organization audit permissions keep administrator
 * cross-author review and export separate from professor access to their own data.</p>
 */
public final class Permissions {

    /** View the caller's question bank, its versions, categories and usages. */
    public static final String ITEM_READ = "theoretical-challenge.item.read";

    /** Create, edit, import, categorize and deactivate the caller's questions. */
    public static final String ITEM_WRITE = "theoretical-challenge.item.write";

    /** View and list the caller's quizzes with their answer keys. */
    public static final String CONTENT_READ = "theoretical-challenge.content.read";

    /** Compose, recompose and change scores of the caller's quizzes. */
    public static final String CONTENT_WRITE = "theoretical-challenge.content.write";

    /** View questions shared in the organization and those shared platform-wide. */
    public static final String MARKETPLACE_READ = "theoretical-challenge.marketplace.read";

    /** Share or withdraw own questions and copy shared ones. */
    public static final String MARKETPLACE_WRITE = "theoretical-challenge.marketplace.write";

    /** View the pending-answer queue, its count and recalculation conflicts. */
    public static final String CORRECTION_READ = "theoretical-challenge.correction.read";

    /** Assign scores and accept correction suggestions. */
    public static final String CORRECTION_WRITE = "theoretical-challenge.correction.write";

    /** View history and rectifications of any correction in the organization (third action, ADMIN). */
    public static final String CORRECTION_AUDIT = "theoretical-challenge.correction.audit";

    /** View the caller's own attempt, result and review. */
    public static final String ATTEMPT_READ = "theoretical-challenge.attempt.read";

    /** Save the draft, answer the quiz and submit. */
    public static final String ATTEMPT_WRITE = "theoretical-challenge.attempt.write";

    /** View anonymization runs of the organization. */
    public static final String ANONYMIZATION_READ = "theoretical-challenge.anonymization.read";

    /** Anonymize academic records of students of the organization. */
    public static final String ANONYMIZATION_WRITE = "theoretical-challenge.anonymization.write";

    /** Export the caller's questions to a file (HU114). */
    public static final String ITEM_EXPORT = "theoretical-challenge.item.export";

    /** Audit and export another author's question bank within the organization (HU114). */
    public static final String ITEM_AUDIT = "theoretical-challenge.item.audit";

    /** View the integrity flags of the evaluations of the caller's quizzes (HU115, HU116). */
    public static final String INTEGRITY_READ = "theoretical-challenge.integrity.read";

    /** Contact the student about an integrity flag and resolve it (HU115, HU117). */
    public static final String INTEGRITY_WRITE = "theoretical-challenge.integrity.write";

    /** Audit integrity flags for evaluations by any author within the organization (HU115-HU117). */
    public static final String INTEGRITY_AUDIT = "theoretical-challenge.integrity.audit";

    /** Send the integrity telemetry of the caller's own attempt (HU113). */
    public static final String TELEMETRY_WRITE = "theoretical-challenge.telemetry.write";

    /**
     * Only a person reaches a permission endpoint. The starter lets service principals through person rules (their
     * scopes are checked elsewhere), so without this a service token could call a person endpoint. It is a caller
     * type, not a role: in {@code on} mode it does not narrow what the permission allows.
     */
    public static final String PERSON = "principal.user";

    /** Legacy role of the professors (factory pack PROFESOR). */
    public static final String PROFESSOR = "PROFESSOR";

    /** Legacy role of the course managers (GESTOR), who write quizzes of their course. */
    public static final String GESTOR = "GESTOR";

    /** Legacy role of the students (factory pack ESTUDIANTE). */
    public static final String STUDENT = "STUDENT";

    /** Legacy role of the organization administrators (factory pack ADMIN). */
    public static final String ADMIN = "ADMIN";

    private Permissions() {
    }
}
