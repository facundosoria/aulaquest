package ar.edu.utn.frc.tup.p4.enums;

/**
 * Status of an automatic engine correction.
 */
public enum EngineCorrectionStatus {

    /**
     * The correction was computed successfully.
     */
    COMPLETED,

    /**
     * The correction was computed with partial results.
     */
    PARTIAL,

    /**
     * The correction could not be computed because the code did not compile.
     */
    NO_COMPILE,

    /**
     * The correction was given up: the sandbox never delivered a result after
     * all the retries. It needs the teacher's resolution.
     */
    ERROR
}
