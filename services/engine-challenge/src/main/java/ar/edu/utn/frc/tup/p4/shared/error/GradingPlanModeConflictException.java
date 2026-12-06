package ar.edu.utn.frc.tup.p4.shared.error;

/**
 * A practical challenge that owns an active grading plan cannot be published
 * with a mode other than {@code AUTOMATIC}, since the plan is only honoured
 * on the automatic path. It extends {@link IncompleteChallengeException} so
 * automatic publication keeps a draft; pre-V30 NULL modes also ask Tema 05.
 */
public class GradingPlanModeConflictException extends IncompleteChallengeException {

    private static final long serialVersionUID = 1L;

    /** Fixed explanation shown to the creator. */
    public static final String DETAIL = "This challenge has an active grading plan, which requires the automatic "
            + "grading mode. Change the grading mode to automatic or remove the grading plan before publishing.";

    /** Creates the refusal with its fixed explanation. */
    public GradingPlanModeConflictException() {
        super(DETAIL);
    }
}
