package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.AttemptReviewMark;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewMarkNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewMarkValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptReviewMarkRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Creates, affirms and withdraws the review marks of an attempt.
 *
 * <p>This is the human half of the review flow: the machine signals of CON-501 stay
 * {@code REVIEW} and never become a verdict, and a mark is only written by a professor who
 * signs it. The rules live here so both the API and any future caller cannot skip them: a
 * written rationale of at least {@value #MIN_RATIONALE} characters, at least two facts when the
 * severity is above an observation, and only the documented state transitions.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttemptReviewMarkService {

    /** Shortest rationale accepted, so a mark always carries an argument. */
    static final int MIN_RATIONALE = 20;

    /** Longest rationale accepted, matching the column. */
    static final int MAX_RATIONALE = 2000;

    /** Fewest facts required when the severity is above an observation. */
    static final int MIN_FACTS = 2;

    /** Maximum citations accepted by one mark. */
    static final int MAX_FACTS = 100;

    /** Maximum length of a transition explanation. */
    static final int MAX_TRANSITION_NOTE = 500;

    /** Persistence of the marks. */
    private final AttemptReviewMarkRepository marks;

    /**
     * Creates the service.
     * @param reviewMarks persistence of the marks
     */
    public AttemptReviewMarkService(AttemptReviewMarkRepository reviewMarks) {
        this.marks = reviewMarks;
    }

    /**
     * Writes a new mark. It is open, or affirmed at once when the professor confirms it.
     * @param attemptId the attempt
     * @param command the written mark
     * @param actorId the professor
     * @return the stored mark
     */
    @Transactional
    public AttemptReviewMark create(String attemptId, CreateCommand command, String actorId) {
        AttemptReviewMark.Motive motive = parseMotive(command.motive());
        AttemptReviewMark.Severity severity = parseSeverity(command.severity());
        String rationale = validatedRationale(command.rationale());
        List<UUID> evidence = List.copyOf(command.evidenceEventIds() == null ? List.of()
                : command.evidenceEventIds().stream().filter(java.util.Objects::nonNull).distinct().toList());
        if (severity.requiresCorroboration() && evidence.size() < MIN_FACTS) {
            throw new ReviewMarkValidationException("A mark above an observation needs at least "
                    + MIN_FACTS + " cited facts.");
        }
        if (evidence.size() > MAX_FACTS || (!evidence.isEmpty() && !marks.evidenceBelongsToAttempt(attemptId, evidence))) {
            throw new ReviewMarkValidationException("Cite at most 100 facts belonging to this attempt.");
        }
        Instant now = Instant.now();
        AttemptReviewMark.State state = command.confirm()
                ? AttemptReviewMark.State.CONFIRMED
                : AttemptReviewMark.State.OPEN;
        AttemptReviewMark mark = new AttemptReviewMark(UUID.randomUUID(), attemptId, motive, severity, state,
                rationale, evidence, actorId, now, state == AttemptReviewMark.State.CONFIRMED ? now : null, now);
        marks.insert(mark);
        marks.appendEvent(mark.markId(), null, state, actorId, null, now);
        return mark;
    }

    /**
     * Moves a mark to another state, if the transition is documented.
     * @param attemptId the attempt
     * @param markId the mark
     * @param state the target state
     * @param actorId the professor
     * @param note an optional explanation, kept in the trail
     * @return the updated mark
     */
    @Transactional
    public AttemptReviewMark changeState(String attemptId, UUID markId, String state, String actorId, String note) {
        if (note != null && note.length() > MAX_TRANSITION_NOTE) {
            throw new ReviewMarkValidationException("The transition note must not exceed 500 characters.");
        }
        AttemptReviewMark current = marks.find(attemptId, markId)
                .orElseThrow(() -> new ReviewMarkNotFoundException(markId.toString()));
        AttemptReviewMark.State target = parseState(state);
        if (!current.state().canMoveTo(target)) {
            throw new ReviewMarkValidationException("A mark cannot move from " + current.state() + " to " + target);
        }
        Instant now = Instant.now();
        Instant confirmedAt = target == AttemptReviewMark.State.CONFIRMED ? now : null;
        if (!marks.updateState(markId, current.state(), target, confirmedAt, now)) {
            throw new ReviewMarkValidationException("The mark changed. Reload it before trying again.");
        }
        marks.appendEvent(markId, current.state(), target, actorId, note, now);
        return new AttemptReviewMark(current.markId(), current.attemptId(), current.motive(), current.severity(),
                target, current.rationale(), current.evidenceEventIds(), current.createdBy(), current.createdAt(),
                current.confirmedAt() == null ? confirmedAt : current.confirmedAt(), now);
    }

    /**
     * Lists the marks of an attempt, newest first.
     * @param attemptId the attempt
     * @return the marks
     */
    public List<AttemptReviewMark> list(String attemptId) {
        return marks.findByAttempt(attemptId);
    }

    /**
     * Reads the mark a student may see: the newest affirmed one.
     * @param attemptId the attempt
     * @return the mark, or empty
     */
    public Optional<AttemptReviewMark> visibleToStudent(String attemptId) {
        return marks.findVisibleToStudent(attemptId);
    }

    private String validatedRationale(String value) {
        String rationale = value == null ? "" : value.strip();
        if (rationale.length() < MIN_RATIONALE || rationale.length() > MAX_RATIONALE) {
            throw new ReviewMarkValidationException("The rationale must have between " + MIN_RATIONALE + " and "
                    + MAX_RATIONALE + " characters.");
        }
        return rationale;
    }

    private AttemptReviewMark.Motive parseMotive(String value) {
        try {
            return AttemptReviewMark.Motive.parse(value);
        } catch (IllegalArgumentException unknown) {
            throw new ReviewMarkValidationException("Unknown review motive.", unknown);
        }
    }

    private AttemptReviewMark.Severity parseSeverity(String value) {
        try {
            return AttemptReviewMark.Severity.parse(value);
        } catch (IllegalArgumentException unknown) {
            throw new ReviewMarkValidationException("Unknown review severity.", unknown);
        }
    }

    private AttemptReviewMark.State parseState(String value) {
        try {
            return AttemptReviewMark.State.parse(value);
        } catch (IllegalArgumentException unknown) {
            throw new ReviewMarkValidationException("Unknown review state.", unknown);
        }
    }

    /**
     * The mark a professor submits.
     *
     * @param motive what the professor determined
     * @param severity how much it weighs
     * @param rationale the written argument
     * @param evidenceEventIds the facts that support it
     * @param confirm whether it is affirmed at creation
     */
    public record CreateCommand(String motive, String severity, String rationale, List<UUID> evidenceEventIds,
            boolean confirm) {
    }
}
