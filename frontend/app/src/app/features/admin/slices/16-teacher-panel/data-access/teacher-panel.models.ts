import { formatPlatformNumber } from '../../../../../core/format';
import type { I18nPort } from '../../../../../core/i18n';
import { translatedOr } from '../../../data-access/risk-labels';
import { UserLookup } from '../../../data-access/user-lookup.service';
import {
  DataFreshness,
  RiskLevel,
  StudentActivitySummary,
  TeacherPanelResponse,
} from '../../../data-access/reports.models';
import { SourceIngestionStats } from '../../06-ingestion-monitor/data-access/ingestion-event.model';
import { foldText } from '../../../../../core/utils/fold-text';

/** Endpoint of the teacher panel of one course (HU12); the id goes encoded into the path. */
export const teacherPanelEndpoint = (courseId: string): string =>
  `/backoffice/reports/courses/${encodeURIComponent(courseId)}/teacher`;

/**
 * Endpoint of the teacher panel of every course of the organization together (ADMIN only). Each
 * student row keeps its course, and a student enrolled in two courses has a row in each.
 */
export const PLATFORM_TEACHER_PANEL_ENDPOINT = '/backoffice/reports/platform/teacher';

/**
 * Title of the manual alert behind a notice to one student. Students receive only the message;
 * the title names the alert in the Backoffice list (`ManualAlertRequestDto`).
 */
export const MANUAL_NOTICE_TITLE = 'Aviso del docente';

/**
 * Panel as the backend really answers: `freshness` is declared on the DTO but the service does
 * not fill it yet, so it can arrive null even though the shared contract types it as present.
 */
export type TeacherPanel = Omit<TeacherPanelResponse, 'freshness'> & {
  freshness: DataFreshness | null;
};

/** Who a student is, as users-service (T01) knows them. The panel only carries an id. */
export interface StudentIdentity {
  name: string;
  /** First names of the account, when users-service gave them apart from the last names. */
  firstNames?: string;
  /** Last names of the account, when users-service gave them apart from the first names. */
  lastNames?: string;
  /** Null when users-service does not show the email of that account to the caller. */
  email: string | null;
  legajo: string | null;
  /** Photo of the account, when users-service has one. */
  avatarUrl?: string;
}

/** A name part without surrounding spaces; a profile that came without it counts as empty. */
const trimmedName = (part: string | undefined): string => (part ?? '').trim();

/**
 * Indexes the accounts looked up, as the panel names them. The key is always the id that was asked
 * for (what the panel calls `studentId`), never the `id` of the answer: users-service may write the
 * same id in another form (e.g. another letter case) and the student would not be found. A student
 * missing from the map is shown by id.
 */
export function toIdentityMap(
  users: ReadonlyMap<string, UserLookup>,
): Map<string, StudentIdentity> {
  const identities = new Map<string, StudentIdentity>();
  for (const [requestedId, user] of users) {
    identities.set(requestedId, {
      name: `${user.firstNames} ${user.lastNames}`.trim(),
      firstNames: trimmedName(user.firstNames),
      lastNames: trimmedName(user.lastNames),
      email: user.email,
      legajo: user.legajo ?? null,
      ...(user.avatarUrl ? { avatarUrl: user.avatarUrl } : {}),
    });
  }
  return identities;
}

/** Risk filter of the panel: every student, or only one level. */
export type RiskFilter = 'ALL' | RiskLevel;

/** How the risk of a student moved since the previous computation. */
export type RiskTrend = 'WORSENED' | 'IMPROVED' | 'SAME' | 'UNKNOWN';

/** Evolution filter of the panel: every student, or only those whose risk moved a given way. */
export type TrendFilter = 'ALL' | RiskTrend;

/** Every way a risk can move, in the order the evolution filter lists them. */
export const RISK_TRENDS: readonly RiskTrend[] = ['WORSENED', 'IMPROVED', 'SAME', 'UNKNOWN'];

/** Levels from the most to the least severe, which is the order the panel lists them in. */
export const RISK_LEVELS_BY_SEVERITY: readonly RiskLevel[] = ['RED', 'YELLOW', 'GREEN'];

