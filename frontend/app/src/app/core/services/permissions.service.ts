import { Injectable, inject } from '@angular/core';

import { Role } from '../models/auth.model';
import { UserCapabilitiesService } from './user-capabilities.service';
import { TokenStoreService } from './token-store.service';

/**
 * The whole authorization policy of the UI, in one table.
 *
 * Capabilities are named after what a person may DO, never after who they
 * ARE: `manageUsers` survives a new role being added to the platform,
 * `isAdmin() || isGestor()` scattered across templates does not. Route guards
 * and templates read the same capability name, so a rule cannot drift between
 * the route that is reachable and the link that offers it.
 *
 * Hiding a control is UX, not authorization — same caveat as gates.guard.ts.
 * Anyone can unhide a button from the devtools; the backend is what enforces
 * this on every request.
 */
const RULES = {
  requestWhitelist: ['PROFESSOR'],
  /**
   * "Mis keys de IA": the personal API keys of a teacher (llm-service `/me/provider-credentials`
   * answers a teacher role or GESTOR, never an ADMIN).
   */
  managePersonalAiKeys: ['PROFESSOR', 'GESTOR'],
  /**
   * "Mi key de IA": the student's own assistant key (llm-service `/me/assistant-key`,
   * `llm.assistant-key.manage`, legacy role STUDENT). A teacher uses `managePersonalAiKeys` instead.
   */
  manageOwnAssistantKey: ['STUDENT'],
  /**
   * The course policy for student keys and the status of the students' keys
   * (`/courses/{courseId}/student-key-policy` and `/student-keys`,
   * `llm.student-key-policy.manage`): PROFESSOR, GESTOR and ADMIN.
   */
  manageStudentKeyPolicy: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /**
   * Practical authoring uses the service's own write code. PROFESSOR and GESTOR are the outage
   * fallback (F-09): a GESTOR is not global for content, the screen still asks Courses for an active
   * teaching assignment in the cohort and the Motor refuses a copy without one. A ready capability
   * snapshot also lets ADMIN author when its pack contains that grant. The course question bank uses
   * `readTheoreticalBank`, independently of the practical payload service's authoring rule.
   */
  authorChallenges: ['PROFESSOR', 'GESTOR'],
  /**
   * The course question bank (theoretical-challenge#204): `item.read`. PROFESSOR and GESTOR are
   * the outage fallback; ADMIN is offered it when the effective capability snapshot grants it.
   */
  readTheoreticalBank: ['PROFESSOR', 'GESTOR'],
  /** Create, edit, import and categorize course bank items (`theoretical-challenge.item.write`). */
  writeTheoreticalBank: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /** Edit section settings (`course.section-settings.write`). */
  writeSectionSettings: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /** Select or refresh a repository (`course.content-repository.write`). */
  writeContentRepository: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /**
   * Generating a one-use local Git command (`git-local/authorizations`). It has its own
   * `practical-challenge.git-authorization.write` code: authoring the challenge is not enough.
   */
  manageChallengeGitAuthorizations: ['PROFESSOR'],
  /**
   * Reading one's own personal Git credentials in the profile
   * (`practical-challenge.git-authorization.read`, legacy PROFESSOR). Issuing a key stays with
   * `manageChallengeGitAuthorizations`; this read code never opens a mutation.
   */
  viewPersonalGitCredentials: ['PROFESSOR'],
  /**
   * "Acceso para agentes (MCP)": the professor's personal access tokens for AI agents
   * (users-service `/auth/agent-tokens`). The backend asks for the PROFESSOR role in code and an
   * organization; there is no permission code, so the role table decides.
   */
  manageAgentAccess: ['PROFESSOR'],
  /**
   * The variant pool of a base challenge: adding a variant and editing one (`practical-challenge.challenge.write`,
   * the same write code as `authorChallenges`). It stays PROFESSOR on this change: F-09 only opens
   * challenge authoring to a GESTOR with an active teaching assignment.
   */
  manageChallengeVariants: ['PROFESSOR'],
  /** Listing the pool rows (`practical-challenge.challenge.read`); a read-only teacher of the cohort may read them. */
  readChallengeVariants: ['PROFESSOR'],
  /**
   * Recalculating the grades of a challenge row after its grading plan changed (preview, start and conflict
   * decisions). The recalculation controller requires `practical-challenge.rubric.read` on the class and
   * `practical-challenge.rubric.write` on the starts and the decisions, so the write code is the one offered; the
   * backend's edit rule then decides per challenge row, as for the variants.
   */
  recalculateGrades: ['PROFESSOR'],
  /**
   * The retest of the submitted attempts after the tests or the rubric of a challenge changed
   * (`/assessment/challenges/{id}/retest-*`: `practical-challenge.regrade.read` to read, `.regrade.write` to ask,
   * `.grade-adjustment.write` to confirm, legacy PROFESSOR). The backend then applies the cohort rule: a teacher of
   * the cohort reads, a professor or coordinator of the cohort acts, a read-only teacher gets 403 on the writes.
   */
  retestAttempts: ['PROFESSOR'],
  /**
   * The turn and step budget of the assistant per challenge (`GET|PUT /challenges/{id}/assistant-usage-budget`,
   * `practical-challenge.rubric.read` and `.write`, legacy PROFESSOR), the same codes as the token caps beside it.
   */
  readAssistantUsageBudget: ['PROFESSOR'],
  editAssistantUsageBudget: ['PROFESSOR'],
  readBugFixBaseline: ['PROFESSOR'],
  runBugFixBaseline: ['PROFESSOR'],
  readRefactoringBaseline: ['PROFESSOR'],
  runRefactoringBaseline: ['PROFESSOR'],
  /**
   * Read-only challenge preview: `GET /challenges/{id}/preview` asks `engine-challenge.challenge.read`,
   * which the PROFESSOR, GESTOR and ADMIN packs hold.
   */
  previewChallenges: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /**
   * The Motor challenge pool a roadmap node picks from (roadmap `challenge-pool`). The catalogue
   * code is `roadmap.challenge-pool.read`, the same one `ChallengePoolController` requires; the
   * role stays as the fallback for a snapshot that has not loaded. Students never ask for it.
   */
  readChallengePool: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /** Correcting attempts stays with the professor even when staff may author challenges. */
  correctAttempts: ['PROFESSOR'],
  /** Cancelling an open attempt is a compensating action of the professor or an administrator. */
  annulAttempts: ['PROFESSOR', 'ADMIN'],
  /**
   * Theoretical quizzes and their queues are of the course: `content.read`, `correction.read` and
   * `integrity.read` are held by PROFESSOR, GESTOR and ADMIN (tpi-theoristcal-challenge#149); the
   * course role (read-only or not) is decided by Courses and the front asks the cohort context.
   */
  readTheoreticalChallenges: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /** Compose, edit, restore and re-score a quiz: `content.write`; the snapshot can grant it to ADMIN. */
  writeTheoreticalQuizzes: ['PROFESSOR', 'GESTOR'],
  /** Correct, rectify and resolve appeals: `correction.write` and a PROFESSOR of the course; GESTOR and ADMIN get 403. */
  correctTheoreticalAnswers: ['PROFESSOR'],
  /** Deciding on or contacting about an integrity alert: `integrity.write`, PROFESSOR only. */
  resolveTheoreticalIntegrity: ['PROFESSOR'],
  /**
   * The AI question generator and the review of its drafts (llm-service `llm.generation.write`).
   * Its own capability code and the course's bank write permission control ready snapshots;
   * PROFESSOR is the outage fallback.
   */
  generateQuestions: ['PROFESSOR'],
  /** Answering an own theoretical attempt (`theoretical-challenge.attempt.write`, STUDENT pack). */
  answerTheoreticalAttempts: ['STUDENT'],
  /** The review of an own submitted theoretical attempt (`theoretical-challenge.attempt.read`, STUDENT pack). */
  reviewOwnTheoreticalAttempts: ['STUDENT'],
  /** The catalogue management entry of a course in the market hub (picker and manage screens). */
  manageCourseCatalog: ['PROFESSOR'],
  editCourseCatalog: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /** Creating a subject (course base): Course answers POST `/course/course-base` to GESTOR and ADMIN. */
  createSubject: ['GESTOR', 'ADMIN'],
  /** Read-only staff directory access can also be granted by the Users permission catalogue. */
  readUsers: ['ADMIN', 'GESTOR'],
  manageUsers: ['ADMIN', 'GESTOR'],
  /**
   * Entering `/admin` at all: the same set as `manageUsers` (develop guards the parent route with
   * it). A PROFESSOR pack holds Backoffice read codes too, but has no section to open there.
   */
  openBackoffice: ['ADMIN', 'GESTOR'],
  /**
   * The roadmap builder and the progress of a group (`/roadmap/teacher`): the staff that edits a
   * roadmap (`roadmap.graph.write`). The STUDENT pack lacks it, so a typed URL leads nowhere.
   */
  editRoadmap: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  createStaffInvitations: ['ADMIN', 'GESTOR'],
  createUsers: ['ADMIN'],
  inviteUsers: ['ADMIN', 'GESTOR'],
  manageWhitelist: ['ADMIN', 'GESTOR'],
  resolveWhitelistRequests: ['ADMIN', 'GESTOR'],
  /**
   * The "whole platform" mode of the Backoffice (home KPIs, report builder scope, dashboards): the
   * organization-wide report scope (`backoffice.org-reports.read`). The GESTOR pack holds the code
   * too, but develop gives that scope to ADMIN only, so the role must hold as well.
   */
  editGlobalConfig: ['ADMIN'],
  /**
   * The period report of the signed-in organization (Backoffice `POST /reports/exports` with
   * `ORGANIZATION_SUMMARY`, `backoffice.org-reports.read`). The organization comes from the token,
   * so a platform account never gets it. The GESTOR pack holds the code, but develop gives the
   * organization-wide report scope to ADMIN only, so the role must hold as well.
   */
  exportOrganizationSummary: ['ADMIN'],
  /** Organization parameters (backend `backoffice.parameter.read`; PROFESSOR may read too). */
  readParameters: ['ADMIN'],
  /** Writing parameters and their definitions; the parameters page is read-only without it. */
  manageParameters: ['ADMIN'],
  /** System settings: only the write has a code (reads are open to any signed-in account). */
  manageSystemSettings: ['ADMIN'],
  /**
   * Entering the settings screen: its owner writes SYS settings, and the organization Git grant
   * opens the same screen with only the Git fieldset visible. The page, not this capability,
   * decides which sections each grant may change.
   */
  openSystemSettings: ['ADMIN'],
  /**
   * The GitHub installation of the person's own organization (`backoffice.git.write`, scoped to
   * the organization). It has no role fallback: only the granted code opens it, so a platform
   * account or an ADMIN without the grant gets nothing.
   */
  manageOrganizationGit: [],
  /**
   * The git-link onboarding switch of the person's own organization (`git_link_required`, Users,
   * `users.organization.write`). The ADMIN of the organization holds it; a platform account has no
   * organization, so it never gets it.
   */
  manageOrganizationGitLinkSettings: ['ADMIN'],
  /** The mascot of the signed-in organization (`users.organization.write`). */
  manageOrganizationMascotSettings: ['ADMIN'],
  /** The maximum of trusted devices of the signed-in organization. */
  manageOrganizationTrustedDevices: ['ADMIN'],
  /**
   * Organization alerts and the manual alerts list. Backoffice reads both with organization-wide
   * scope (`ReportScopeResolver`), which only ADMIN and GESTOR get: a PROFESSOR holds
   * `backoffice.alerts.read` for the notices of the courses they teach and gets 403 here.
   */
  viewAlerts: ['ADMIN', 'GESTOR'],
  /**
   * Sending a manual notice to students (`POST /reports/alerts/manual`, `backoffice.alerts.write`).
   * The backend lets ADMIN and PROFESSOR through (`legacyRoles`) and checks that the teacher
   * teaches the course, so the button only shows to the accounts that can use it.
   */
  sendStudentNotices: ['ADMIN', 'PROFESSOR'],
  /**
   * The administrative audit history (Backoffice `GET /backoffice/audit`, `backoffice.audit.read`,
   * organization scope, ADMIN pack). It used to ride on the platform access capability, which never
   * holds inside an organization.
   */
  readAdministrativeAudit: ['ADMIN'],
  /**
   * The users and access history (users-service `GET /users/admin/audit`, `users.audit.read`,
   * organization scope, ADMIN pack). Its own code: a pack with only the Backoffice one gets 403.
   */
  readUsersAudit: ['ADMIN'],
  /** Alert thresholds: even reading them needs the write code (`AlertThresholdController`). */
  manageAlertThresholds: ['ADMIN'],
  /**
   * The platform KPI board (CSAT). The export asks the ADMIN role in code (`hasRole('ADMIN')`),
   * so the PROFESSOR pack that holds `backoffice.csat.read` would only get 403s.
   */
  viewPlatformKpis: ['ADMIN'],
  /**
   * The aggregates of every course of the organization in the Backoffice overview (Backoffice
   * `GET /reports/platform/overview`, `backoffice.overview.read`, legacy role ADMIN).
   */
  viewPlatformOverview: ['ADMIN'],
  /** Academic summary across all courses of the organization. */
  viewAcademicSummary: ['ADMIN'],
  /** The dynamic report builder and its exports. */
  useReportBuilder: ['ADMIN'],
  /**
   * Saving, editing and deleting report templates (`/reports/templates`,
   * `backoffice.reports.write`). The builder opens with the read code, which the PROFESSOR pack
   * holds without the write one.
   */
  saveReportTemplates: ['ADMIN'],
  /**
   * The notification trigger catalogue (`/notifications/admin/notification-triggers`). Its code,
   * `notifications.triggers.write`, is only in the platform pack, and a platform account never
   * enters `/admin`: no role falls back to it, so only an explicit grant opens the screen.
   */
  manageNotificationTriggers: [],
  /** AI monitoring: providers/credentials, evaluator models, consumption, calibration, rubrics. */
  viewAiProviders: ['ADMIN'],
  viewAiModels: ['ADMIN'],
  viewAiConsumption: ['ADMIN'],
  viewAiCalibration: ['ADMIN'],
  /** Institutional cases require their own read/write codes and the backend conditional legacy ADMIN gate. */
  viewInstitutionalGoldenSet: ['ADMIN'],
  manageInstitutionalGoldenSet: ['ADMIN'],
  /**
   * Institutional rubric templates (`/admin/rubric-templates`: `llm.rubric-template.read` to list,
   * `llm.rubric-template.write` to change). The service also asks the human ADMIN role, so both must hold.
   */
  viewAiRubricTemplates: ['ADMIN'],
  /**
   * Building the institutional rubric with the teacher's flow (`/admin/rubric-authoring/*`, llm-service
   * P8): only `llm.rubric-template.write`, so a read-only admin sees the hub and cannot start it.
   */
  authorInstitutionalRubric: ['ADMIN'],
  /**
   * Writing the global AI providers, the evaluator models and the global key funds. llm-service
   * asks the human ADMIN role AND `llm.provider.write` / `llm.catalog.write` /
   * `llm.consumption.write`. The ADMIN pack holds `llm.catalog.write` (tpi-users V202), so the
   * organization ADMIN also writes the function policies; the actions stay hidden without the code.
   */
  manageAiProviders: ['ADMIN'],
  manageAiModels: ['ADMIN'],
  manageAiFunds: ['ADMIN'],
  /**
   * Setting the student credit budget of a course (LLM `PUT /admin/courses/{cohort}/ai-budget`,
   * `llm.budget-admin.write`, legacy role ADMIN). The front requires both the role and the code, like the other admin
   * writes; the service itself checks the code alone for a person.
   */
  manageCourseAiBudget: ['ADMIN'],
  /**
   * Credit economy V2 of a course (llm-service `/v2/credits/courses/{cohort}`, see
   * `credit-economy-authorization.md` of tpi-llm). The checkpoint, the readiness and the MANAGED
   * activation take `llm.budget-admin.write` with the ADMIN role. Every funding operation asks its own
   * `llm.funding-*` capability on top: Identity may not grant them yet, and then the service answers
   * 403 to everyone, so the screens say which one is missing instead of offering the operation.
   */
  manageCourseCreditEconomy: ['ADMIN'],
  /** Funding sources, limits and the institutional position (`llm.funding-origin.read`). */
  readCourseCreditFunding: ['ADMIN'],
  /** Approving or rejecting a teacher contribution (`llm.funding.approve`). */
  approveCourseCreditFunding: ['ADMIN'],
  /** Freezing, reviewing, reactivating or substituting a backing (`llm.funding-backing.write`). */
  backCourseCreditFunding: ['ADMIN'],
  /** The cohort contribution limit (`llm.funding-limits.write`). */
  limitCourseCreditFunding: ['ADMIN'],
  /** The institutional contribution total (`llm.funding-admin.write`). */
  contributeCourseCreditFunding: ['ADMIN'],
  /**
   * A teacher asking to back a course with a personal key, and reading their own requests
   * (`llm.funding.request`). The screen also needs write membership in the cohort.
   */
  requestCourseCreditFunding: ['PROFESSOR'],
  /**
   * Starting an institutional calibration run: `llm.calibration-admin.write` plus the human ADMIN role
   * (`requireHumanAdmin`). PROFESSOR holds the code and still gets 403, so both are required.
   */
  startInstitutionalCalibration: ['ADMIN'],
  /**
   * Publishing/scheduling terms-of-service versions (Users `/admin/legal/terms-versions`:
   * `users.legal-terms.read` to list, `users.legal-terms.write` to change). The terms are
   * platform-wide, so this is a platform capability (in `PLATFORM_CAPABILITIES`): a platform
   * account holding the codes gets it and an organization session never does. The role table
   * entry only completes the record; a platform account has no usable role.
   */
  manageTerms: ['ADMIN'],
  /**
   * Course calibration (Curso → IA → Calibración). llm-service asks the code and, besides, that
   * the person teaches the course (`requireCourseTeacher` to read, `requireCourseMutation` to
   * write, never on an archived cohort): the screens also check `canWrite` of the cohort. An ADMIN
   * enters a cohort as a read-only teacher and its pack has none of the write codes.
   */
  viewCourseCalibration: ['PROFESSOR', 'ADMIN'],
  readCourseRubrics: ['PROFESSOR', 'ADMIN'],
  readCourseGoldenSets: ['PROFESSOR', 'ADMIN'],
  /** Writing a rubric of the course: the prompt and the copy-and-paste template. */
  authorCourseRubric: ['PROFESSOR'],
  /** Completing authoring also saves golden cases and starts calibration. */
  createCourseRubric: ['PROFESSOR'],
  /** Writing the test cases of the course; the confirmation of a rubric asks it as well. */
  writeCourseGoldenSets: ['PROFESSOR'],
  /** Platform AI proposals, the confirmation that saves and calibrates, and launching a run. */
  startCourseCalibration: ['PROFESSOR'],
  /** The AI-governance console; the permission snapshot determines who currently receives alerts. */
  viewIaGovernanceAlerts: ['PROFESSOR', 'ADMIN'],
  /**
   * The teacher panel of one course in the Backoffice paths (`/admin/reports/teacher`): Backoffice
   * `GET /reports/courses/{id}/teacher` is `@RequirePermission(backoffice.reports.read,
   * legacyRoles = {ADMIN, PROFESSOR, GESTOR})`. The front only opens the door: the Backoffice asks
   * T02 whether the caller is staff of that course (403 when not) and its row-level security keeps
   * the rest out. The role table keeps develop's ADMIN and PROFESSOR; with the snapshot ready, any
   * pack holding the code reads it. The panel is a screen of the course staff: an account carrying
   * the ADMIN role never enters it (`openTeacherPanel` is closed to it) and reads its courses from
   * the academic summary instead.
   */
  viewTeacherPanel: ['ADMIN', 'PROFESSOR'],
  /**
   * The teacher panel as a tab of the course (`courses/:cohortId/teacher-panel`): the same endpoint
   * and code as `viewTeacherPanel`, offered to the staff of the course. The route also asks the
   * teaching membership of the cohort, and the Backoffice asks T02 again on every read. An ADMIN is
   * left out of the tab (`NOT_FOR_ADMIN_ROLE`), as of every other door to the panel: it enters any
   * course of its organization as a read-only professor and holds the code too.
   */
  viewCourseTeacherPanel: ['PROFESSOR', 'GESTOR'],
  /**
   * The teacher panel of every course of the organization together (Backoffice
   * `GET /reports/platform/teacher`, `backoffice.org-reports.read`, legacy role ADMIN). A PROFESSOR
   * only ever sees their own courses; the GESTOR pack holds the code but develop gives the
   * organization-wide report scope to ADMIN only, so the role must hold as well. An ADMIN no longer
   * reaches it: the entry to the panel (`openTeacherPanel`) is closed to that role.
   */
  viewPlatformTeacherPanel: ['ADMIN'],
  /**
   * Entering the teacher panel without a course (`/admin/reports/teacher` and its menu entry): the
   * panel of one course (`viewTeacherPanel`) or the one of every course together
   * (`viewPlatformTeacherPanel`). Never decided on its own: `can()` asks those two, so the code and
   * the role of each stay the single source and an ADMIN that only holds the aggregate code is not
   * left without the panel it can read. A course (`reports/teacher/:courseId`) asks this entry and
   * `viewTeacherPanel` too. This role table is only their union. Closed to the ADMIN role
   * (`NOT_FOR_ADMIN_ROLE`): the panel is a screen of the PROFESSOR and the GESTOR.
   */
  openTeacherPanel: ['ADMIN', 'PROFESSOR'],
  /**
   * The badge catalogue of a course (roadmap `/courses/{id}/badges`, `roadmap.badges.read`). The
   * GESTOR pack holds no badge code, so a GESTOR acting as teacher would only get 403s.
   */
  manageBadges: ['PROFESSOR', 'ADMIN'],
  /**
   * Who contributed to a course goal (market `/goals/{id}/contributors`,
   * `market.goal-contributors.read`): PROFESSOR and ADMIN only, the GESTOR pack lacks the code.
   */
  readGoalContributors: ['PROFESSOR', 'ADMIN'],
  /**
   * Community numbers of the cohort summary tab (Community `GET /cohorts/{id}/stats`,
   * `community.audit.read`, staff of the cohort). The PROFESSOR, GESTOR and ADMIN packs hold the
   * code, the same roles that are offered the tab.
   */
  readCohortCommunityStats: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /**
   * Risk levels and approval of the cohort summary tab (Backoffice
   * `GET /reports/courses/{id}/teacher`, `backoffice.reports.read`, legacy roles ADMIN and
   * PROFESSOR).
   */
  readCohortRiskSummary: ['PROFESSOR', 'ADMIN'],
  /**
   * CSAT and NPS of the cohort summary tab (Backoffice `GET /reports/courses/{id}/kpis`,
   * `backoffice.csat.read`, legacy roles ADMIN and PROFESSOR).
   */
  readCohortSurveyKpis: ['PROFESSOR', 'ADMIN'],
  /**
   * Free-text comments of the cohort survey in the summary tab (Courses
   * `GET /course-cohorts/{id}/survey/analytics/comments`, `course.surveys.read`, legacy roles ADMIN,
   * GESTOR and PROFESSOR). Courses also asks a staff membership of the cohort, except to an ADMIN.
   */
  readCohortSurveyComments: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /**
   * AI tutor usage of the cohort summary tab (LLM `GET /courses/{cohort}/ai-consumption`,
   * `llm.budget.read`, legacy roles ADMIN, GESTOR and PROFESSOR).
   */
  readCohortAiConsumption: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /**
   * Approval, score distribution and challenge difficulty of the cohort summary tab. Computed from
   * Motor's `POST /courses/{id}/grades/matrix` (`engine-challenge.grade-roster.read`, legacy roles
   * PROFESSOR, ADMIN and GESTOR), plus the Roadmap graph and the Courses roster the gradebook
   * already reads. Re-check it when the block moves to `grades/summary` (E1).
   */
  readCohortGradesSummary: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /**
   * Practical deliveries, late ones and tutor usage of the cohort summary tab (Prácticos
   * `GET /courses/{id}/attempts/summary`, `practical-challenge.course-attempt-summary.read`, legacy
   * roles PROFESSOR, ADMIN and GESTOR).
   */
  readCohortPracticalSummary: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /** The own item inventory of a course (Accounting `/me/items` authorizes STUDENT by role). */
  viewOwnInventory: ['STUDENT'],
  /**
   * The wallet of Economía (`/accounting`): it lists the student's own enrollments
   * (`course.enrollment.self`) and balances, so no staff role can open it.
   */
  viewOwnWallet: ['STUDENT'],
  /** The surveys a student answers after a course closes (`course.surveys.respond`). */
  respondSurveys: ['STUDENT'],
  /** Roadmap POST /nodes/{nodeId}/read requires roadmap.student-progress.write; ADMIN has no own progress. */
  markContentRead: ['STUDENT'],
  /** Own attempt history, matching the engine's student-only endpoint. */
  viewOwnAttempts: ['STUDENT'],
  /**
   * Evidence review of an attempt: summary, timeline and flags (CON-200, DSH-001).
   *
   * Only PROFESSOR: it matches the backend gate exactly, since
   * `EvidenceReadController` is annotated `hasRole('PROFESSOR')`. GESTOR and
   * ADMIN are specified readers in `EvidenceAccessPolicy` but the controller
   * does not honour them yet; add them here once it does.
   */
  viewAttemptEvidence: ['PROFESSOR'],
  /**
   * Automatic grading step configuration of a practical challenge (HU-8.1-T7).
   *
   * Only PROFESSOR: matches the Sandbox teacher gate (`app.security.roles.teacher`,
   * default PROFESSOR) of `GET /api/sandbox/grading/profiles` exactly. ADMIN is
   * not included because the Sandbox endpoint answers 403 to an ADMIN (O1).
   */
  configureAutoGrading: ['PROFESSOR'],
  /** Cohort reads backed by effective Courses permissions and the cohort membership context. */
  readCourseContent: ['PROFESSOR', 'GESTOR', 'STUDENT', 'ADMIN'],
  publishInteractiveHtml: ['PROFESSOR', 'GESTOR'],
  readCourseAttendance: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  configureCohortParameters: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /** Cohorts available to the current person; ADMIN access is granted by its organization scope. */
  listOwnCohorts: ['GESTOR', 'PROFESSOR', 'STUDENT', 'ADMIN'],
  /** Attempts by student per course/challenge: visible only to professors and admins. */
  viewCourseAttempts: ['PROFESSOR', 'ADMIN'],
  /**
   * The course of the teacher panel picked from a list: T02 `/course-cohorts/me` answers these
   * roles, and lists every non-deleted cohort to an ADMIN (`listCohortsForAdmin`).
   */
  pickTeacherPanelCourse: ['GESTOR', 'PROFESSOR', 'STUDENT', 'ADMIN'],
  /** One cohort read by id; ADMIN must also hold the organization-wide read scope. */
  readCohortById: ['GESTOR', 'PROFESSOR', 'STUDENT', 'ADMIN'],
  /** Course cohort scope permissions used by Courses for users without a cohort assignment. */
  readAnyCohort: ['ADMIN'],
  manageAnyCohort: ['GESTOR', 'ADMIN'],
  manageAnyCohortParticipants: ['GESTOR', 'ADMIN'],
  manageAnyCohortGroups: ['GESTOR', 'ADMIN'],
  inviteProfessorsToAnyCohort: ['GESTOR', 'ADMIN'],
  writeAnyCohortContent: ['ADMIN'],
  changeAnyCohortLifecycle: ['GESTOR', 'ADMIN'],
  archiveAnyCohort: ['ADMIN'],
  createCourseCohort: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /** Attendance mutation permission; ADMIN access also requires the cohort content scope. */
  writeCourseAttendance: ['PROFESSOR', 'GESTOR', 'ADMIN'],
  /**
   * The ingestion monitor and the light read of every source's freshness (T12
   * `GET /reports/health/freshness`, `/reports/ingestion/**`). The backend serves them to the
   * organization ADMIN: the counters are platform-wide, failures and events are the organization's.
   */
  followSourcesFreshness: ['ADMIN'],
  editUsers: ['ADMIN', 'GESTOR'],
  manageUserRoles: ['ADMIN', 'GESTOR'],
  managePlatformOrganizations: ['ADMIN'],
  readPlatformOrganizations: ['ADMIN'],
  /**
   * The period report of any organization from its platform detail (T12
   * `POST /platform/organizations/{id}/summary-exports`, `backoffice.platform-org-reports.read`).
   */
  exportPlatformOrganizationSummary: ['ADMIN'],
  createPlatformOrganization: ['ADMIN'],
  suspendPlatformOrganization: ['ADMIN'],
  /** The pack, access and email-domain codes below are held by the ADMIN pack only. */
  readOrganizationPacks: ['ADMIN'],
  manageOrganizationPacks: ['ADMIN'],
  readOrganizationAccess: ['ADMIN'],
  manageOrganizationAccess: ['ADMIN'],
  readOrganizationEmailDomains: ['ADMIN'],
  manageOrganizationEmailDomains: ['ADMIN'],
  /** Aggregated user statistics of the organization (`users.stats.read`). */
  viewUserStats: ['ADMIN', 'GESTOR'],
  /** Aggregated user statistics across organizations (`platform.user-stats.read`). */
  viewPlatformUserStats: [],
  /** Organization-wide economy dashboard (`accounting.economy.read`). */
  viewOrganizationEconomy: ['ADMIN'],
  /** Economy of one cohort (`accounting.cohort-economy.read`). */
  viewCohortEconomy: ['ADMIN', 'PROFESSOR', 'GESTOR'],
  /** Aggregated course statistics (`course.stats.read`). */
  viewCourseStats: ['ADMIN', 'GESTOR'],
  /** Settling ended auctions by hand (`market.auction-settlement.write`). */
  settleAuctions: ['ADMIN'],
  readPlatformAccounts: ['ADMIN'],
  managePlatformAccounts: ['ADMIN'],
  readPlatformAccess: ['ADMIN'],
  managePlatformAccess: ['ADMIN'],
  managePlatformPacks: ['ADMIN'],
  /** Editing the platform-wide base packs (`platform.base-packs.write`). */
  manageBasePacks: ['ADMIN'],
  managePlatformOrganizationDomains: ['ADMIN'],
  /**
   * The help chatbot manuals screen (`/platform/help-manuals`): a global catalog of one PDF per
   * audience, managed only from the platform console. The manuals belong to no organization, so
   * this is a platform capability.
   */
  manageHelpManuals: ['ADMIN'],
  /**
   * The help chatbot (`POST /llm/v1/help/chat`). llm-service answers every audience with its own
   * manual, and 403s a person with none of the four `llm.help-*.read` grants.
   */
  useHelpChat: ['STUDENT', 'PROFESSOR', 'GESTOR', 'ADMIN'],
} satisfies Record<string, Role[]>;

