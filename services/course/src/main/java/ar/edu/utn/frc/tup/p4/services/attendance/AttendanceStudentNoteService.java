package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceStudentNote;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceStudentNoteRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** The general note the professors keep about the attendance of a student. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttendanceStudentNoteService {

    /** Authorization of the module. */
    private final AttendanceAccessService accessService;

    /** Notes persistence. */
    private final AttendanceStudentNoteRepository noteRepository;

    /** Students of a cohort. */
    private final CohortParticipantRepository participantRepository;

    /**
     * Creates the service.
     *
     * @param access authorization of the module
     * @param notes notes persistence
     * @param participants students of a cohort
     */
    public AttendanceStudentNoteService(AttendanceAccessService access,
                                        AttendanceStudentNoteRepository notes,
                                        CohortParticipantRepository participants) {
        this.accessService = access;
        this.noteRepository = notes;
        this.participantRepository = participants;
    }

    /**
     * Saves the note of a student; a blank note removes it.
     *
     * @param courseCohortId Course Cohort identifier
     * @param studentId student user identifier
     * @param observation the note, null or blank for none
     */
    @Transactional
    public void save(UUID courseCohortId, UUID studentId, String observation) {
        accessService.requireWrite(courseCohortId);
        if (!participantRepository.existsAttendanceStudent(courseCohortId, studentId)) {
            throw new AttendanceRuleException(HttpStatus.BAD_REQUEST, "STUDENT_NOT_IN_ROSTER",
                    "The student is not part of the attendance roster");
        }
        String clean = observation == null ? "" : observation.trim();
        if (clean.length() > AttendanceStudentNote.MAX_LENGTH) {
            throw new AttendanceRuleException(HttpStatus.BAD_REQUEST, "OBSERVATION_TOO_LONG",
                    "The observation has at most " + AttendanceStudentNote.MAX_LENGTH + " characters");
        }
        UUID userId = accessService.currentUserId();
        AttendanceStudentNote note = noteRepository.findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .orElse(null);
        if (clean.isEmpty()) {
            if (note != null) {
                noteRepository.delete(note);
            }
            return;
        }
        if (note == null) {
            note = new AttendanceStudentNote();
            note.setCourseCohortId(courseCohortId);
            note.setStudentId(studentId);
            note.markCreatedBy(userId);
        } else {
            note.markUpdatedBy(userId);
        }
        note.setObservation(clean);
        noteRepository.save(note);
    }
}