/** Spanish text of every risk factor the backend classifier emits (AcademicRiskClassifier). */
export const RISK_FACTOR_LABELS: Readonly<Record<string, string>> = {
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  INACTIVITY_GT_10_DAYS: 'Más de 10 días sin actividad',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  INACTIVITY_5_TO_10_DAYS: 'Entre 5 y 10 días sin actividad',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  FAILURE_RATE_GT_60: 'Más del 60 % de desafíos reprobados',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  FAILURE_RATE_40_TO_60: 'Entre 40 % y 60 % de desafíos reprobados',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  APPROVAL_RATE_GE_70: 'Aprobación del 70 % o más',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  INSUFFICIENT_SAMPLE: 'Menos de 3 desafíos evaluados',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  LIVES_EXHAUSTED: 'Se quedó sin vidas',
  MODERATE_PERFORMANCE_GAP: 'Rendimiento algo por debajo del esperado',
};

/** Shown in place of a rate the backend could not compute (a course without settled challenges). */
export const NO_DATA_LABEL = 'Sin datos';

/**
 * Turns the comma separated risk factors of a student into readable texts. A code the panel does
 * not know yet is shown as it arrives, so a new backend factor never disappears from the screen.
 *
 * @param raw factors as the backend stores them, e.g. "INACTIVITY_GT_10_DAYS,LIVES_EXHAUSTED"
 * @param i18n translation port, when the caller has one
 */
export function describeRiskFactors(raw: string | null, i18n?: I18nPort): string[] {
  if (!raw) {
    return [];
  }
  return raw
    .split(',')
    .map(code => code.trim())
    .filter(code => code !== '')
    .map(code =>
      translatedOr(
        i18n,
        `admin.teacherPanel.riskFactors.${code}`,
        RISK_FACTOR_LABELS[code] ?? code,
      ),
    );
}

/**
 * Students of the chosen level, or all of them. A student whose risk is not computed yet
 * (null) only shows up under "all".
 */
export function filterStudents<T extends StudentActivitySummary>(
  students: readonly T[],
  filter: RiskFilter,
): T[] {
  return filter === 'ALL'
    ? [...students]
    : students.filter(student => student.riskLevel === filter);
}

/**
 * Light read of the freshness of every source of ingestion: the same one the Monitor de datos uses.
 * The panel carries a freshness of its own, but it is read together with the whole panel, so the
 * badge follows the sources with this read instead, every few seconds. ADMIN only on the backend,
 * where it is two small reads (the counters of each source and the PAR-23 threshold).
 */
export const SOURCES_FRESHNESS_ENDPOINT = '/backoffice/reports/health/freshness';

/**
 * The freshness the badge shows: for each source the panel reads from, the live stats when the
 * light read has them, and otherwise the ones the panel came with (a source that never published
 * has no live row and keeps counting as late). Sources the panel does not read from are left out,
 * and the order of the panel is kept.
 *
 * @param own freshness the panel came with
 * @param live freshness of every source of the platform, as the light read answers it
 */
export function mergeLiveFreshness(
  own: readonly SourceIngestionStats[],
  live: readonly SourceIngestionStats[],
): SourceIngestionStats[] {
  const liveByTeam = new Map(live.map(stats => [stats.sourceTeam, stats]));
  return own.map(stats => liveByTeam.get(stats.sourceTeam) ?? stats);
}

/**
 * Students whose account matches what the teacher typed: name, surname, email or legajo. Every word
 * typed has to appear in one of those fields, in any order and without caring for case or accents
 * ("rojo ros" finds "Rosa Rojo", "1234" finds the legajo 1234, "rosa@x" finds the email). A student
 * with no account data yet cannot match, so while the data arrives the result grows. Without a
 * search it is everyone, with account data or not.
 */
export function filterByName<T extends StudentActivitySummary>(
  students: readonly T[],
  identities: ReadonlyMap<string, StudentIdentity>,
  search: string,
): T[] {
  const words = foldText(search)
    .split(/\s+/)
    .filter(word => word !== '');
  if (words.length === 0) {
    return [...students];
  }
  return students.filter(student => {
    const identity = identities.get(student.studentId);
    const searchable = [
      identity?.name,
      identity?.firstNames,
      identity?.lastNames,
      identity?.email,
      identity?.legajo,
    ].filter((value): value is string => typeof value === 'string' && value.trim() !== '');
    if (searchable.length === 0) {
      return false;
    }
    const haystack = foldText(searchable.join(' '));
    return words.every(word => haystack.includes(word));
  });
}

/**
 * Position of a level from the most severe (0 is the worst). A student without risk, or with a level
 * this screen does not know, goes after all of them.
 */
export const severityOf = (level: RiskLevel | null): number => {
  const position: number = level ? RISK_LEVELS_BY_SEVERITY.indexOf(level) : -1;
  return position < 0 ? RISK_LEVELS_BY_SEVERITY.length : position;
};

