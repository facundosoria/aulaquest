package ar.edu.utn.frc.tup.p4.assessment.contract;

/** Sources that a validated CLIENT producer is allowed to claim. */
public enum AssessmentEventSource {
    /** Event produced by the Node.js telemetry agent. */
    AGENT,
    /** Event observed by the desktop application. */
    APP,
    /** Egress event observed by the IDE network proxy. */
    IDE,
    /** Event relayed from the toolchain Runner. */
    RUNNER
}
