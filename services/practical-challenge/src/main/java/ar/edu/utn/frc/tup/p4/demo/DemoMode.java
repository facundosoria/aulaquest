package ar.edu.utn.frc.tup.p4.demo;

/**
 * Constants of the internal demo mode: the master flag and the ids of the
 * seeded data. With {@code app.demo.enabled=true} the whole flow (challenge,
 * attempt, submission, correction, tutor chat) runs inside this service, with
 * no call to Motor, the sandbox, the gateway, the users service or GitHub.
 */
public final class DemoMode {

    /**
     * Master flag property; {@code false} by default.
     */
    public static final String PROPERTY = "app.demo.enabled";

    /**
     * Id of the seeded demo challenge.
     */
    public static final String CHALLENGE_ID = "d3300000-0000-4000-8000-000000000001";

    /**
     * Id of the seeded demo student, the principal of every demo request.
     */
    public static final String STUDENT_ID = "d3300000-0000-4000-8000-0000000000a1";

    /**
     * Id of the demo professor, author of the seeded challenge.
     */
    public static final String PROFESSOR_ID = "d3300000-0000-4000-8000-0000000000b1";

    /**
     * Id of the demo cohort the student belongs to.
     */
    public static final String COHORT_ID = "d3300000-0000-4000-8000-0000000000c1";

    /**
     * Id of the demo course that owns the challenge.
     */
    public static final String COURSE_ID = "d3300000-0000-4000-8000-0000000000d1";

    /** Organization assigned to every seeded demo challenge and attempt. */
    public static final String ORGANIZATION_ID = "d3300000-0000-4000-8000-0000000000e1";

    /**
     * Title of the seeded challenge.
     */
    public static final String CHALLENGE_TITLE = "Suma de pares";

    private DemoMode() {
    }
}
