package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The behavior signals computed from the editor's own telemetry (pastes, insertions and the pace of the edits)
 * and from the comparison with the other students of the course.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class BehaviorSignalService {

    /** Pastes whose text never came from the editor. */
    private final ClipboardSignalService clipboard;

    /** Code that shows up faster than it can be written. */
    private final EditPaceSignalService editPace;

    /** Text and devices two students of the course share. */
    private final CrossStudentSignalService crossStudent;

    /** How the work was written over time; every signal is off unless a setting turns it on. */
    private final ProcessSignalService process;

    /** Destinations the app was stopped from reaching. */
    private final EgressSignalService egress;

    /** How AI was used; every signal is off unless a setting turns it on. */
    private final AiSignalService aiSignals;

    /**
     * Creates the service.
     * @param clipboardSignalService outside-paste signals
     * @param editPaceSignalService sudden-completion and typing-pace signals
     * @param crossStudentSignalService signals that compare students of the same course
     * @param processSignalService writing-process heuristics, off by default
     * @param egressSignalService blocked connections to a destination host
     * @param aiSignalService how AI was used, off by default
     */
    public BehaviorSignalService(ClipboardSignalService clipboardSignalService,
            EditPaceSignalService editPaceSignalService, CrossStudentSignalService crossStudentSignalService,
            ProcessSignalService processSignalService, EgressSignalService egressSignalService,
            AiSignalService aiSignalService) {
        this.clipboard = clipboardSignalService;
        this.editPace = editPaceSignalService;
        this.crossStudent = crossStudentSignalService;
        this.process = processSignalService;
        this.egress = egressSignalService;
        this.aiSignals = aiSignalService;
    }

    /**
     * Evaluates every editor behavior signal of an attempt.
     * @param attemptId the attempt
     * @return the flags
     */
    public List<TimelineFlag> analyze(String attemptId) {
        List<TimelineFlag> flags = new ArrayList<>(clipboard.analyze(attemptId));
        flags.addAll(editPace.analyze(attemptId));
        flags.addAll(crossStudent.analyze(attemptId));
        flags.addAll(process.analyze(attemptId));
        flags.addAll(egress.analyze(attemptId));
        flags.addAll(aiSignals.analyze(attemptId));
        return flags;
    }
}
