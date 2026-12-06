package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.reporting.entities.CohortRoster;
import ar.edu.utn.frc.tup.p4.reporting.entities.CohortStudentId;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.ProjectionCheckpoint;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentActivitySummary;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentChallengeId;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentChallengeOutcome;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortRosterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ProjectionCheckpointRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.StudentRiskRecomputationService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/** Projects cohort activity, roster data, and checkpoints atomically. */
// ReadModelProjectorImpl coordinates analytical projections across
// challenge and roster streams; suppressed for GodClass as it serves
// as the core projection engine.
@SuppressWarnings("PMD.GodClass")
@Slf4j
@Service
@RequiredArgsConstructor
public class ReadModelProjectorImpl implements ReadModelProjector {

    /** Name of the T03 challenge projection (V26 seed). */
    static final String PROJECTOR_NAME = "cohort-read-model";

    /**
     * Name of the T02 roster projection (V26 seed). It keeps its own position
     * so that turning t02-roster-enabled on later still projects the
     * enrollments received while it was off.
     */
    static final String ROSTER_PROJECTOR_NAME = "cohort-roster";

    /** Event types of the challenge projection. */
    static final List<String> CHALLENGE_EVENT_TYPES =
            List.of(ChallengeOutcomeParser.CHALLENGE_COMPLETED, ChallengeOutcomeParser.CHALLENGE_ABORTED);

    /** Event types of the roster projection. */
    static final List<String> ROSTER_EVENT_TYPES = List.of(
            RosterEnrollmentParser.ROSTER_UPDATED,
            RosterEnrollmentParser.STUDENT_ENROLLED,
            RosterEnrollmentParser.STUDENT_UNENROLLED);

    /** Source theme of the challenge projection. */
    static final String CHALLENGE_SOURCE_TEAM = "T03";

    /** Source theme of the roster projection. */
    static final String ROSTER_SOURCE_TEAM = "T02";

    // T05 publishes CHALLENGE_COMPLETED on challenges.events too: the event
    // type alone would mix its attempts into the T03 read model.
    /** Source team read by each projection. */
    static final Map<String, String> SOURCE_TEAMS =
            Map.of(PROJECTOR_NAME, CHALLENGE_SOURCE_TEAM, ROSTER_PROJECTOR_NAME, ROSTER_SOURCE_TEAM);

    /** Roster source of the students seen in T03 while T02 does not feed it. */
    static final String DERIVED_ROSTER_SOURCE = "T03_DERIVED";

    /** Roster source of the enrollments published by T02. */
    static final String T02_ROSTER_SOURCE = "T02_SYNC";

    /** Column length of course and student ids in V19. */
    static final int MAX_ID_LENGTH = 64;

    /** Append-only store of the ingested events. */
    private final IngestedEventRepository ingestedEventRepository;

    /** Positions of the projections. */
    private final ProjectionCheckpointRepository projectionCheckpointRepository;

    /** Activity counters per student and course (V19). */
    private final StudentActivitySummaryRepository studentActivitySummaryRepository;

    /** Enrolled students per course (V19). */
    private final CohortRosterRepository cohortRosterRepository;

    /** Reader of the T03 challenge events. */
    private final ChallengeOutcomeParser challengeOutcomeParser;

    /** Reader of the T02 roster events. */
    private final RosterEnrollmentParser rosterEnrollmentParser;

    /** Risk classification of #304. */
    private final StudentRiskRecomputationService studentRiskRecomputationService;

    /** Settings of this projector. */
    private final ReadModelProjectionProperties properties;

    /** Row level security scope of the transaction (V20). */
    private final TenantContext tenantContext;

