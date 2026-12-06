package ar.edu.utn.frc.tup.p4.events;

/** Event type names consumed from the LLM Evaluation service. */
public final class LlmEvaluationEventTypes {

    /** A cohort now has a calibration in force. */
    public static final String CALIBRATION_ACTIVATED = "CALIBRATION_ACTIVATED";

    /** The calibration in force was suspended and must be run again. */
    public static final String CALIBRATION_SUSPENDED = "CALIBRATION_SUSPENDED";

    /** A calibration run met PAR-14; it does not activate the calibration. */
    public static final String CALIBRATION_APPROVED = "CALIBRATION_APPROVED";

    /** A calibration run did not meet PAR-14. */
    public static final String CALIBRATION_OUT_OF_TOLERANCE = "CALIBRATION_OUT_OF_TOLERANCE";

    /** A calibration run could not finish. */
    public static final String CALIBRATION_RUN_FAILED = "CALIBRATION_RUN_FAILED";

    /** Current contract version of calibration events. */
    public static final int CALIBRATION_EVENT_VERSION = 1;

    /** The AI tutor indexed a published material. */
    public static final String MATERIAL_INDEXED = "MATERIAL_INDEXED";

    /** The AI tutor gave up indexing a published material. */
    public static final String MATERIAL_INDEXING_FAILED = "MATERIAL_INDEXING_FAILED";

    /** Current contract version of the material result events. */
    public static final int MATERIAL_EVENT_VERSION = 1;

    private LlmEvaluationEventTypes() {
    }
}
