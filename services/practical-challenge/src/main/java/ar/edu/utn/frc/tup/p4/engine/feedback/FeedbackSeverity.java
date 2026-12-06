package ar.edu.utn.frc.tup.p4.engine.feedback;

/**
 * How much a {@link FeedbackItem} should weigh in the order the student
 * reads it. Declared from the most to the least severe, so the natural
 * order of the enum is the order of the feedback.
 */
public enum FeedbackSeverity {

    /**
     * Something that stops the solution from working: it does not
     * compile, it crashes or it fails a case.
     */
    ERROR,

    /**
     * Something that works but costs points: complexity, length.
     */
    WARNING,

    /**
     * A suggestion or a status message that costs nothing.
     */
    INFO
}