export type Capability = keyof typeof RULES;

const PLATFORM_CAPABILITIES: readonly Capability[] = [
  'managePlatformOrganizations',
  'readPlatformOrganizations',
  'exportPlatformOrganizationSummary',
  'createPlatformOrganization',
  'suspendPlatformOrganization',
  'readPlatformAccounts',
  'managePlatformAccounts',
  'readPlatformAccess',
  'managePlatformAccess',
  'managePlatformPacks',
  'manageBasePacks',
  'managePlatformOrganizationDomains',
  'viewPlatformUserStats',
  'manageTerms',
  'manageHelpManuals',
];

/**
 * Capabilities whose backend checks the role in code on top of the permission: the snapshot alone
 * would open them to a role the service still rejects, so both must hold.
 */
const ROLE_BOUND_CAPABILITIES: readonly Capability[] = [
  'openSystemSettings',
  'managePersonalAiKeys',
  // The student endpoints also ask for the STUDENT role in code; a teacher must not be offered them.
  'manageOwnAssistantKey',
  'manageStudentKeyPolicy',
  'manageAiProviders',
  'manageAiModels',
  'manageAiFunds',
  'startInstitutionalCalibration',
  'viewAiRubricTemplates',
  'authorInstitutionalRubric',
  'editGlobalConfig',
  'viewAlerts',
  'viewPlatformKpis',
  'viewPlatformTeacherPanel',
  'exportOrganizationSummary',
  // `/me/items` is authorized by the STUDENT role; a catalogue snapshot must not hide it.
  'viewOwnInventory',
  // `requireCorrector` asks for the PROFESSOR role of the course on top of `correction.write`.
  'correctTheoreticalAnswers',
  'resolveTheoreticalIntegrity',
  // The annulment endpoint also asks for the PROFESSOR/ADMIN legacy role in code.
  'annulAttempts',
  // The generator needs the own cohorts and the bank, which an ADMIN does not reach (see RULES).
  'generateQuestions',
];

