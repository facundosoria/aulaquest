package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortRosterStudentDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortRosterStudentStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortStudentRosterDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Student roster projection for a professor's AI agent.
 * Only display name and enrollment status leave this service.
 * Access matches the participants list restricted to students.
 */
@Service
public class CohortRosterService {

    /** Maximum students in a response; {@code truncated} signals additional rows. */
    public static final int MAX_STUDENTS = 200;

    /** Student statuses requested from the participants view. */
    private static final List<String> STUDENT_STATUSES = List.of("PENDING", "VALIDATED", "REJECTED", "WITHDRAWN");

    /** Students only, every student status, ordered by name. */
    private static final CohortParticipantQuery STUDENTS_BY_NAME = new CohortParticipantQuery(
            CohortParticipantService.ROLE_STUDENT, null, STUDENT_STATUSES, null, false,
            CohortParticipantSort.NAME.name());

    /** Participants list, which owns the access rules and the names from users-service. */
    private final CohortParticipantService participantService;

    /**
     * Creates the service.
     *
     * @param participants participants list of a cohort
     */
    public CohortRosterService(CohortParticipantService participants) {
        this.participantService = participants;
    }

    /**
     * Lists the students of a cohort as name and status.
     *
     * @param cohortId course cohort identifier
     * @return students ordered by name, total count and truncation state
     */
    @Transactional(readOnly = true)
    public CohortStudentRosterDto roster(UUID cohortId) {
        Page<CohortParticipantDto> page = participantService.getParticipants(
                cohortId, STUDENTS_BY_NAME, PageRequest.of(0, MAX_STUDENTS));
        // Drop any staff row before building the response.
        List<CohortRosterStudentDto> students = page.getContent().stream()
                .filter(CohortRosterService::isStudent)
                .map(CohortRosterService::project)
                .toList();
        long total = page.getTotalElements();
        return new CohortStudentRosterDto()
                .students(students)
                .total(Math.toIntExact(total))
                .truncated(total > page.getContent().size());
    }

    private static boolean isStudent(CohortParticipantDto participant) {
        return participant.getRole() == CohortParticipantRoleDto.STUDENT;
    }

    private static CohortRosterStudentDto project(CohortParticipantDto participant) {
        return new CohortRosterStudentDto()
                .name(displayName(participant))
                .status(status(participant.getStatus()));
    }

        // Preserve a missing name as null; never substitute email or student number.
    private static String displayName(CohortParticipantDto participant) {
        String full = participant.getFullName();
        if (full != null && !full.isBlank()) {
            return full.trim();
        }
        String joined = (blankToEmpty(participant.getFirstName()) + " "
                + blankToEmpty(participant.getLastName())).trim();
        return joined.isEmpty() ? null : joined;
    }

    private static String blankToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * Maps a participant status to the roster label.
     *
     * @param status raw status of the view
     * @return ACTIVE, PENDING, REJECTED or INACTIVE
     */
    static CohortRosterStudentStatusDto status(String status) {
        String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "VALIDATED", "ACTIVE" -> CohortRosterStudentStatusDto.ACTIVE;
            case "PENDING" -> CohortRosterStudentStatusDto.PENDING;
            case "REJECTED" -> CohortRosterStudentStatusDto.REJECTED;
            // WITHDRAWN, and anything the view may add later, is shown as not active.
            default -> CohortRosterStudentStatusDto.INACTIVE;
        };
    }
}
