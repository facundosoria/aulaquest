/** Color of an attendance status, as the backend names it. */
export type AttendanceStatusColor =
  'GREEN' | 'RED' | 'AMBER' | 'ORANGE' | 'BLUE' | 'VIOLET' | 'GRAY';

/** How the professor marks the manual list. */
export type AttendanceEntryMode = 'KEYS' | 'CHECKS';

/** How the absence alert threshold is read. */
export type AbsenceThresholdType = 'COUNT' | 'PERCENT';

/**
 * How a class takes attendance. In a `QR_EXIT` class each logged-in student shows a personal exit
 * pass and the professor, or a phone the professor enabled, scans it to set them present.
 */
export type AttendanceMethod = 'MANUAL' | 'QR' | 'QR_EXIT';

/**
 * Whether a class of this method gathers its marks while it is open (QR and exit QR): until it
 * closes nobody is absent from it, so it does not count yet. Same rule as Courses.
 */
export function collectsMarksWhileOpen(method: AttendanceMethod): boolean {
  return method === 'QR' || method === 'QR_EXIT';
}

/** Whether a class is open. */
export type AttendanceClassStatus = 'OPEN' | 'CLOSED';

/** Colors offered when creating or editing a status. */
export const ATTENDANCE_STATUS_COLORS: readonly AttendanceStatusColor[] = [
  'GREEN',
  'RED',
  'AMBER',
  'ORANGE',
  'BLUE',
  'VIOLET',
  'GRAY',
];

/** Longest optional label of a class. */
export const MAX_ATTENDANCE_LABEL_LENGTH = 20;

/** Label a QR class gets when the professor types none, to tell it from a manual one that day. */
export const DEFAULT_QR_CLASS_LABEL = 'QR';

/** Fewest and most seconds a QR code can live before it rotates. */
export const MIN_QR_STEP_SECONDS = 3;
export const MAX_QR_STEP_SECONDS = 5;

/** A cohort holds at most this many statuses, the two system ones included. */
export const MAX_ATTENDANCE_STATUSES = 6;

/** Keys that already have a meaning in the manual list and cannot move to the next student. */
export const RESERVED_NEXT_STUDENT_KEYS: readonly string[] = [
  'Backspace',
  'Delete',
  'Tab',
  'Escape',
  'ArrowUp',
  'ArrowLeft',
  'ArrowRight',
  'Shift',
  'Control',
  'Alt',
  'Meta',
  'AltGraph',
  'CapsLock',
  'Fn',
  'FnLock',
  'Hyper',
  'Super',
  'Symbol',
  'SymbolLock',
  'NumLock',
  'ScrollLock',
];

/** Default key that moves to the next student. */
export const DEFAULT_NEXT_STUDENT_KEY = 'ArrowDown';

/** Status template the settings screen suggests when adding a state. */
export interface AttendanceStatusSuggestion {
  /** i18n key of the status name. */
  nameKey: string;
  letter: string;
  color: AttendanceStatusColor;
}

/** Suggested complementary statuses. */
export const ATTENDANCE_STATUS_SUGGESTIONS: readonly AttendanceStatusSuggestion[] = [
  {
    nameKey: 'courses.attendance.settings.suggestions.late',
    letter: 'T',
    color: 'AMBER',
  },
  {
    nameKey: 'courses.attendance.settings.suggestions.leftEarly',
    letter: 'S',
    color: 'ORANGE',
  },
];

/**
 * Attendance state of a cohort. The system ones (present and absent) are the mark of a student;
 * the others are complementary tags (late, left early...) that go with that mark.
 */
export interface AttendanceStatus {
  id: string;
  code: string;
  name: string;
  letter: string;
  color: AttendanceStatusColor;
  /** What the status counts as attendance: 1 for present, 0 for absent, 1 for the tags (ignored). */
  value: number;
  systemDefined: boolean;
  active: boolean;
  sortOrder: number;
}

/** Severity of a suspicion alert. */
export type AttendanceAlertLevel = 'HIGH' | 'MEDIUM' | 'LOW';