/**
 * Instant of the last activity as a number. Someone who never acted, or whose instant cannot be
 * read, counts as the oldest possible. It is finite on purpose: two infinities would subtract to NaN.
 */
const activityTime = (student: StudentActivitySummary): number => {
  const time = student.lastActivityAt ? Date.parse(student.lastActivityAt) : Number.NaN;
  return Number.isNaN(time) ? Number.MIN_SAFE_INTEGER : time;
};

/**
 * Most urgent first: by severity, and within a level the student who has been inactive the
 * longest (someone who never acted comes first). It does not mutate the given list.
 */
export function sortStudentsByUrgency<T extends StudentActivitySummary>(
  students: readonly T[],
): T[] {
  return [...students].sort(
    (a, b) =>
      severityOf(a.riskLevel) - severityOf(b.riskLevel) || activityTime(a) - activityTime(b),
  );
}

/** Students of a level according to the backend aggregate; a level nobody has counts as 0. */
export function countAtLevel(
  panel: Pick<TeacherPanel, 'riskDistribution'>,
  level: RiskLevel,
): number {
  return panel.riskDistribution[level] ?? 0;
}

/**
 * Compares the current risk with the previous one. UNKNOWN when either is missing, which is the
 * case of a student whose risk was computed only once.
 */
export function riskTrendOf(student: StudentActivitySummary): RiskTrend {
  if (!student.riskLevel || !student.previousRiskLevel) {
    return 'UNKNOWN';
  }
  const change = severityOf(student.previousRiskLevel) - severityOf(student.riskLevel);
  if (change === 0) {
    return 'SAME';
  }
  // The index counts from RED, so a smaller one now means the student got worse.
  return change > 0 ? 'WORSENED' : 'IMPROVED';
}

/** Text of a risk trend, always spelled out so it never relies on an arrow or a color. */
export const RISK_TREND_LABELS: Readonly<Record<RiskTrend, string>> = {
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  WORSENED: 'Empeoró',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  IMPROVED: 'Mejoró',
  SAME: 'Sin cambios',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  UNKNOWN: 'Primera medición',
};

/** Students whose risk moved the given way; everyone for "ALL". */
export function filterByTrend<T extends StudentActivitySummary>(
  students: readonly T[],
  filter: TrendFilter,
): T[] {
  return filter === 'ALL' ? [...students] : students.filter(s => riskTrendOf(s) === filter);
}

/** How many students moved each way; a way nobody moved counts as 0. */
export function countTrends(
  students: readonly StudentActivitySummary[],
): Record<RiskTrend, number> {
  const counts: Record<RiskTrend, number> = { WORSENED: 0, IMPROVED: 0, SAME: 0, UNKNOWN: 0 };
  for (const student of students) {
    counts[riskTrendOf(student)] += 1;
  }
  return counts;
}

/** Approval rate of the course as a percentage with at most two decimals, or "Sin datos". */
export function approvalRateLabel(rate: number | null, i18n?: I18nPort): string {
  if (rate === null) {
    return translatedOr(i18n, 'admin.teacherPanel.noData', NO_DATA_LABEL);
  }
  return `${formatPlatformNumber(rate, '1.0-2', i18n?.locale())} %`;
}

/**
 * Adapts the freshness of a report to what the shared freshness badge reads (HU10). Only the
 * staleness matters to the badge, so a source that never published counts as stale and the
 * ingestion counters, which a report does not carry, are left at zero. Null freshness gives an
 * empty list, which the badge shows as "no freshness data".
 */
export function toFreshnessStats(freshness: DataFreshness | null): SourceIngestionStats[] {
  if (!freshness) {
    return [];
  }
  return freshness.sources.map(source => ({
    sourceTeam: source.sourceTeam,
    lastEventAt: source.lastEventAt,
    eventsProcessed: 0,
    duplicatesDiscarded: 0,
    deadLettered: 0,
    stale: source.status !== 'FRESH',
    minutesSinceLastEvent: source.minutesSinceLastEvent,
    thresholdMinutes: freshness.thresholdMinutes,
  }));
}

/** Result of a manual notice: the manual alert the Backoffice stored for it. */
export interface ManualNoticeResult {
  noticeId: string;
  createdAt: string;
  replayed: boolean;
}

/** Chronological action performed by a student (Taiga #11597). */
export interface StudentActionItem {
  id: string;
  action: string;
  category: 'challenge' | 'gamification' | 'notice' | 'session';
  badgeTone: 'primary' | 'success' | 'danger' | 'gold' | 'neutral';
  timestamp?: string | null;
  detail?: string;
}
