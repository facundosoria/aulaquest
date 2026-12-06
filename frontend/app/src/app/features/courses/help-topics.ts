import type { HelpTopic } from '../../core/ui/help-hint/help-hint.models';

/** Concepts of the Courses screens that have a help beside their heading. */
export type CoursesHelpTopicId =
  | 'restrictions'
  | 'conditions'
  | 'importMetrics'
  | 'skippedRows'
  | 'cohortStatus'
  | 'studentCohortStatus'
  | 'sectionVisibility'
  | 'studentCourseContent'
  | 'lockedSections'
  | 'participants'
  | 'invitationCode'
  | 'groups'
  | 'enrollment'
  | 'invitations'
  | 'archiveCohort'
  | 'finalAcademicStatus'
  | 'attendancePercent'
  | 'attendanceStatuses'
  | 'absenceAlert'
  | 'studentAttendanceHistory'
  | 'attendanceRanking'
  | 'qrAttendance'
  | 'suspicionAlerts'
  | 'studentCourses'
  | 'studentProgressStaff'
  | 'aiStudentAvailableCredits'
  | 'aiStudentCreditColumns'
  | 'dashboardSummary'
  | 'myAiCredits'
  | 'streakChanges'
  | 'streakDailyGoal'
  | 'streakDailyStreak'
  | 'streakChallengeStreak'
  | 'streakTimezone';

/**
 * Help of each concept of the Courses screens: the course header, its tabs (General, Participants,
 * Groups, Attendance and Settings), the access restrictions of a section and the result of a roster
 * CSV import. The texts live in the `courses.help.*` dictionaries. The evidence behind each text is
 * in `help-sources.ts`, which only the spec reads, so it does not travel in the bundle.
 */
