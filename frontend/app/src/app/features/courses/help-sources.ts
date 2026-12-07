import type { HelpSources } from '../../core/ui/help-hint/help-hint.models';
import type { CoursesHelpTopicId } from './help-topics';

/** Courses API contract the first definitions rest on, at the commit they were checked against. */
const CONTRACT = 'tpi-course@03e1df42:src/main/resources/swagger.yaml';

/** Courses backend sources, at the same commit. */
const BACKEND = 'tpi-course@03e1df42:src/main/java/ar/edu/utn/frc/tup/p4/services';

/** Courses API contract the definitions of the tabs rest on (header, General, Attendance, ...). */
const TABS_CONTRACT = 'tpi-course@bccb7935:src/main/resources/swagger.yaml';

/** Courses backend sources of the tabs, at the same commit. */
const TABS_BACKEND = 'tpi-course@bccb7935:src/main/java/ar/edu/utn/frc/tup/p4/services';

/** Database migrations of the Courses backend, at the same commit. */
const TABS_MIGRATIONS = 'tpi-course@bccb7935:src/main/resources/db/migration';

/** Courses sources the final academic status help rests on, at the commit they were read from. */
const FINAL_STATUS_BACKEND = 'tpi-course@159b903:src/main/java/ar/edu/utn/frc/tup/p4/services';
const FINAL_STATUS_CONTRACT = 'tpi-course@159b903:src/main/resources/swagger.yaml';

/** Screens of this feature that show the concept, checked on the same day. */
const SCREEN = 'src/app/features/courses';

/** The definitions were written and approved by the owner of the topic. */
const OWNER = 'defined by the module team (Courses), 2026-10-17';

/** Owner of the definitions of the tabs, added in a second round. */
const TABS_OWNER = 'defined by the module team (Courses), 2026-10-20';

/** Owner of the student-facing definitions and revisions. */
const STUDENT_OWNER = 'defined by the module team (Courses), 2026-10-24';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle. The type asks for one entry per topic and each entry for at
 * least one source: a help without evidence does not compile.
 */
/** llm-service credit contract the AI help rests on, at the commit it was checked against. */
const AI_CREDITS_CONTRACT = 'tpi-llm@0ca4bded5:docs/contracts/equipos/creditos-estudiantes.md';

/** Owner of the definition of the screen where staff read the progress of a student. */
const PROGRESS_OWNER = 'approved by the module team (Team 12, Backoffice), 2026-10-26';

/** Owner of the AI consumption and credits definitions (UX review of PR #1442). */
const AI_OWNER = 'defined by the module team (llm-service), 2026-10-25';

/** Courses dashboards flow the cohort summary definition rests on, at the commit it was read. */
const SUMMARY_COURSES_DOC = 'tpi-course@34076d7d:docs/app_doc/flows/dashboards/14-dashboards.md';

/** Roadmap sources of the cohort summary, at the commit they were read. */
const SUMMARY_ROADMAP = 'tpi-roadmap@211c347b:src/main/java/com/utn/tpi/roadmap';

/** Community sources of the community block of the cohort summary. */
const SUMMARY_COMMUNITY =
  'tpi-community@b5ec44aa:src/main/java/ar/edu/utn/frc/tup/p4/community/stats';

/** Owner of the definition of the cohort summary tab (module C of the dashboards). */
const SUMMARY_OWNER = 'defined by the module team (Courses), 2026-10-26';

