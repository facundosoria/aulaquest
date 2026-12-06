package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.entities.CohortParticipantView;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortParticipantProfileEnricher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Builds the attendance roster of a cohort: its validated, still enrolled
 * students that already have a user account, with the names the users service
 * knows.
 */
@Service
public class AttendanceRosterService {

    /** Sort key of a student with neither name nor email: after everybody else. */
    private static final String LAST_SORT_KEY = "\uFFFF";

    /** Participants persistence. */
    private final CohortParticipantRepository participantRepository;

    /** Enrollments persistence, where the student number (legajo) is kept. */
    private final EnrollmentRepository enrollmentRepository;

    /** Fills the names from the users service. */
    private final CohortParticipantProfileEnricher profileEnricher;

    /** Client of the users service. */
    private final UsersProfileClient usersProfileClient;

    /**
     * Creates the service.
     *
     * @param participants participants persistence
     * @param enrollments enrollments persistence
     * @param enricher fills the names from the users service
     * @param client client of the users service
     */
    public AttendanceRosterService(CohortParticipantRepository participants,
                                   EnrollmentRepository enrollments,
                                   CohortParticipantProfileEnricher enricher,
                                   UsersProfileClient client) {
        this.participantRepository = participants;
        this.enrollmentRepository = enrollments;
        this.profileEnricher = enricher;
        this.usersProfileClient = client;
    }

    /**
     * A student of the attendance roster.
     *
     * @param studentId user identifier of the student
     * @param fullName display name, null when none is known
     * @param email institutional email, may be null
     * @param studentNumber student number (legajo), null when none declared
     */
    public record RosterStudent(UUID studentId, String fullName, String email, String studentNumber) {
    }

    /**
     * Lists the students of the roster of a cohort by identifier only, without
     * asking the users service for profiles.
     *
     * @param courseCohortId Course Cohort identifier
     * @return user identifiers of the roster students
     */
    @Transactional(readOnly = true)
    public List<UUID> findRosterStudentIds(UUID courseCohortId) {
        return participantRepository.findAttendanceRoster(courseCohortId).stream()
                .map(CohortParticipantView::getUserId)
                .toList();
    }

    /**
     * Lists the roster of a cohort sorted by name.
     *
     * @param courseCohortId Course Cohort identifier
     * @return the students of the roster
     */
    @Transactional(readOnly = true)
    public List<RosterStudent> findRoster(UUID courseCohortId) {
        List<CohortParticipantView> rows = participantRepository.findAttendanceRoster(courseCohortId);
        List<CohortParticipantDto> dtos = rows.stream()
                .map(row -> new CohortParticipantDto()
                        .userId(row.getUserId())
                        .firstName(row.getFirstName())
                        .lastName(row.getLastName())
                        .email(row.getEmail()))
                .toList();
        profileEnricher.enrichParticipantsBatch(dtos, usersProfileClient);
        Map<UUID, String> numbers = new HashMap<>();
        for (Enrollment enrollment : enrollmentRepository.findActiveWithStudentNumber(courseCohortId)) {
            numbers.put(enrollment.getStudentId(), enrollment.getStudentNumber());
        }

        List<Map.Entry<String, RosterStudent>> keyed = new ArrayList<>(dtos.size());
        for (CohortParticipantDto dto : dtos) {
            keyed.add(Map.entry(sortKey(dto),
                    new RosterStudent(dto.getUserId(), displayName(dto), dto.getEmail(),
                            numbers.get(dto.getUserId()))));
        }
        // Sorted by last name, then first name, like a class list.
        keyed.sort(Map.Entry.<String, RosterStudent>comparingByKey()
                .thenComparing(entry -> entry.getValue().studentId()));
        return keyed.stream().map(Map.Entry::getValue).toList();
    }

    private String displayName(CohortParticipantDto dto) {
        if (dto.getFullName() != null && !dto.getFullName().isBlank()) {
            return dto.getFullName();
        }
        String joined = (nullToEmpty(dto.getFirstName()) + " " + nullToEmpty(dto.getLastName())).trim();
        return joined.isEmpty() ? null : joined;
    }

    private String sortKey(CohortParticipantDto dto) {
        String name = (nullToEmpty(dto.getLastName()) + " " + nullToEmpty(dto.getFirstName())).trim();
        if (name.isEmpty()) {
            name = nullToEmpty(dto.getEmail());
        }
        // Students without any name or email go last.
        return name.isEmpty() ? LAST_SORT_KEY : name.toLowerCase(Locale.ROOT);
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
