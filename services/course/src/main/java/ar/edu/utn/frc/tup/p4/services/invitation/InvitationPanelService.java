package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.InvitationReportDto;
import ar.edu.utn.frc.tup.p4.dtos.InvitationStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.InvitationSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.ResendInvitationsResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.mappers.InvitationMapper;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortInvitationRules;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortAccessService;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentRosterNames;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What the professor does from the invitations panel: see how the roster is
 * doing, list the invitations that did not arrive, invite the entries nobody
 * invited and invite again the ones that failed. Everything requires the same
 * permission as managing the roster of the cohort.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class InvitationPanelService {

    /** Statuses of the entries that still have to finish: invited, not enrolled. */
    public static final Set<InvitationStatus> WAITING =
            EnumSet.of(InvitationStatus.QUEUED, InvitationStatus.SENT, InvitationStatus.REGISTERED);

    /** Statuses an invitation can be sent again from; not in flight or enrolled. */
    public static final Set<InvitationStatus> RESENDABLE = EnumSet.of(
            InvitationStatus.SENT, InvitationStatus.FAILED, InvitationStatus.BOUNCED,
            InvitationStatus.QUEUED, InvitationStatus.LOCKED);

    /** Statuses of the report when the caller does not ask for others. */
    public static final Set<InvitationStatus> DEFAULT_REPORT =
            EnumSet.of(InvitationStatus.FAILED, InvitationStatus.BOUNCED);

    /** Message when the cohort cannot send invitations because it is not active. */
    public static final String NOT_ACTIVE_MESSAGE = "Course Cohort is not ACTIVE";

    /** Message when none of the requested entries can be invited again. */
    public static final String NOTHING_TO_RESEND_MESSAGE = "None of the entries can be invited again";

    /** Reason given for an entry that is not part of the cohort. */
    public static final String NOT_IN_COHORT_REASON = "The entry does not belong to the Course Cohort";

    /** Authorization rules for the students of a Course Cohort. */
    private final CourseCohortAccessService accessService;

    /** Roster persistence access. */
    private final StudentRosterRepository rosterRepository;

    /** Course Cohort persistence access. */
    private final CourseCohortRepository cohortRepository;

    /** Turns entries into invitation batches. */
    private final InvitationService invitationService;

    /** Maps the panel results into their responses. */
    private final InvitationMapper invitationMapper;

    /** Names of the listed people, which the roster does not store. */
    private final StudentRosterNames rosterNames;

    /**
     * @param cohortAccessService authorization rules for the students
     * @param rosters roster persistence access
     * @param cohorts Course Cohort persistence access
     * @param invitations turns entries into invitation batches
     * @param mapper panel response mapper
     * @param names names of the listed people
     */
    public InvitationPanelService(CourseCohortAccessService cohortAccessService, StudentRosterRepository rosters,
                                  CourseCohortRepository cohorts, InvitationService invitations,
                                  InvitationMapper mapper, StudentRosterNames names) {
        this.accessService = cohortAccessService;
        this.rosterRepository = rosters;
        this.cohortRepository = cohorts;
        this.invitationService = invitations;
        this.invitationMapper = mapper;
        this.rosterNames = names;
    }

    /**
     * Counts the invitations of a cohort.
     * @param courseCohortId Course Cohort identifier
     * @return counters per status and the students who did not finish in time
     */
    @Transactional(readOnly = true)
    public InvitationSummaryDto summary(UUID courseCohortId) {
        accessService.ensureCanManage(courseCohortId);
        return invitationMapper.mapToSummary(loadSummary(courseCohortId));
    }

    /**
     * Counts the invitations of a cohort without checking who asks: the
     * caller does it.
     * @param courseCohortId Course Cohort identifier
     * @return counters per status and the students who did not finish in time
     */
    @Transactional(readOnly = true)
    public InvitationSummaryResult loadSummary(UUID courseCohortId) {
        CohortInvitationRules rules = CohortInvitationRules.from(
                cohortRepository.findById(courseCohortId).orElseThrow().getSettings());
        Map<InvitationStatus, Long> counts = new EnumMap<>(InvitationStatus.class);
        for (InvitationStatus status : InvitationStatus.values()) {
            counts.put(status, 0L);
        }
        for (Object[] row : rosterRepository.countByInvitationStatus(courseCohortId)) {
            counts.put((InvitationStatus) row[0], (Long) row[1]);
        }
        Instant now = Instant.now();
        return new InvitationSummaryResult(
                counts.values().stream().mapToLong(Long::longValue).sum(), counts,
                rosterRepository.countExpired(courseCohortId, WAITING, now),
                rules.registrationAlertDays(),
                rosterRepository.countUnfinished(
                        courseCohortId, WAITING, now.minus(rules.registrationAlertDelay())));
    }

    /**
     * Lists the entries whose invitation ended in one of the statuses.
     * @param courseCohortId Course Cohort identifier
     * @param statuses statuses to include, FAILED and BOUNCED when empty
     * @return matching entries ordered by email
     */
    @Transactional(readOnly = true)
    public InvitationReportDto report(UUID courseCohortId, List<InvitationStatusDto> statuses) {
        return invitationMapper.mapToReport(findReport(courseCohortId, statuses));
    }

    /**
     * Same entries as {@link #report}, as the CSV the professor downloads.
     * @param courseCohortId Course Cohort identifier
     * @param statuses statuses to include, FAILED and BOUNCED when empty
     * @return the CSV report
     */
    @Transactional(readOnly = true)
    public String reportCsv(UUID courseCohortId, List<InvitationStatusDto> statuses) {
        List<StudentRoster> rows = findReport(courseCohortId, statuses);
        // The roster stores no names: they come from the accounts Users holds for the emails.
        return InvitationReportCsv.build(rows, rosterNames.namesByEmail(courseCohortId,
                rows.stream().map(StudentRoster::getInstitutionalEmail).toList()));
    }

    private List<StudentRoster> findReport(UUID courseCohortId, List<InvitationStatusDto> statuses) {
        accessService.ensureCanManage(courseCohortId);
        Collection<InvitationStatus> wanted = statuses == null || statuses.isEmpty() ? DEFAULT_REPORT
                : statuses.stream().map(status -> InvitationStatus.valueOf(status.name())).toList();
        return rosterRepository.findByCourseCohortIdAndInvitationStatusInAndActiveTrueOrderByInstitutionalEmailAsc(
                courseCohortId, wanted);
    }

    /**
     * Invites every entry nobody invited yet, for a cohort that is already ACTIVE.
     * @param courseCohortId Course Cohort identifier
     * @return number of entries that were invited
     */
    @Transactional
    public int sendPending(UUID courseCohortId) {
        accessService.ensureCanManage(courseCohortId);
        requireActive(cohortRepository.findById(courseCohortId).orElseThrow());
        return invitationService.inviteNotInvited(courseCohortId);
    }

    /**
     * Invites again the given entries. Those that cannot be, because their
     * status does not allow it or they are not in the cohort, come back with
     * the reason; if none can, the request is rejected.
     * @param courseCohortId Course Cohort identifier
     * @param rosterEntryIds entries to invite again
     * @return how many were invited again and which were not
     */
    @Transactional
    public ResendInvitationsResponseDto resend(UUID courseCohortId, Collection<UUID> rosterEntryIds) {
        accessService.ensureCanManage(courseCohortId);
        CourseCohort cohort = requireActive(cohortRepository.findById(courseCohortId).orElseThrow());
        Set<UUID> requested = new LinkedHashSet<>(rosterEntryIds);
        List<StudentRoster> found = rosterRepository.findByIdInAndCourseCohortIdAndActiveTrue(requested, courseCohortId);
        List<StudentRoster> eligible = new ArrayList<>();
        List<ResendResult.Rejected> rejected = new ArrayList<>();
        for (StudentRoster row : found) {
            requested.remove(row.getId());
            if (RESENDABLE.contains(row.getInvitationStatus())) {
                eligible.add(row);
            } else {
                rejected.add(new ResendResult.Rejected(row.getId(), row.getInvitationStatus(),
                        "Cannot invite again an entry in status " + row.getInvitationStatus()));
            }
        }
        requested.forEach(id -> rejected.add(new ResendResult.Rejected(id, null, NOT_IN_COHORT_REASON)));
        if (eligible.isEmpty()) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_INVITATION_NOTHING_TO_RESEND,
                    NOTHING_TO_RESEND_MESSAGE);
        }
        invitationService.resend(cohort, eligible);
        return invitationMapper.mapToResend(new ResendResult(eligible.size(), rejected));
    }

    private CourseCohort requireActive(CourseCohort cohort) {
        if (cohort.getStatus() != CohortStatus.ACTIVE) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_COHORT_NOT_ACTIVE, NOT_ACTIVE_MESSAGE);
        }
        return cohort;
    }
}