export const COURSES_HELP_SOURCES: Readonly<Record<CoursesHelpTopicId, HelpSources>> = {
  restrictions: [
    `${CONTRACT} (L1738-1743, L4066-4129)`,
    'tpi-course@03e1df42:docs/section-restrictions.md (L11-21)',
    `${BACKEND}/CourseSectionService.java (L131-139, teachers always see the section)`,
    `${BACKEND}/restrictions/SectionRestrictionEvaluator.java (L82-84, L96-97)`,
    OWNER,
  ],
  conditions: [
    `${CONTRACT} (L4080-4110, maxItems 10)`,
    `${BACKEND}/restrictions/SectionRestrictionEvaluator.java (L121-135)`,
    OWNER,
  ],
  importMetrics: [
    `${CONTRACT} (L3511-3529)`,
    `${BACKEND}/studentRoster/StudentRosterProcessingService.java (L124-130, header and blank rows are not counted)`,
    OWNER,
  ],
  skippedRows: [
    `${CONTRACT} (L635-636)`,
    `${BACKEND}/studentRoster/StudentRosterProcessingService.java (L33-44, L124-130, L178-212)`,
    `${BACKEND}/studentRoster/RosterDuplicateTracker.java (L41-48)`,
    OWNER,
  ],
  cohortStatus: [
    `${TABS_CONTRACT} (L282-288 activation, L324-333 archive, L5107-5110 statuses)`,
    `${TABS_BACKEND}/enrollment/EnrollmentService.java (L175, enrollment only in an active course)`,
    `${TABS_BACKEND}/courseCohort/ArchivedCohortGuard.java (L13-20, L40, an archived course is read-only)`,
    `${SCREEN}/ui/cohort-professor-header (status badge: Borrador, Activo, Archivado)`,
    TABS_OWNER,
  ],
  studentCohortStatus: [
    'tpi-course@bccb7935:docs/specs/domain-Toggle-Active-Status-SPEC.md (L20-29)',
    `${TABS_BACKEND}/courseCohort/ArchivedCohortGuard.java (L13-20, L40, an archived course is read-only)`,
    `${SCREEN}/pages/course-list-page/course-list-page.component.ts (L531, students only see ACTIVE and ARCHIVED)`,
    `${SCREEN}/ui/cohort-professor-header (status badge for students: Activo, Archivado)`,
    STUDENT_OWNER,
  ],
  sectionVisibility: [
    `${TABS_CONTRACT} (L1693, teaching staff sees every section; L5729-5731 display_in_course_index)`,
    `${TABS_BACKEND}/CourseSectionService.java (L90 hidden unless created visible, L171-181 students only get visible ones)`,
    `${SCREEN}/ui/section-form-modal (switch "Visible para estudiantes", off by default)`,
    TABS_OWNER,
  ],
  studentCourseContent: [
    `${SCREEN}/pages/cohort-general-page/cohort-general-page.component.ts (L173-204 sections, subsections, resources, challenges)`,
    `${SCREEN}/pages/cohort-general-page/general-section-card.component.ts (L239-254 manual completion prerequisite)`,
    `${SCREEN}/pages/cohort-section-detail-page/cohort-section-detail-page.component.ts (L83-101 section detail and completion)`,
    STUDENT_OWNER,
  ],
  lockedSections: [
    `${TABS_CONTRACT} (L1914 manual completion, L5857-5860 LOCKED, L5938-5950 conditions and on_unmet)`,
    `${TABS_BACKEND}/CourseSectionService.java (L178, L207-218 AVAILABLE or LOCKED)`,
    `${SCREEN}/pages/cohort-general-page/general-section-card.component.ts (L248 "Marcar como completada")`,
    TABS_OWNER,
    STUDENT_OWNER,
  ],
  participants: [
    `${TABS_CONTRACT} (L2637 student role is read-only, L2791 professor with write or read-only permission)`,
    `${TABS_BACKEND}/courseCohort/CohortMembershipResolver.java (L31-35, L87-107 who can write)`,
    `${TABS_BACKEND}/enrollment/EnrollmentService.java (L160-161 pending until a professor resolves it)`,
    `${TABS_MIGRATIONS}/V25__create_cohort_participants_view.sql (L10, L40 inactive is WITHDRAWN, record kept)`,
    TABS_OWNER,
  ],
  invitationCode: [
    `${TABS_CONTRACT} (L1617-1622 regenerate, L1649-1655 custom code, L5156-5162 student_number)`,
    `${TABS_BACKEND}/enrollment/EnrollmentService.java (L160-161 roster students are validated, others stay pending)`,
    TABS_OWNER,
  ],
  groups: [
    `${TABS_CONTRACT} (L973, L1039, L1311 groups and memberships of a student)`,
    `${TABS_BACKEND}/courseCohort/CohortGroupService.java (L88-95 active course and unique name, L175-177 used by a restriction)`,
    TABS_OWNER,
  ],
  enrollment: [
    `${TABS_BACKEND}/courseCohort/CohortEnrollmentRules.java (L34 pending and validated hold a place, L59-60 empty bound does not apply)`,
    `${TABS_BACKEND}/enrollment/EnrollmentService.java (L222, L272-273 full course rejects code enrollments)`,
    `${TABS_BACKEND}/courseCohort/CourseCohortConfigurationService.java (L210-215 not below the enrolled students)`,
    TABS_OWNER,
  ],
  invitations: [
    `${TABS_BACKEND}/courseCohort/CohortInvitationRules.java (L21-27 link 1-720 h, default 72; L30-36 alert 1-60 days, default 7)`,
    `${TABS_BACKEND}/invitation/InvitationAlertService.java (L24-30, L77 one email to the professor with the invited students not registered yet)`,
    TABS_OWNER,
  ],
  finalAcademicStatus: [
    `${FINAL_STATUS_BACKEND}/courseCohort/CohortArchiveRules.java (assertEveryEnrollmentHasFinalStatus)`,
    `${FINAL_STATUS_CONTRACT} (setFinalAcademicStatuses, FinalAcademicStatusItem)`,
    `tpi-course@159b903:src/main/resources/db/migration/V6__add_system_parameters.sql (FINAL_ACADEMIC_STATUS)`,
    `${SCREEN}/ui/cohort-final-status-card`,
    'defined by the module team (el equipo del módulo), 2026-11-15',
  ],
  archiveCohort: [
    `${TABS_CONTRACT} (L324-333 archive checks, L1621-1622 an archived course holds no valid code)`,
    `${TABS_BACKEND}/courseCohort/CohortArchiveRules.java (L54-100)`,
    `${TABS_BACKEND}/courseCohort/ArchivedCohortGuard.java (L13-20, L40)`,
    TABS_OWNER,
  ],
  attendancePercent: [
    `${TABS_CONTRACT} (L6702, L6777 absences; a class without entry counts as absent)`,
    `${TABS_BACKEND}/attendance/AttendanceMetrics.java (L57-58 absences and percent)`,
    `${TABS_BACKEND}/attendance/AttendanceHistoryService.java (L209 an open QR class is not counted)`,
    TABS_OWNER,
    STUDENT_OWNER,
  ],
  attendanceStatuses: [
    `${TABS_CONTRACT} (L3263 at most 6 statuses, L6635 unmarked counts as absent)`,
    `${TABS_BACKEND}/attendance/AttendanceSettingsService.java (L37, L243-245, L257-259 tags count as present value, L280, L310 system statuses, L362-364)`,
    TABS_OWNER,
  ],
  absenceAlert: [
    `${TABS_CONTRACT} (L6783 flagged at the threshold)`,
    `${TABS_BACKEND}/attendance/AttendanceMetrics.java (L59-63 count or percent)`,
    'tpi-course@bccb7935:src/main/java/ar/edu/utn/frc/tup/p4/entities/AttendanceSettings.java (L35, L38 defaults 3 and 25 %)',
    `${SCREEN}/pages/attendance/attendance-history-page (the note of each alert is shown to the student)`,
    TABS_OWNER,
  ],
  studentAttendanceHistory: [
    `${TABS_CONTRACT} (L6635 unmarked counts as absent, L6783 flagged at the threshold)`,
    `${TABS_BACKEND}/attendance/AttendanceSettingsService.java (L257-259 tags accompany the mark)`,
    `${SCREEN}/pages/attendance/attendance-student-page/attendance-student-page.component.ts (L81-176 student attendance summary, legend, alert and class table)`,
    STUDENT_OWNER,
  ],
  attendanceRanking: [
    `${TABS_CONTRACT} (L3478-3482)`,
    `${TABS_BACKEND}/attendance/AttendanceRankingService.java (L42, L69-80 best first, shared position, no percent last)`,
    `${TABS_BACKEND}/attendance/AttendanceAccessService.java (L80-86 staff and enabled students)`,
    TABS_OWNER,
    STUDENT_OWNER,
  ],
  qrAttendance: [
    `${TABS_CONTRACT} (L3861-3872 confirm: one student per ticket, closed class, mark already set)`,
    `${TABS_BACKEND}/attendance/QrTokenService.java (L16, L62-81 the code rotates)`,
    'tpi-course@bccb7935:src/main/java/ar/edu/utn/frc/tup/p4/entities/AttendanceSettings.java (L44-50 every 3 to 5 seconds)',
    TABS_OWNER,
  ],
  suspicionAlerts: [
    `${TABS_CONTRACT} (L3773 CONFIRM_PRESENT and SET_ABSENT, L3872 never reject the student)`,
    `${TABS_BACKEND}/attendance/AttendanceAlertService.java (L20, L71-77, L137-144 hidden types are still stored)`,
    TABS_OWNER,
  ],
  studentCourses: [
    `${SCREEN}/ui/student-courses/student-courses.component.ts (L70-105 tabs, layout views and Adventure Mode switch)`,
    `${SCREEN}/pages/course-list-page/course-list-page.component.ts (L520-539 student active and archived courses)`,
    STUDENT_OWNER,
  ],
  studentProgressStaff: [
    `${SCREEN}/pages/staff-student-progress-page/staff-student-progress-page.component.html (L26-54, the sections it draws: progress, attendance by class, practical deliveries and risk)`,
    `${SCREEN}/ui/student-progress-view/student-progress-view.component.html (the sections of the shared view: map, level, economy, grade, attendance and ranking)`,
    'src/app/core/services/permissions.service.ts (L56, viewAttemptEvidence: PROFESSOR only)',
    `${SCREEN}/ui/student-staff-practical/student-staff-practical.component.html (L31-33, the notice shown to whoever cannot open the evidence)`,
    PROGRESS_OWNER,
  ],
  aiStudentAvailableCredits: [
    `${AI_CREDITS_CONTRACT} (balance.available already deducts consumed and reserved; a visible zero is not a block)`,
    AI_OWNER,
  ],
  aiStudentCreditColumns: [
    `${AI_CREDITS_CONTRACT} (allocated includes top-ups; consumed; available deducts consumed and reserved; availability statuses)`,
    `${SCREEN}/data-access/course-ai-credit-context.ts (courseCreditStudentAlert: overspending and the statuses of a course that limits by credits)`,
    'tpi-llm@6df79eed0:app/src/main/java/ar/edu/utn/frc/tup/piv/llm/application/service/gateway/economy/IndividualBudgetInvocation.java (an account opens on the first AI use; only a short pool or no credits block)',
    'defined and approved by the module team (Servicio de LLM / Inteligencia Artificial, llm-service), 2026-10-27',
  ],
  dashboardSummary: [
    `${SCREEN}/pages/cohort-dashboard-page/cohort-dashboard-page.component.html (L22-66 the five blocks: enrollment, attendance, progress, weekly XP and community; L9-21 the filters of student and period)`,
    `${SCREEN}/pages/cohort-dashboard-page/cohort-dashboard-filters.state.ts (L179-199 the period and the student apply to the weekly XP and the attendance of the student; L234 the cohort blocks keep the whole cohort)`,
    `${SUMMARY_COMMUNITY}/services/CohortStatsService.java (L100-116: 404 without a community, NO_DATA without posts, median hidden below the minimum)`,
    `${SUMMARY_COMMUNITY}/dtos/CohortStatsResponse.java (L7-32: the figures of the block; null is never zero)`,
    `${SUMMARY_COURSES_DOC} (L25 generated_at is the moment of the read, L39 enrollment and attendance counts, L23 no data is not zero, L78 average hidden below PAR-18)`,
    `${SUMMARY_ROADMAP}/controllers/CohortDashboardController.java (L62-64 progress and active students, L88-90 weekly XP and active students are null with a small sample)`,
    `${SUMMARY_ROADMAP}/services/dashboard/DashboardProperties.java (L8-13 minimum sample)`,
    SUMMARY_OWNER,
    'updated by Bruno Gianoli (Backoffice), 2026-10-27',
  ],
  myAiCredits: [
    `${AI_CREDITS_CONTRACT} (STUDENT reads GET /me/ai-consumption without USD; available deducts consumed and reserved; credits are a budget, not money)`,
    'defined and approved by the module team (Servicio de LLM / Inteligencia Artificial, llm-service), 2026-10-27',
  ],
  streakChanges: [
    'tpi-course@941152ab:src/main/java/ar/edu/utn/frc/tup/p4/controllers/CourseCohortStreakSettingsApi.java (L87 the last save wins; new values apply to attempts graded from then on; paid bonuses and boosts do not change)',
    'tpi-course@941152ab:src/main/java/ar/edu/utn/frc/tup/p4/services/courseCohort/StreakSettings.java (L195-203 each streak adds its own XP boost)',
    `${SCREEN}/ui/cohort-streak-settings-editor/cohort-streak-settings-editor.component.html`,
    'defined by the module team (Courses), 2026-11-04',
  ],
  streakDailyGoal: [
    'tpi-course@941152ab:src/main/java/ar/edu/utn/frc/tup/p4/services/courseCohort/StreakSettings.java (L121-130 distinct challenges passed in the day pay the bonus once; the streak of days uses the target even when the goal pays nothing)',
    `${SCREEN}/ui/cohort-streak-settings-editor/cohort-streak-settings-editor.component.html`,
    'defined by the module team (Courses), 2026-11-04',
  ],
  streakDailyStreak: [
    'tpi-course@941152ab:src/main/java/ar/edu/utn/frc/tup/p4/services/courseCohort/StreakSettings.java (L139-150 day rule and minimum days before the daily bonus; L195-203 boost = min(max, floor(length / every) * step), zero turns it off)',
    'tpi-engine-challenge@ff4ec7bc:src/main/java/ar/edu/utn/frc/tup/p4/attempts/service/StreakCalculator.java (L84-89 boost formula; L180-184 the boost uses the whole streak length, not gated by the minimum)',
    'tpi-engine-challenge@ff4ec7bc:src/main/java/ar/edu/utn/frc/tup/p4/attempts/service/StreakService.java (L342 the minimum days gate only the daily bonus)',
    `${SCREEN}/ui/cohort-streak-settings-editor/cohort-streak-settings-editor.component.html`,
    'defined by the module team (Courses), 2026-11-04',
  ],
  streakChallengeStreak: [
    'tpi-course@941152ab:src/main/java/ar/edu/utn/frc/tup/p4/services/courseCohort/StreakSettings.java (L161-170 a failed attempt resets it; from the minimum it pays on every passed attempt; L195-203 boost formula)',
    'tpi-engine-challenge@ff4ec7bc:src/main/java/ar/edu/utn/frc/tup/p4/attempts/service/StreakCalculator.java (L212-223 distinct challenges back to the last failed attempt, no day logic; L180-184 the boost uses the whole streak)',
    'tpi-engine-challenge@ff4ec7bc:src/main/java/ar/edu/utn/frc/tup/p4/attempts/service/StreakService.java (L371 the minimum challenges gate only the bonus)',
    `${SCREEN}/ui/cohort-streak-settings-editor/cohort-streak-settings-editor.component.html`,
    'defined by the module team (Courses), 2026-11-04',
  ],
  streakTimezone: [
    'src/app/core/format/platform-time-zone.ts (PLATFORM_TIME_ZONE, the single zone of the platform)',
    `${SCREEN}/data-access/course-streaks.view.ts (streakSettingsPayload always sends the zone of the platform)`,
    `${SCREEN}/ui/cohort-streak-settings-editor/cohort-streak-settings-editor.component.html`,
    'defined by the module team (Courses), 2026-11-16',
  ],
};