    /** Settles the challenges and moves their counters (V30). */
    private final ChallengeSettler challengeSettler;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ProjectionBatchResult projectChallengeBatch(OffsetDateTime now, int batchSize) {
        applySystemScope();
        ProjectionCheckpoint checkpoint = lockCheckpoint(PROJECTOR_NAME);
        List<IngestedEvent> events =
                nextEvents(checkpoint, CHALLENGE_SOURCE_TEAM, CHALLENGE_EVENT_TYPES, now, batchSize);
        if (events.isEmpty()) {
            return ProjectionBatchResult.EMPTY;
        }

        Map<CohortStudentId, StudentActivitySummary> summaries = new LinkedHashMap<>();
        Map<StudentChallengeId, StudentChallengeOutcome> settled = new LinkedHashMap<>();
        Set<CohortStudentId> created = new HashSet<>();
        Set<CohortStudentId> rosterChecked = new HashSet<>();
        for (IngestedEvent event : events) {
            UUID organizationId = organizationIdOf(event);
            tenantContext.apply(ReportScope.forOrganization(organizationId));
            challengeOutcomeParser.parse(event)
                    .filter(outcome -> fitsColumns(outcome.courseId(), outcome.studentId(), event))
                    .ifPresent(outcome -> apply(outcome, organizationId, summaries, settled, created, rosterChecked));
        }
        Map<UUID, Map<StudentChallengeId, StudentChallengeOutcome>> settledByOrg = settled.entrySet().stream()
                .collect(Collectors.groupingBy(entry -> entry.getValue().getOrganizationId(), LinkedHashMap::new,
                        Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                                (first, second) -> second, LinkedHashMap::new)));
        for (Map.Entry<UUID, Map<StudentChallengeId, StudentChallengeOutcome>> orgEntry : settledByOrg.entrySet()) {
            tenantContext.apply(ReportScope.forOrganization(orgEntry.getKey()));
            challengeSettler.save(orgEntry.getValue());
        }
        Map<CohortStudentId, Boolean> changed = new LinkedHashMap<>();
        for (CohortStudentId id : summaries.keySet()) {
            changed.put(id, created.contains(id));
        }
        Map<UUID, List<StudentActivitySummary>> summariesByOrg = summaries.values().stream()
                .collect(Collectors.groupingBy(StudentActivitySummary::getOrganizationId, LinkedHashMap::new,
                        Collectors.toCollection(ArrayList::new)));
        for (Map.Entry<UUID, List<StudentActivitySummary>> orgEntry : summariesByOrg.entrySet()) {
            tenantContext.apply(ReportScope.forOrganization(orgEntry.getKey()));
            studentActivitySummaryRepository.saveAll(orgEntry.getValue());
        }
        moveCheckpoint(checkpoint, events);
        return new ProjectionBatchResult(events.size(), changed, events.size() == batchSize);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ProjectionBatchResult projectRosterBatch(OffsetDateTime now, int batchSize) {
        applySystemScope();
        ProjectionCheckpoint checkpoint = lockCheckpoint(ROSTER_PROJECTOR_NAME);
        List<IngestedEvent> events = nextEvents(checkpoint, ROSTER_SOURCE_TEAM, ROSTER_EVENT_TYPES, now, batchSize);
        for (IngestedEvent event : events) {
            UUID organizationId = organizationIdOf(event);
            tenantContext.apply(ReportScope.forOrganization(organizationId));
            rosterEnrollmentParser.parse(event)
                    .filter(enrollment -> fitsColumns(enrollment.courseId(), enrollment.studentId(), event))
                    .ifPresent(enrollment -> applyRosterChange(enrollment, organizationId));
        }
        moveCheckpoint(checkpoint, events);
        return new ProjectionBatchResult(events.size(), Map.of(), events.size() == batchSize);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void recomputeStudentRisk(CohortStudentId student, boolean firstEvaluation, OffsetDateTime now) {
        applySystemScope();
        lockCheckpoint(PROJECTOR_NAME);
        Optional<StudentActivitySummary> summary = studentActivitySummaryRepository.findById(student);
        if (summary.isEmpty()) {
            return;
        }
        tenantContext.apply(ReportScope.forOrganization(summary.get().getOrganizationId()));
        studentRiskRecomputationService.recomputeStudentRisk(
                student.getCourseId(), student.getStudentId(), now, firstEvaluation);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void recomputeCourseRisk(String courseId, OffsetDateTime now) {
        applySystemScope();
        lockCheckpoint(PROJECTOR_NAME);
        Set<UUID> organizations = new HashSet<>(
                studentActivitySummaryRepository.findDistinctOrganizationIdsByCourseId(courseId));
        organizations.addAll(cohortRosterRepository.findDistinctOrganizationIdsByCourseId(courseId));
        for (UUID organizationId : organizations) {
            tenantContext.apply(ReportScope.forOrganization(organizationId));
            studentRiskRecomputationService.recomputeCourseRisk(courseId, now);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<String> coursesWithReadModel() {
        applySystemScope();
        Set<String> courses = new TreeSet<>(studentActivitySummaryRepository.findDistinctCourseIds());
        courses.addAll(cohortRosterRepository.findDistinctCourseIds());
        return List.copyOf(courses);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public Optional<String> skipNextEvent(String projector, OffsetDateTime now) {
        List<String> eventTypes = eventTypesOf(projector);
        ProjectionCheckpoint checkpoint = lockCheckpoint(projector);
        List<IngestedEvent> events = nextEvents(checkpoint, SOURCE_TEAMS.get(projector), eventTypes, now, 1);
        if (events.isEmpty()) {
            return Optional.empty();
        }
        IngestedEvent skipped = events.get(0);
        log.warn("Projection {} skips {} eventId={} receivedAt={}: it kept failing",
                projector, skipped.getEventType(), skipped.getEventId(), skipped.getReceivedAt());
        moveCheckpoint(checkpoint, events);
        return Optional.of(skipped.getEventId());
    }

    // Reads the checkpoint without the lock, so a report never waits for a
    // running batch. Events inside the safety lag count as waiting too: they
    // are not in the read model yet.
    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<OffsetDateTime> oldestUnprojectedEvent(String sourceTeam, OffsetDateTime now) {
        return projectorOf(sourceTeam).flatMap(projector -> {
            ProjectionCheckpoint checkpoint = projectionCheckpointRepository.findById(projector)
                    .orElseGet(() -> ProjectionCheckpoint.initial(projector));
            return ingestedEventRepository.findProjectableAfter(SOURCE_TEAMS.get(projector), eventTypesOf(projector),
                    checkpoint, now, PageRequest.of(0, 1)).stream()
                    .findFirst()
                    .map(IngestedEvent::getReceivedAt);
        });
    }

    // While t02-roster-enabled is off the roster is derived from T03, so T02
    // does not feed the read model and a report must not wait for it.
    /**
     * {@inheritDoc}
     */
    @Override
    public List<String> sourceTeams() {
        return properties.isT02RosterEnabled()
                ? List.of(CHALLENGE_SOURCE_TEAM, ROSTER_SOURCE_TEAM)
                : List.of(CHALLENGE_SOURCE_TEAM);
    }

    // While t02-roster-enabled is off the roster is derived from T03, so no
    // T02 event feeds the read model and none is waiting. Themes match in any
    // case, as in DataFreshnessProvider ("t03" is "T03").
    /**
     * Projection fed by a source theme.
     *
     * @param sourceTeam the source theme, e.g. "T03"
     * @return the projection name, empty when the theme does not feed the read model
     */
    private Optional<String> projectorOf(String sourceTeam) {
        if (CHALLENGE_SOURCE_TEAM.equalsIgnoreCase(sourceTeam)) {
            return Optional.of(PROJECTOR_NAME);
        }
        if (ROSTER_SOURCE_TEAM.equalsIgnoreCase(sourceTeam) && properties.isT02RosterEnabled()) {
            return Optional.of(ROSTER_PROJECTOR_NAME);
        }
        return Optional.empty();
    }

    /**
     * Event types read by a projection.
     *
     * @param projector the projection name
     * @return its event types
     */
    static List<String> eventTypesOf(String projector) {
        if (PROJECTOR_NAME.equals(projector)) {
            return CHALLENGE_EVENT_TYPES;
        }
        if (ROSTER_PROJECTOR_NAME.equals(projector)) {
            return ROSTER_EVENT_TYPES;
        }
        throw new IllegalArgumentException("Unknown projection: " + projector);
    }

    // In a read-only transaction this also switches to the read-only RLS role;
    // a writing one keeps the application user and only sets ALL.
    /**
     * Lets the transaction see and write the read model of every course.
     */
    private void applySystemScope() {
        tenantContext.applySystemScope();
    }

    /**
     * Locks a projection's position until the transaction ends.
     *
     * @param projector the projection name
     * @return its checkpoint, or the initial one when the row is missing
     */
    private ProjectionCheckpoint lockCheckpoint(String projector) {
        return projectionCheckpointRepository.lockByProjector(projector)
                .orElseGet(() -> ProjectionCheckpoint.initial(projector));
    }

    // Next batch of events of the given team and types after a checkpoint. The
    // safety lag leaves out events whose consumer may still be committing.
    /**
     * @param checkpoint the projection's position
     * @param sourceTeam the team it reads
     * @param eventTypes the event types it reads
     * @param now instant of the run
     * @param batchSize maximum number of events
     * @return the events, oldest first
     */
    private List<IngestedEvent> nextEvents(ProjectionCheckpoint checkpoint, String sourceTeam,
            List<String> eventTypes, OffsetDateTime now, int batchSize) {
        OffsetDateTime receivedUntil = now.minus(Duration.ofMillis(properties.getSafetyLagMs()));
        return ingestedEventRepository.findProjectableAfter(sourceTeam, eventTypes, checkpoint, receivedUntil,
                PageRequest.of(0, batchSize));
    }

    /**
     * Moves a checkpoint to the last event of the batch, if there is one.
     *
     * @param checkpoint the projection's position
     * @param events the batch, oldest first
     */
    private void moveCheckpoint(ProjectionCheckpoint checkpoint, List<IngestedEvent> events) {
        if (events.isEmpty()) {
            return;
        }
        IngestedEvent last = events.get(events.size() - 1);
        checkpoint.setLastReceivedAt(last.getReceivedAt());
        checkpoint.setLastEventRowId(last.getId());
        projectionCheckpointRepository.save(checkpoint);
    }

    // Adds an outcome to the student's counters. The maps and sets hold what
    // the batch touched: summaries, settled challenges, new students and the
    // students whose roster entry was already checked.
    private void apply(ChallengeOutcome outcome, UUID organizationId,
            Map<CohortStudentId, StudentActivitySummary> summaries,
            Map<StudentChallengeId, StudentChallengeOutcome> settled, Set<CohortStudentId> created,
            Set<CohortStudentId> rosterChecked) {
        CohortStudentId key = new CohortStudentId(outcome.courseId(), outcome.studentId());
        StudentActivitySummary summary = summaries.get(key);
        if (summary == null) {
            summary = loadOrCreate(key, created, organizationId);
            summaries.put(key, summary);
        }
        if (!organizationId.equals(summary.getOrganizationId())) {
            log.warn("Skipping challenge event: course activity is already assigned to another organization");
            return;
        }
        countVerdict(summary, outcome.verdict());
        countLives(summary, outcome);
        challengeSettler.settle(outcome, summary, settled);
        OffsetDateTime completedAt = outcome.completedAt();
        if (completedAt != null
                && (summary.getLastActivityAt() == null || completedAt.isAfter(summary.getLastActivityAt()))) {
            summary.setLastActivityAt(completedAt);
        }
        if (!properties.isT02RosterEnabled() && rosterChecked.add(key)) {
            deriveRosterEntry(key, organizationId, completedAt);
        }
    }

    /**
     * Counts the verdict; an attempt without verdict is activity only.
     *
     * @param summary the student's counters
     * @param verdict how the attempt counts
     */
    static void countVerdict(StudentActivitySummary summary, ChallengeVerdict verdict) {
        if (verdict == ChallengeVerdict.APPROVED) {
            summary.setAttempts(summary.getAttempts() + 1);
            summary.setPassed(summary.getPassed() + 1);
        } else if (verdict == ChallengeVerdict.DISAPPROVED) {
            summary.setAttempts(summary.getAttempts() + 1);
            summary.setFailed(summary.getFailed() + 1);
        }
    }

    // A life spent is not a whole depletion: the counter only feeds the "lives
    // exhausted" risk once it crosses the whole-lives boundary. Keep the risk
    // flag off until the model distinguishes "one life lost" from "all lives
    // gone" (otherwise any student with a lost life would go RED).
    /**
     * Adds a spent life when the attempt consumed one (resources.subtractLive).
     * An attempt that does not spend a life leaves the counter untouched.
     *
     * @param summary the student's counters
     * @param outcome the normalized outcome
     */
    static void countLives(StudentActivitySummary summary, ChallengeOutcome outcome) {
        if (outcome.subtractLive()) {
            Integer current = summary.getLivesExhausted();
            summary.setLivesExhausted((current == null ? 0 : current) + 1);
        }
    }

    /**
     * Current counters of a student, or empty ones for a new student.
     *
     * @param key course and student
     * @param created students whose summary this batch created
     * @param organizationId organization identifier
     * @return the summary to update
     */
    private StudentActivitySummary loadOrCreate(CohortStudentId key, Set<CohortStudentId> created,
                                                UUID organizationId) {
        return studentActivitySummaryRepository.findById(key).orElseGet(() -> {
            created.add(key);
            StudentActivitySummary summary = new StudentActivitySummary();
            summary.setCourseId(key.getCourseId());
            summary.setStudentId(key.getStudentId());
            summary.setOrganizationId(organizationId);
            return summary;
        });
    }

    /**
     * Enrolls a student seen in T03 when the roster does not have them yet.
     *
     * @param key course and student
     * @param organizationId organization identifier
     * @param seenAt when the student was first seen, used as enrollment date
     */
    private void deriveRosterEntry(CohortStudentId key, UUID organizationId, OffsetDateTime seenAt) {
        if (!cohortRosterRepository.existsById(key)) {
            CohortRoster roster = new CohortRoster(key.getCourseId(), key.getStudentId(), organizationId,
                    seenAt, DERIVED_ROSTER_SOURCE);
            cohortRosterRepository.save(roster);
        }
    }

    /**
     * Applies a roster change (enrollment or unenrollment) from T02.
     *
     * @param enrollment the enrollment action
     * @param organizationId organization identifier
     */
    @SuppressWarnings("PMD.UnusedPrivateMethod")
    private void applyRosterChange(RosterEnrollment enrollment, UUID organizationId) {
        if (enrollment.action() == RosterAction.UNENROLL) {
            unenroll(enrollment, organizationId);
        } else {
            enroll(enrollment, organizationId);
        }
    }

    /**
     * Unenrolls a student from a course cohort roster and clears their
     * activity summary so that unenrolled students do not trigger false
     * high-risk alerts or remain visible in the teacher panel.
     *
     * @param enrollment the unenrollment
     * @param organizationId organization identifier
     */
    private void unenroll(RosterEnrollment enrollment, UUID organizationId) {
        CohortStudentId key = new CohortStudentId(enrollment.courseId(), enrollment.studentId());
        Optional<CohortRoster> existing = cohortRosterRepository.findById(key);
        if (existing.isPresent() && organizationId.equals(existing.get().getOrganizationId())) {
            CohortRoster entry = existing.get();
            boolean isT02Entry = T02_ROSTER_SOURCE.equals(entry.getSource());
            if (isT02Entry && enrollment.enrolledAt() != null && entry.getEnrolledAt() != null
                    && enrollment.enrolledAt().isBefore(entry.getEnrolledAt())) {
                log.debug("Skipping unenroll for student {} in course {}: event timestamp is before enrollment",
                        enrollment.studentId(), enrollment.courseId());
                return;
            }
            cohortRosterRepository.deleteById(key);
            studentActivitySummaryRepository.deleteById(key);
            log.debug("Unenrolled student {} from course {}", enrollment.studentId(), enrollment.courseId());
        }
    }

    /**
     * Records a T02 enrollment; it replaces a derived entry of the same student
     * unless an existing T02 enrollment has a newer timestamp (LWW).
     *
     * @param enrollment the enrollment
     * @param organizationId organization identifier
     */
    private void enroll(RosterEnrollment enrollment, UUID organizationId) {
        CohortStudentId key = new CohortStudentId(enrollment.courseId(), enrollment.studentId());
        CohortRoster entry = cohortRosterRepository.findById(key)
                .orElseGet(() -> new CohortRoster(key.getCourseId(), key.getStudentId(), organizationId, null, null));
        if (entry.getEnrolledAt() != null && !organizationId.equals(entry.getOrganizationId())) {
            log.warn("Skipping roster event: course is already assigned to another organization");
            return;
        }
        entry.setOrganizationId(organizationId);
        boolean isT02Entry = T02_ROSTER_SOURCE.equals(entry.getSource());
        if (isT02Entry && entry.getEnrolledAt() != null && enrollment.enrolledAt() != null
                && enrollment.enrolledAt().isBefore(entry.getEnrolledAt())) {
            log.debug("Skipping enroll for student {} in course {}: event timestamp is before current enrollment",
                    enrollment.studentId(), enrollment.courseId());
            return;
        }
        entry.setEnrolledAt(enrollment.enrolledAt());
        entry.setSource(T02_ROSTER_SOURCE);
        cohortRosterRepository.save(entry);
    }

    /**
     * Rejects ids longer than the V19 columns, which would fail every retry.
     *
     * @param courseId the course id
     * @param studentId the student id
     * @param event the event, for the log
     * @return true when both ids fit
     */
    static boolean fitsColumns(String courseId, String studentId, IngestedEvent event) {
        if (courseId.length() > MAX_ID_LENGTH || studentId.length() > MAX_ID_LENGTH) {
            log.warn("Skipping {} eventId={}: id longer than {} characters",
                    event.getEventType(), event.getEventId(), MAX_ID_LENGTH);
            return false;
        }
        return true;
    }

    private UUID organizationIdOf(IngestedEvent event) {
        if (event.getOrganizationId() == null) {
            throw new IllegalStateException("Ingested event " + event.getEventId() + " has no organization");
        }
        return event.getOrganizationId();
    }
}