/** Kind of suspicion alert. */
export type AttendanceAlertType =
  | 'SHARED_DEVICE'
  | 'OTHER_STUDENT_DEVICE'
  | 'POSSIBLE_INCOGNITO'
  | 'NEW_DEVICE'
  | 'NETWORK_CHANGED'
  | 'EXTERNAL_NETWORK';

/** Alert types in the order the settings screen lists them. */
export const ATTENDANCE_ALERT_TYPES: readonly AttendanceAlertType[] = [
  'SHARED_DEVICE',
  'OTHER_STUDENT_DEVICE',
  'POSSIBLE_INCOGNITO',
  'NEW_DEVICE',
  'NETWORK_CHANGED',
  'EXTERNAL_NETWORK',
];

/** Levels offered for an alert type. */
export const ATTENDANCE_ALERT_LEVELS: readonly AttendanceAlertLevel[] = ['HIGH', 'MEDIUM', 'LOW'];

/** Level and visibility the cohort gives to one type of alert. */
export interface AttendanceAlertRule {
  type: AttendanceAlertType;
  level: AttendanceAlertLevel;
  visible: boolean;
}

/** Level each alert type has until the professor changes it. */
export const DEFAULT_ALERT_RULES: readonly AttendanceAlertRule[] = [
  { type: 'SHARED_DEVICE', level: 'HIGH', visible: true },
  { type: 'OTHER_STUDENT_DEVICE', level: 'HIGH', visible: true },
  { type: 'POSSIBLE_INCOGNITO', level: 'MEDIUM', visible: true },
  { type: 'NEW_DEVICE', level: 'MEDIUM', visible: true },
  { type: 'NETWORK_CHANGED', level: 'MEDIUM', visible: true },
  { type: 'EXTERNAL_NETWORK', level: 'LOW', visible: true },
];

/** Default seconds a QR code lives. */
export const DEFAULT_QR_STEP_SECONDS = 4;

/** Attendance settings of a cohort together with its statuses. */
export interface AttendanceSettings {
  entryMode: AttendanceEntryMode;
  nextStudentKey: string;
  absenceThresholdType: AbsenceThresholdType;
  absenceThresholdCount: number;
  absenceThresholdPercent: number;
  /** Seconds each QR code lives before it rotates. */
  qrStepSeconds: number;
  alertRules: AttendanceAlertRule[];
  statuses: AttendanceStatus[];
}

/** Body of the settings update: the settings without the statuses. */
export type UpdateAttendanceSettingsRequest = Omit<AttendanceSettings, 'statuses'>;

/** Body used to add a custom status. */
export interface CreateAttendanceStatusRequest {
  name: string;
  letter: string;
  color: AttendanceStatusColor;
}

/** Body used to change a status; absent members stay as they are. */
export type UpdateAttendanceStatusRequest = Partial<CreateAttendanceStatusRequest> & {
  active?: boolean;
};

/** One class of a cohort. */
export interface AttendanceClass {
  id: string;
  courseCohortId: string;
  /** ISO date, `YYYY-MM-DD`. */
  classDate: string;
  label?: string | null;
  method: AttendanceMethod;
  status: AttendanceClassStatus;
}

/** Paginated classes of a cohort. */
export interface AttendanceClassPageResponse {
  content: AttendanceClass[];
  page: number;
  size: number;
  totalElements?: number;
  totalPages?: number;
  total_elements?: number;
  total_pages?: number;
}

/** Body used to create a class. */
export interface CreateAttendanceClassRequest {
  classDate?: string;
  method: AttendanceMethod;
  label?: string;
}

/** A student of the attendance roster with what they got in one class. */
export interface AttendanceRosterStudent {
  studentId: string;
  fullName?: string | null;
  email?: string | null;
  /** Student number (legajo); null when the student declared none. */
  studentNumber?: string | null;
  /** The present or the absent status; null or absent when nobody saved it, which counts as absent. */
  statusId?: string | null;
  /** Complementary statuses of the mark. */
  tagIds?: string[];
  /** Note of the professor about this attendance. */
  observation?: string | null;
}

/** A class with its roster. */
export interface AttendanceClassDetail extends AttendanceClass {
  students: AttendanceRosterStudent[];
}