/**
 * Capabilities that are the union of others: they have no code or role rule of their own, so a
 * change to a delegate reaches them too.
 */
const COMPOSED_CAPABILITIES: Partial<Record<Capability, readonly Capability[]>> = {
  openTeacherPanel: ['viewTeacherPanel', 'viewPlatformTeacherPanel'],
};

/**
 * Capabilities the backend gates on the ADMIN role only for accounts that still carry legacy
 * roles; a role-less human is decided by the permission snapshot alone.
 */
const ADMIN_WHEN_LEGACY_ROLES: readonly Capability[] = [
  'viewInstitutionalGoldenSet',
  'manageInstitutionalGoldenSet',
];

/**
 * Capabilities closed to an account carrying the ADMIN role, whatever its codes: the screen is for
 * the staff of a course (the PROFESSOR and the GESTOR), and an ADMIN reads its courses from the
 * academic summary. It covers both doors to the teacher panel: the course tab and the entry of the
 * Backoffice (`openTeacherPanel`, checked before its delegates, which the routes of the panel ask).
 * The capabilities the panel reads inside stay as they are. A role-less account is decided by the
 * permission snapshot, as everywhere else.
 */
const NOT_FOR_ADMIN_ROLE: readonly Capability[] = ['viewCourseTeacherPanel', 'openTeacherPanel'];