export const COURSES_HELP_TOPICS: Readonly<Record<CoursesHelpTopicId, HelpTopic>> = {
  restrictions: {
    id: 'restrictions',
    titleKey: 'courses.help.restrictions.title',
    stepKeys: [
      'courses.help.restrictions.step1',
      'courses.help.restrictions.step2',
      'courses.help.restrictions.step3',
    ],
    staffKey: 'courses.help.restrictions.staff',
  },
  conditions: {
    id: 'conditions',
    titleKey: 'courses.help.conditions.title',
    stepKeys: [
      'courses.help.conditions.step1',
      'courses.help.conditions.step2',
      'courses.help.conditions.step3',
    ],
    staffKey: 'courses.help.conditions.staff',
  },
  importMetrics: {
    id: 'importMetrics',
    titleKey: 'courses.help.importMetrics.title',
    stepKeys: ['courses.help.importMetrics.step1', 'courses.help.importMetrics.step2'],
    staffKey: 'courses.help.importMetrics.staff',
  },
  skippedRows: {
    id: 'skippedRows',
    titleKey: 'courses.help.skippedRows.title',
    stepKeys: [
      'courses.help.skippedRows.step1',
      'courses.help.skippedRows.step2',
      'courses.help.skippedRows.step3',
    ],
    staffKey: 'courses.help.skippedRows.staff',
  },
  cohortStatus: {
    id: 'cohortStatus',
    titleKey: 'courses.help.cohortStatus.title',
    stepKeys: [
      'courses.help.cohortStatus.step1',
      'courses.help.cohortStatus.step2',
      'courses.help.cohortStatus.step3',
    ],
    staffKey: 'courses.help.cohortStatus.staff',
  },
  studentCohortStatus: {
    id: 'studentCohortStatus',
    titleKey: 'courses.help.studentCohortStatus.title',
    stepKeys: ['courses.help.studentCohortStatus.step1', 'courses.help.studentCohortStatus.step2'],
  },
  sectionVisibility: {
    id: 'sectionVisibility',
    titleKey: 'courses.help.sectionVisibility.title',
    stepKeys: [
      'courses.help.sectionVisibility.step1',
      'courses.help.sectionVisibility.step2',
      'courses.help.sectionVisibility.step3',
    ],
    staffKey: 'courses.help.sectionVisibility.staff',
  },
  studentCourseContent: {
    id: 'studentCourseContent',
    titleKey: 'courses.help.studentCourseContent.title',
    stepKeys: [
      'courses.help.studentCourseContent.step1',
      'courses.help.studentCourseContent.step2',
      'courses.help.studentCourseContent.step3',
    ],
  },
  lockedSections: {
    id: 'lockedSections',
    titleKey: 'courses.help.lockedSections.title',
    stepKeys: [
      'courses.help.lockedSections.step1',
      'courses.help.lockedSections.step2',
      'courses.help.lockedSections.step3',
    ],
  },
  participants: {
    id: 'participants',
    titleKey: 'courses.help.participants.title',
    stepKeys: [
      'courses.help.participants.step1',
      'courses.help.participants.step2',
      'courses.help.participants.step3',
    ],
    staffKey: 'courses.help.participants.staff',
  },
  invitationCode: {
    id: 'invitationCode',
    titleKey: 'courses.help.invitationCode.title',
    stepKeys: [
      'courses.help.invitationCode.step1',
      'courses.help.invitationCode.step2',
      'courses.help.invitationCode.step3',
    ],
    staffKey: 'courses.help.invitationCode.staff',
  },
  groups: {
    id: 'groups',
    titleKey: 'courses.help.groups.title',
    stepKeys: [
      'courses.help.groups.step1',
      'courses.help.groups.step2',
      'courses.help.groups.step3',
    ],
    staffKey: 'courses.help.groups.staff',
  },
  enrollment: {
    id: 'enrollment',
    titleKey: 'courses.help.enrollment.title',
    stepKeys: [
      'courses.help.enrollment.step1',
      'courses.help.enrollment.step2',
      'courses.help.enrollment.step3',
    ],
    staffKey: 'courses.help.enrollment.staff',
  },
  invitations: {
    id: 'invitations',
    titleKey: 'courses.help.invitations.title',
    stepKeys: ['courses.help.invitations.step1', 'courses.help.invitations.step2'],
    staffKey: 'courses.help.invitations.staff',
  },
  archiveCohort: {
    id: 'archiveCohort',
    titleKey: 'courses.help.archiveCohort.title',
    stepKeys: [
      'courses.help.archiveCohort.step1',
      'courses.help.archiveCohort.step2',
      'courses.help.archiveCohort.step3',
    ],
    staffKey: 'courses.help.archiveCohort.staff',
  },
  finalAcademicStatus: {
    id: 'finalAcademicStatus',
    titleKey: 'courses.help.finalAcademicStatus.title',
    stepKeys: ['courses.help.finalAcademicStatus.step1'],
    staffKey: 'courses.help.finalAcademicStatus.staff',
  },
  attendancePercent: {
    id: 'attendancePercent',
    titleKey: 'courses.help.attendancePercent.title',
    stepKeys: [
      'courses.help.attendancePercent.step1',
      'courses.help.attendancePercent.step2',
      'courses.help.attendancePercent.step3',
    ],
    staffKey: 'courses.help.attendancePercent.staff',
  },
  attendanceStatuses: {
    id: 'attendanceStatuses',
    titleKey: 'courses.help.attendanceStatuses.title',
    stepKeys: [
      'courses.help.attendanceStatuses.step1',
      'courses.help.attendanceStatuses.step2',
      'courses.help.attendanceStatuses.step3',
    ],
    staffKey: 'courses.help.attendanceStatuses.staff',
  },
  absenceAlert: {
    id: 'absenceAlert',
    titleKey: 'courses.help.absenceAlert.title',
    stepKeys: [
      'courses.help.absenceAlert.step1',
      'courses.help.absenceAlert.step2',
      'courses.help.absenceAlert.step3',
    ],
    staffKey: 'courses.help.absenceAlert.staff',
  },
  studentAttendanceHistory: {
    id: 'studentAttendanceHistory',
    titleKey: 'courses.help.studentAttendanceHistory.title',
    stepKeys: [
      'courses.help.studentAttendanceHistory.step1',
      'courses.help.studentAttendanceHistory.step2',
      'courses.help.studentAttendanceHistory.step3',
    ],
  },
  attendanceRanking: {
    id: 'attendanceRanking',
    titleKey: 'courses.help.attendanceRanking.title',
    stepKeys: [
      'courses.help.attendanceRanking.step1',
      'courses.help.attendanceRanking.step2',
      'courses.help.attendanceRanking.step3',
    ],
    staffKey: 'courses.help.attendanceRanking.staff',
  },
  qrAttendance: {
    id: 'qrAttendance',
    titleKey: 'courses.help.qrAttendance.title',
    stepKeys: [
      'courses.help.qrAttendance.step1',
      'courses.help.qrAttendance.step2',
      'courses.help.qrAttendance.step3',
    ],
    staffKey: 'courses.help.qrAttendance.staff',
  },
  suspicionAlerts: {
    id: 'suspicionAlerts',
    titleKey: 'courses.help.suspicionAlerts.title',
    stepKeys: [
      'courses.help.suspicionAlerts.step1',
      'courses.help.suspicionAlerts.step2',
      'courses.help.suspicionAlerts.step3',
    ],
    staffKey: 'courses.help.suspicionAlerts.staff',
  },
  studentCourses: {
    id: 'studentCourses',
    titleKey: 'courses.help.studentCourses.title',
    stepKeys: [
      'courses.help.studentCourses.step1',
      'courses.help.studentCourses.step2',
      'courses.help.studentCourses.step3',
    ],
  },
  studentProgressStaff: {
    id: 'studentProgressStaff',
    titleKey: 'courses.help.studentProgressStaff.title',
    stepKeys: [
      'courses.help.studentProgressStaff.step1',
      'courses.help.studentProgressStaff.step2',
      'courses.help.studentProgressStaff.step3',
    ],
    staffKey: 'courses.help.studentProgressStaff.staff',
  },
  aiStudentAvailableCredits: {
    id: 'aiStudentAvailableCredits',
    titleKey: 'courses.help.aiStudentAvailableCredits.title',
    stepKeys: [
      'courses.help.aiStudentAvailableCredits.step1',
      'courses.help.aiStudentAvailableCredits.step2',
      'courses.help.aiStudentAvailableCredits.step3',
    ],
    staffKey: 'courses.help.aiStudentAvailableCredits.staff',
  },
  aiStudentCreditColumns: {
    id: 'aiStudentCreditColumns',
    titleKey: 'courses.help.aiStudentCreditColumns.title',
    stepKeys: [
      'courses.help.aiStudentCreditColumns.step1',
      'courses.help.aiStudentCreditColumns.step2',
      'courses.help.aiStudentCreditColumns.step3',
    ],
    staffKey: 'courses.help.aiStudentCreditColumns.staff',
  },
  dashboardSummary: {
    id: 'dashboardSummary',
    titleKey: 'courses.help.dashboardSummary.title',
    stepKeys: [
      'courses.help.dashboardSummary.step1',
      'courses.help.dashboardSummary.step2',
      'courses.help.dashboardSummary.step3',
    ],
    staffKey: 'courses.help.dashboardSummary.staff',
  },
  myAiCredits: {
    id: 'myAiCredits',
    titleKey: 'courses.help.myAiCredits.title',
    stepKeys: [
      'courses.help.myAiCredits.step1',
      'courses.help.myAiCredits.step2',
      'courses.help.myAiCredits.step3',
    ],
  },
  streakChanges: {
    id: 'streakChanges',
    titleKey: 'courses.help.streakChanges.title',
    stepKeys: [
      'courses.help.streakChanges.step1',
      'courses.help.streakChanges.step2',
      'courses.help.streakChanges.step3',
    ],
    staffKey: 'courses.help.streakChanges.staff',
  },
  streakDailyGoal: {
    id: 'streakDailyGoal',
    titleKey: 'courses.help.streakDailyGoal.title',
    stepKeys: [
      'courses.help.streakDailyGoal.step1',
      'courses.help.streakDailyGoal.step2',
      'courses.help.streakDailyGoal.step3',
    ],
    staffKey: 'courses.help.streakDailyGoal.staff',
  },
  streakDailyStreak: {
    id: 'streakDailyStreak',
    titleKey: 'courses.help.streakDailyStreak.title',
    stepKeys: [
      'courses.help.streakDailyStreak.step1',
      'courses.help.streakDailyStreak.step2',
      'courses.help.streakDailyStreak.step3',
    ],
    staffKey: 'courses.help.streakDailyStreak.staff',
  },
  streakChallengeStreak: {
    id: 'streakChallengeStreak',
    titleKey: 'courses.help.streakChallengeStreak.title',
    stepKeys: [
      'courses.help.streakChallengeStreak.step1',
      'courses.help.streakChallengeStreak.step2',
      'courses.help.streakChallengeStreak.step3',
    ],
    staffKey: 'courses.help.streakChallengeStreak.staff',
  },
  streakTimezone: {
    id: 'streakTimezone',
    titleKey: 'courses.help.streakTimezone.title',
    stepKeys: ['courses.help.streakTimezone.step1', 'courses.help.streakTimezone.step2'],
  },
};