/** One mark to save. */
export interface AttendanceRecordInput {
  studentId: string;
  /** The present or the absent status. */
  statusId: string;
  /** Complementary statuses; they replace the saved ones. */
  tagIds?: string[];
  /** Note about the attendance; blank clears it. */
  observation?: string | null;
}

/** One row of the history matrix. */
export interface AttendanceHistoryStudent {
  studentId: string;
  fullName?: string | null;
  email?: string | null;
  /** Student number (legajo); null when the student declared none. */
  studentNumber?: string | null;
  /** Present or absent status id per class id; a class without entry counts as absent. */
  statusByClass: Record<string, string>;
  /** Complementary status ids per class id. */
  tagsByClass?: Record<string, string[]>;
  /** Note of the professor per class id. */
  observationByClass?: Record<string, string>;
  absences: number;
  attendancePercent?: number | null;
  flagged: boolean;
  /** General note of the professors about the absences of the student. */
  observation?: string | null;
}

/** Totals of the history. */
export interface AttendanceHistorySummary {
  classesGiven: number;
  averageAttendancePercent?: number | null;
  flaggedCount: number;
}

/** Students by classes matrix with the absence metrics. */
export interface AttendanceHistory {
  classes: AttendanceClass[];
  students: AttendanceHistoryStudent[];
  summary: AttendanceHistorySummary;
}

/** A student in the attendance ranking. */
export interface AttendanceRankingEntry {
  /** Place of the student; students with the same percent share it. */
  position: number;
  studentId: string;
  fullName?: string | null;
  attendancePercent?: number | null;
}

/** Students of a cohort ordered by attendance percent, best first. */
export interface AttendanceRanking {
  entries: AttendanceRankingEntry[];
  classesGiven: number;
}

/** Attendance of the signed-in student: every class with the student's own mark. */
export interface AttendanceMyHistory {
  classes: AttendanceClass[];
  statuses: AttendanceStatus[];
  /** Present or absent status id per class id; a class without entry counts as absent. */
  statusByClass: Record<string, string>;
  /** Complementary status ids per class id. */
  tagsByClass?: Record<string, string[]>;
  /** Note of the professor per class id. */
  observationByClass?: Record<string, string>;
  classesGiven: number;
  absences: number;
  attendancePercent?: number | null;
  /** Whether the student reached the absence threshold of the cohort. */
  flagged: boolean;
  /** General note of the professors about the absences of the student. */
  observation?: string | null;
}

/** Display name of a student: the full name, else the email, else an empty string. */
export function attendanceStudentName(
  student: Pick<AttendanceRosterStudent, 'fullName' | 'email'>,
): string {
  const name = student.fullName?.trim();
  if (name) {
    return name;
  }
  return student.email?.trim() ?? '';
}

/** Network a student confirmed from, compared with the professor. */
export type AttendanceNetworkZone = 'CAMPUS' | 'EXTERNAL' | 'UNKNOWN';

/** What the professor decides about an alert. */
export type AttendanceResolveAction = 'CONFIRM_PRESENT' | 'SET_ABSENT';

/** Suspicion signal raised when a student confirms; it never blocks attendance. */
export interface AttendanceAlert {
  id: string;
  type: AttendanceAlertType;
  level: AttendanceAlertLevel;
  networkZone: AttendanceNetworkZone;
  studentId: string;
  relatedStudentId?: string | null;
  createdDatetime: string;
}

/** A record of a QR class as the live panel sees it. */
export interface AttendanceLiveRecord {
  studentId: string;
  statusId: string;
}

/** Live state of a QR class. */
export interface AttendanceLive {
  present: number;
  total: number;
  classStatus: AttendanceClassStatus;
  records: AttendanceLiveRecord[];
  alerts: AttendanceAlert[];
  hiddenAlertsCount: number;
}

/** Current QR token and the seconds before it rotates. */
export interface AttendanceQrToken {
  token: string;
  expiresInSeconds: number;
}

/** Class a student scanned, and whether they are already registered in it. */
export interface AttendanceClaim {
  classId: string;
  classDate: string;
  label?: string | null;
  registered: boolean;
}

/** Seconds between two polls of the live panel. */
export const ATTENDANCE_LIVE_POLL_SECONDS = 3;