/** Write capabilities with no role fallback: they need the permission snapshot to be ready. */
const WRITE_NEEDS_SNAPSHOT: readonly Capability[] = [
  'manageInstitutionalGoldenSet',
  'publishInteractiveHtml',
  'writeTheoreticalBank',
];

/** Additional scope checks for actions Courses exposes across unassigned cohorts. */
const ADMIN_COURSE_PERMISSION_GROUPS: Partial<Record<Capability, readonly (readonly string[])[]>> =
  {
    listOwnCohorts: [['course.cohort.read'], ['course.cohort-scope.read']],
    readCohortById: [['course.cohort.read'], ['course.cohort-scope.read']],
    readAnyCohort: [['course.cohort-scope.read']],
    manageAnyCohort: [['course.cohort-management.write']],
    manageAnyCohortParticipants: [['course.cohort.write'], ['course.cohort-management.write']],
    manageAnyCohortGroups: [['course.groups.write'], ['course.cohort-management.write']],
    inviteProfessorsToAnyCohort: [
      ['course.professor-invitation.write'],
      ['course.cohort-management.write'],
    ],
    writeAnyCohortContent: [['course.content.write'], ['course.cohort-content.write']],
    changeAnyCohortLifecycle: [['course.cohort.write'], ['course.cohort-lifecycle.write']],
    archiveAnyCohort: [['course.cohort.write'], ['course.cohort-archive.write']],
    createCourseCohort: [['course.cohort-creation.write']],
    createSubject: [['course.course-base.write']],
    writeCourseAttendance: [['course.attendance.write'], ['course.cohort-content.write']],
    writeSectionSettings: [['course.section-settings.write'], ['course.cohort-content.write']],
    writeContentRepository: [['course.content-repository.write'], ['course.cohort-content.write']],
    configureCohortParameters: [['course.cohort.configure'], ['course.cohort-management.write']],
    publishInteractiveHtml: [['course.interactive-html.write'], ['course.cohort-content.write']],
    writeTheoreticalBank: [['theoretical-challenge.item.write']],
  };

