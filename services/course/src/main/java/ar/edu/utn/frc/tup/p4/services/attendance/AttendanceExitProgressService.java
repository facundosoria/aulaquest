package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceExitPass;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceExitPassRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceRosterService.RosterStudent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** How the exit of a class is going, for the panel of the professor. */
@Service
@RequiredArgsConstructor
public class AttendanceExitProgressService {

    /** Authorization of the module. */
    private final AttendanceAccessService accessService;

    /** Passes persistence. */
    private final AttendanceExitPassRepository passRepository;

    /** Records persistence, to leave out the students the professor already marked. */
    private final AttendanceRecordRepository recordRepository;

    /** Names of the students. */
    private final AttendanceRosterService rosterService;

    /**
     * How the exit of a class is going.
     *
     * @param issued passes students asked for
     * @param redeemed passes already scanned
     * @param pending students with a pass nobody scanned yet and no mark in the class
     */
    public record ExitProgress(int issued, int redeemed, List<RosterStudent> pending) {
    }

    /**
     * Counters and pending students of an exit class.
     *
     * @param classId exit class
     * @return how the exit is going
     */
    public ExitProgress progress(UUID classId) {
        ClassSession session = accessService.loadForRead(classId);
        AttendanceExitRules.requireExitClass(session);
        List<AttendanceExitPass> passes = passRepository.findByClassSessionId(classId);
        int redeemed = (int) passes.stream().filter(AttendanceExitPass::isRedeemed).count();
        // Marked by hand (no phone, dead battery): not waiting.
        Set<UUID> marked = recordRepository.findByClassSessionId(classId).stream()
                .map(AttendanceRecord::getStudentId).collect(Collectors.toSet());
        Set<UUID> pendingIds = passes.stream()
                .filter(pass -> !pass.isRedeemed() && !marked.contains(pass.getStudentId()))
                .map(AttendanceExitPass::getStudentId).collect(Collectors.toSet());
        List<RosterStudent> pending = pendingIds.isEmpty() ? List.of()
                : rosterService.findRoster(session.getCourseCohortId()).stream()
                        .filter(student -> pendingIds.contains(student.studentId())).toList();
        return new ExitProgress(passes.size(), redeemed, pending);
    }
}