/** The same management scopes apply to GESTOR; its role fallback remains available during outages. */
const COHORT_SCOPE_PERMISSION_GROUPS: Partial<Record<Capability, readonly (readonly string[])[]>> =
  {
    manageAnyCohort: [['course.cohort-management.write']],
    manageAnyCohortParticipants: [['course.cohort.write'], ['course.cohort-management.write']],
    manageAnyCohortGroups: [['course.groups.write'], ['course.cohort-management.write']],
    inviteProfessorsToAnyCohort: [
      ['course.professor-invitation.write'],
      ['course.cohort-management.write'],
    ],
    changeAnyCohortLifecycle: [['course.cohort.write'], ['course.cohort-lifecycle.write']],
  };

/** Permission codes delivered by the capability snapshot; unmigrated capabilities keep role fallback. */
const PERMISSION_CODES: Partial<Record<Capability, readonly string[]>> = {
  previewChallenges: ['engine-challenge.challenge.read'],
  editGlobalConfig: ['backoffice.org-reports.read'],
  viewAiRubricTemplates: ['llm.rubric-template.read', 'llm.rubric-template.write'],
  authorInstitutionalRubric: ['llm.rubric-template.write'],
  readUsers: ['users.users.read'],
  readChallengePool: ['roadmap.challenge-pool.read'],
  manageUsers: ['users.users.write'],
  openBackoffice: ['users.users.write'],
  editRoadmap: ['roadmap.graph.write'],
  createStaffInvitations: ['users.staff-invitations.write'],
  createUsers: ['users.users.create'],
  inviteUsers: ['users.whitelist.write'],
  manageWhitelist: ['users.whitelist.read', 'users.whitelist-requests.read'],
  resolveWhitelistRequests: ['users.whitelist-requests.resolve'],
  authorChallenges: ['practical-challenge.challenge.write'],
  readTheoreticalBank: ['theoretical-challenge.item.read'],
  writeTheoreticalBank: ['theoretical-challenge.item.write'],
  manageChallengeGitAuthorizations: ['practical-challenge.git-authorization.write'],
  viewPersonalGitCredentials: ['practical-challenge.git-authorization.read'],
  manageChallengeVariants: ['practical-challenge.challenge.write'],
  readChallengeVariants: ['practical-challenge.challenge.read'],
  recalculateGrades: ['practical-challenge.rubric.write'],
  retestAttempts: ['practical-challenge.regrade.read'],
  readAssistantUsageBudget: ['practical-challenge.rubric.read'],
  editAssistantUsageBudget: ['practical-challenge.rubric.write'],
  readBugFixBaseline: ['practical-challenge.bugfix-baseline.read'],
  runBugFixBaseline: ['practical-challenge.bugfix-baseline.write'],
  readRefactoringBaseline: ['practical-challenge.refactoring-baseline.read'],
  runRefactoringBaseline: ['practical-challenge.refactoring-baseline.write'],
  createSubject: ['course.course-base.write'],
  createCourseCohort: ['course.cohort-creation.write'],
  writeCourseAttendance: ['course.attendance.write'],
  writeSectionSettings: ['course.section-settings.write'],
  writeContentRepository: ['course.content-repository.write'],
  editUsers: ['users.users.write'],
  manageUserRoles: ['users.roles.write'],
  managePlatformOrganizations: [
    'platform.organization.read',
    'platform.organization.write',
    'platform.organization.suspend',
  ],
  readPlatformOrganizations: ['platform.organization.read'],
  exportPlatformOrganizationSummary: ['backoffice.platform-org-reports.read'],
  createPlatformOrganization: ['platform.organization.write'],
  suspendPlatformOrganization: ['platform.organization.suspend'],
  readOrganizationPacks: ['users.pack.read'],
  manageOrganizationPacks: ['users.pack.write'],
  readOrganizationAccess: ['users.access.read'],
  manageOrganizationAccess: ['users.access.write'],
  readOrganizationEmailDomains: ['users.organization.read'],
  // The domains are saved in the Backoffice (SYS-06 of the organization), so that service's
  // settings write is the grant it checks, not the Users organization write.
  manageOrganizationEmailDomains: ['backoffice.settings.write'],
  viewIaGovernanceAlerts: ['notifications.ia-governance.read'],
  viewTeacherPanel: ['backoffice.reports.read'],
  viewCourseTeacherPanel: ['backoffice.reports.read'],
  viewPlatformTeacherPanel: ['backoffice.org-reports.read'],
  exportOrganizationSummary: ['backoffice.org-reports.read'],
  readCohortCommunityStats: ['community.audit.read'],
  readCohortRiskSummary: ['backoffice.reports.read'],
  readCohortSurveyKpis: ['backoffice.csat.read'],
  readCohortSurveyComments: ['course.surveys.read'],
  readCohortAiConsumption: ['llm.budget.read'],
  readCohortGradesSummary: ['engine-challenge.grade-roster.read'],
  readCohortPracticalSummary: ['practical-challenge.course-attempt-summary.read'],
  viewCourseCalibration: ['llm.calibrations.read'],
  readCourseRubrics: ['llm.rubric.read'],
  readCourseGoldenSets: ['llm.golden-set.read'],
  authorCourseRubric: ['llm.rubric.write'],
  writeCourseGoldenSets: ['llm.golden-set.write'],
  startCourseCalibration: ['llm.calibration.write'],
  readPlatformAccounts: ['platform.account.read'],
  managePlatformAccounts: ['platform.account.write'],
  readPlatformAccess: ['platform.access.read'],
  managePlatformAccess: ['platform.access.write'],
  managePlatformPacks: ['platform.pack.write'],
  manageBasePacks: ['platform.base-packs.write'],
  managePlatformOrganizationDomains: ['platform.organization.write'],
  /** Uploading and retiring help manuals: read to see the catalog, write to upload/retire. */
  manageHelpManuals: ['llm.help-manual.read', 'llm.help-manual.write'],
  // Any one of the four audiences' grants opens the chat (the permission check is "some").
  useHelpChat: [
    'llm.help-student.read',
    'llm.help-professor.read',
    'llm.help-gestor.read',
    'llm.help-admin.read',
  ],
  requestWhitelist: ['users.whitelist-requests.write'],
  managePersonalAiKeys: ['llm.personal-key.write'],
  manageOwnAssistantKey: ['llm.assistant-key.manage'],
  manageStudentKeyPolicy: ['llm.student-key-policy.manage'],
  correctAttempts: ['engine-challenge.attempt.grade'],
  annulAttempts: ['engine-challenge.attempt.annul'],
  readTheoreticalChallenges: [
    'theoretical-challenge.content.read',
    'theoretical-challenge.correction.read',
  ],
  writeTheoreticalQuizzes: ['theoretical-challenge.content.write'],
  correctTheoreticalAnswers: ['theoretical-challenge.correction.write'],
  resolveTheoreticalIntegrity: ['theoretical-challenge.integrity.write'],
  generateQuestions: ['llm.generation.write'],
  answerTheoreticalAttempts: ['theoretical-challenge.attempt.write'],
  reviewOwnTheoreticalAttempts: ['theoretical-challenge.attempt.read'],
  manageCourseCatalog: ['market.catalog-management.read'],
  editCourseCatalog: ['market.offer.write', 'market.goal.write'],
  viewOwnWallet: ['course.enrollment.self'],
  respondSurveys: ['course.surveys.respond'],
  markContentRead: ['roadmap.student-progress.write'],
  viewOwnAttempts: ['engine-challenge.my-attempt.read'],
  viewAttemptEvidence: ['practical-challenge.assessment-evidence.read'],
  configureAutoGrading: ['sandbox.grading-profile.read'],
  readCourseContent: ['course.content.read'],
  publishInteractiveHtml: ['course.interactive-html.write'],
  readCourseAttendance: ['course.attendances.read'],
  configureCohortParameters: ['course.cohort.configure'],
  listOwnCohorts: ['course.cohort.read'],
  readCohortById: ['course.cohort.read'],
  pickTeacherPanelCourse: ['course.cohort.read'],
  viewCourseAttempts: ['engine-challenge.course-attempt.read'],
  followSourcesFreshness: ['backoffice.ingestion.read'],
  readParameters: ['backoffice.parameter.read', 'backoffice.parameters.write'],
  manageParameters: ['backoffice.parameters.write'],
  manageSystemSettings: ['backoffice.settings.write'],
  openSystemSettings: ['backoffice.settings.write', 'backoffice.git.write'],
  manageOrganizationGit: ['backoffice.git.write'],
  manageOrganizationGitLinkSettings: ['users.organization.write'],
  manageOrganizationMascotSettings: ['users.organization.write'],
  manageOrganizationTrustedDevices: ['users.organization.write'],
  readAdministrativeAudit: ['backoffice.audit.read'],
  readUsersAudit: ['users.audit.read'],
  manageTerms: ['users.legal-terms.read', 'users.legal-terms.write'],
  viewAlerts: ['backoffice.alerts.read', 'backoffice.alerts.write'],
  sendStudentNotices: ['backoffice.alerts.write'],
  manageAlertThresholds: ['backoffice.alerts.write'],
  viewPlatformKpis: ['backoffice.csat.read'],
  viewPlatformOverview: ['backoffice.overview.read'],
  useReportBuilder: ['backoffice.reports.read', 'backoffice.reports.write'],
  saveReportTemplates: ['backoffice.reports.write'],
  manageNotificationTriggers: ['notifications.triggers.write'],
  viewAiProviders: ['llm.provider.read', 'llm.provider.write'],
  viewAiModels: ['llm.catalog.read', 'llm.catalog.write'],
  viewAiConsumption: ['llm.consumption.read', 'llm.consumption.write'],
  viewAiCalibration: ['llm.calibrations.read'],
  viewInstitutionalGoldenSet: ['llm.golden-set.read'],
  manageInstitutionalGoldenSet: ['llm.golden-set.write'],
  manageAiProviders: ['llm.provider.write'],
  manageAiModels: ['llm.catalog.write'],
  manageAiFunds: ['llm.consumption.write'],
  manageCourseAiBudget: ['llm.budget-admin.write'],
  manageCourseCreditEconomy: ['llm.budget-admin.write'],
  readCourseCreditFunding: ['llm.funding-origin.read'],
  approveCourseCreditFunding: ['llm.funding.approve'],
  backCourseCreditFunding: ['llm.funding-backing.write'],
  limitCourseCreditFunding: ['llm.funding-limits.write'],
  contributeCourseCreditFunding: ['llm.funding-admin.write'],
  requestCourseCreditFunding: ['llm.funding.request'],
  startInstitutionalCalibration: ['llm.calibration-admin.write'],
  manageBadges: ['roadmap.badges.read'],
  readGoalContributors: ['market.goal-contributors.read'],
  viewUserStats: ['users.stats.read'],
  viewPlatformUserStats: ['platform.user-stats.read'],
  viewOrganizationEconomy: ['accounting.economy.read'],
  viewCohortEconomy: ['accounting.cohort-economy.read'],
  viewCourseStats: ['course.stats.read'],
  settleAuctions: ['market.auction-settlement.write'],
};

/** Derived, never hand-written: a new rule is covered by the specs for free. */
export const ALL_CAPABILITIES = Object.keys(RULES) as Capability[];

const ASSIGNABLE_ROLES: Role[] = ['STUDENT', 'PROFESSOR', 'GESTOR', 'ADMIN'];

@Injectable({ providedIn: 'root' })
export class PermissionsService {
  private readonly tokenStore = inject(TokenStoreService);
  private readonly capabilities = inject(UserCapabilitiesService);

  /**
   * Whether the session may see a capability. This is UX only: the backend decides every request.
   *
   * Sources, in order: the scope checks (platform vs organization), the role gate of
   * `ROLE_BOUND_CAPABILITIES`, the `GET /me/capabilities` snapshot through `PERMISSION_CODES`
   * once it is `ready`, and finally the role table `RULES`. While the snapshot is `loading` or
   * failed (`error`), organization capabilities fall back to the role table, so a Users outage
   * does not hide the whole app; platform capabilities have no usable role and stay `false`
   * (fail closed). A composed capability is true when any of its delegates is.
   */
  can(capability: Capability): boolean {
    if (capability === 'createCourseRubric') {
      return (
        this.can('authorCourseRubric') &&
        this.can('writeCourseGoldenSets') &&
        this.can('startCourseCalibration')
      );
    }
    if (capability === 'viewAcademicSummary') {
      return this.can('viewPlatformOverview') && this.can('useReportBuilder');
    }
    if (NOT_FOR_ADMIN_ROLE.includes(capability) && this.tokenStore.hasAnyRole(['ADMIN'])) {
      return false;
    }
    const delegates = COMPOSED_CAPABILITIES[capability];
    if (delegates) return delegates.some(delegate => this.can(delegate));
    const permissions = PERMISSION_CODES[capability];
    const isPlatformCapability = PLATFORM_CAPABILITIES.includes(capability);
    const organizationId = this.tokenStore.organizationId();
    if (organizationId === null && !isPlatformCapability) return false;
    if (isPlatformCapability && organizationId !== null) return false;
    const adminRequirements = ADMIN_COURSE_PERMISSION_GROUPS[capability];
    if (adminRequirements && this.tokenStore.hasAnyRole(['ADMIN'])) {
      return (
        this.capabilities.state() === 'ready' &&
        adminRequirements.every(group =>
          group.some(permission => this.capabilities.has(permission)),
        )
      );
    }
    const cohortScopeRequirements = COHORT_SCOPE_PERMISSION_GROUPS[capability];
    if (cohortScopeRequirements) {
      if (!this.tokenStore.hasAnyRole(RULES[capability])) return false;
      if (this.capabilities.state() !== 'ready') {
        return !this.tokenStore.hasAnyRole(['ADMIN']);
      }
      return cohortScopeRequirements.every(group =>
        group.some(permission => this.capabilities.has(permission)),
      );
    }
    // GoldenSet keeps ADMIN only when legacy roles are present; a role-less human is
    // decided by the permission snapshot (GoldenSetAuthorization in llm-service).
    if (
      ADMIN_WHEN_LEGACY_ROLES.includes(capability) &&
      this.tokenStore.hasAnyRole(ASSIGNABLE_ROLES) &&
      !this.tokenStore.hasAnyRole(['ADMIN'])
    ) {
      return false;
    }
    // Writes fail closed: until the snapshot is ready the role table would offer them to a
    // read-only ADMIN.
    if (WRITE_NEEDS_SNAPSHOT.includes(capability) && this.capabilities.state() !== 'ready') {
      return false;
    }
    if (
      ROLE_BOUND_CAPABILITIES.includes(capability) &&
      !this.tokenStore.hasAnyRole(RULES[capability])
    ) {
      return false;
    }
    if (permissions && this.capabilities.state() === 'ready') {
      return permissions.some(permission => this.capabilities.has(permission));
    }
    // Platform accounts carry no usable role: without the permission snapshot they get nothing.
    if (isPlatformCapability) return false;
    return this.tokenStore.hasAnyRole(RULES[capability]);
  }

  /**
   * Resource-level, so it cannot be a plain capability: a GESTOR administers
   * everyone EXCEPT an ADMIN, and only another ADMIN touches an ADMIN.
   */
  canEditUser(target: { role: Role }): boolean {
    return this.canChangeUserRole(target) || this.canDeactivateUser(target);
  }

  /** Applies both the capability and the existing anti-escalation boundary for role changes. */
  canChangeUserRole(target: { role: Role }): boolean {
    if (this.capabilities.state() === 'ready') {
      return (
        this.capabilities.has('users.roles.write') &&
        (target.role !== 'ADMIN' || this.tokenStore.isAdmin())
      );
    }
    return this.tokenStore.isAdmin() || target.role !== 'ADMIN';
  }

  /** The Users write permission cannot grant a GESTOR access to an ADMIN account. */
  canDeactivateUser(target: { role: Role }): boolean {
    if (this.capabilities.state() === 'ready') {
      return (
        this.capabilities.has('users.users.write') &&
        (target.role !== 'ADMIN' || this.tokenStore.isAdmin())
      );
    }
    return this.tokenStore.isAdmin() || target.role !== 'ADMIN';
  }

  /** Same rule, applied to the options offered rather than to a row. */
  assignableRoles(): Role[] {
    if (this.capabilities.state() === 'ready') {
      if (!this.capabilities.has('users.roles.write')) return [];
      return this.tokenStore.isAdmin()
        ? [...ASSIGNABLE_ROLES]
        : ASSIGNABLE_ROLES.filter(role => role !== 'ADMIN');
    }
    return this.tokenStore.isAdmin()
      ? [...ASSIGNABLE_ROLES]
      : ASSIGNABLE_ROLES.filter(r => r !== 'ADMIN');
  }
}
