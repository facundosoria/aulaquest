import {
  FALLBACK_DATE_PATTERN,
  FALLBACK_DATE_TIME_PATTERN,
  formatInstant,
  RegionalFormatService,
} from '../../../../../core/format';
import { I18nPort } from '../../../../../core/i18n';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';

import {
  ArcadeTone,
  GenericMenuItem,
  GenericTableAction,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import {
  CohortStatus,
  MyCohortSummary,
} from '../../../../courses/data-access/course-cohort.models';
import {
  LivesConfig,
  LivesConfigSource,
  RiskLevel,
  StudentActivitySummary,
} from '../../../data-access/reports.models';
import { riskLevelLabel, translatedOr } from '../../../data-access/risk-labels';

import {
  RISK_LEVELS_BY_SEVERITY,
  RISK_TRENDS,
  RISK_TREND_LABELS,
  RiskFilter,
  RiskTrend,
  StudentActionItem,
  StudentIdentity,
  TrendFilter,
  countTrends,
  describeRiskFactors,
  riskTrendOf,
  severityOf,
} from './teacher-panel.models';

/**
 * Presentation of the teacher panel (HU12): what the screen prints, kept out of the components
 * so it can be tested as plain functions.
 */

/** Semaphore of every risk level. It only accompanies the text, never replaces it. */
export const RISK_SEMAPHORE: Readonly<Record<RiskLevel, string>> = {
  RED: '🔴',
  YELLOW: '🟡',
  GREEN: '🟢',
};

/** Words of a student whose risk has not been computed yet. */
export const RISK_NOT_COMPUTED_WORDS = 'Sin calcular';

/** Shown in the activity column of a student who never acted. */
export const NO_ACTIVITY_LABEL = 'Sin actividad';

/** Shown where a student has no legajo, or the account is unknown. */
export const NO_LEGAJO_LABEL = '—';
/** Name shown for a student whose account the users directory does not know. */
export const UNKNOWN_STUDENT_NAME = 'Alumno sin datos de cuenta';

/** Default zone used only by pure view helpers when no Angular formatter is supplied by a caller. */
const DEFAULT_TIME_ZONE = 'America/Argentina/Cordoba';

/** Date formatter supplied by the page so the view stays a pure, testable transformation. */
type RegionalFormatter = Pick<RegionalFormatService, 'date' | 'dateTime'>;

/** Tone of the status badge of every risk level; no risk is neutral. */
const RISK_TONES: Readonly<Record<RiskLevel, ArcadeTone>> = {
  RED: 'danger',
  YELLOW: 'gold',
  GREEN: 'success',
};

/** Tones the kit progress bar accepts: it has no neutral one. */
export type ProgressTone = 'primary' | 'gold' | 'success' | 'danger';

/** Tone of the progress bar of every risk level; no risk uses the neutral cyan. */
const PROGRESS_TONES: Readonly<Record<RiskLevel, ProgressTone>> = {
  RED: 'danger',
  YELLOW: 'gold',
  GREEN: 'success',
};

/**
 * Words of a risk level. Everything that reaches a table cell or a menu item is plain text that a
 * screen reader reads as it is, so it carries the words and never the semaphore emoji; the
 * semaphore only lives where the component has its own markup to hide it.
 */
export function riskWords(level: RiskLevel | null, i18n?: I18nPort): string {
  // A level the screen does not know has no words: it is shown as not computed.
  const words: string | undefined = level ? riskLevelLabel(level, i18n) : undefined;
  return words ?? translatedOr(i18n, 'admin.teacherPanel.riskNotComputed', RISK_NOT_COMPUTED_WORDS);
}

/**
 * An instant in the configured regional format. Without an instant it says there is no activity;
 * one that cannot be read is shown as it arrived.
 */
export function activityText(
  instant: string | null,
  i18n?: I18nPort,
  formatter?: RegionalFormatter,
): string {
  if (!instant) {
    return translatedOr(i18n, 'admin.teacherPanel.noActivity', NO_ACTIVITY_LABEL);
  }
  return (
    formatter?.dateTime(instant) ??
    formatInstant(instant, FALLBACK_DATE_TIME_PATTERN, 'es-AR', DEFAULT_TIME_ZONE)
  );
}

/** Symbol that goes before the words of every trend. It never travels alone: the words say it. */
const TREND_SYMBOLS: Readonly<Record<RiskTrend, string>> = {
  WORSENED: '▼',
  IMPROVED: '▲',
  SAME: '=',
  UNKNOWN: '•',
};

/** Words that name every group of the evolution filter, in the plural. */
const TREND_GROUP_LABELS: Readonly<Record<RiskTrend, string>> = {
  WORSENED: 'Empeoraron',
  IMPROVED: 'Mejoraron',
  SAME: 'Sin cambios',
  // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
  UNKNOWN: 'Primera medición',
};

/** How the risk of a student moved, ready to print: the words, a symbol and from where to where. */
export interface EvolutionView {
  trend: RiskTrend;
  words: string;
  symbol: string;
  /** Risk before the last computation with its semaphore, or null when there is no reference. */
  from: string | null;
  /** Risk now with its semaphore. */
  to: string;
}

function evolutionOf(student: StudentActivitySummary, i18n?: I18nPort): EvolutionView {
  const trend = riskTrendOf(student);
  return {
    trend,
    words: translatedOr(i18n, `admin.teacherPanel.trend.${trend}`, RISK_TREND_LABELS[trend]),
    symbol: TREND_SYMBOLS[trend],
    from: trend === 'UNKNOWN' ? null : riskWords(student.previousRiskLevel, i18n),
    to: riskWords(student.riskLevel, i18n),
  };
}

/** "4 aprobados", "1 aprobado": the count with its noun in the right number. */
export function countedText(count: number, singular: string, plural: string): string {
  return `${count} ${count === 1 ? singular : plural}`;
}

/** Visual state of one heart icon representing a student's lives pool. */
export interface HeartLifeView {
  filled: boolean;
}

/** Builds an array of filled and empty hearts matching lives and maxLives. */
export function buildHeartLives(lives: number, maxLives: number): HeartLifeView[] {
  const total = Math.max(1, maxLives);
  const active = Math.min(Math.max(0, lives), total);
  return Array.from({ length: total }, (_, i) => ({ filled: i < active }));
}

/**
 * Most hearts drawn in a row. A maximum above it (PAR-12 has no upper bound on this side) is shown
 * as one heart and the numbers, so a cell never grows into an endless row of icons.
 */
export const MAX_DRAWN_HEARTS = 10;

/** How the lives of a student are drawn: the hearts, and what does not fit in them. */
export interface LivesHeartsView {
  current: number;
  max: number;
  /** One per life of the maximum, the first `min(current, max)` filled. Empty when compact. */
  hearts: HeartLifeView[];
  /** Lives above the maximum (kept when PAR-12 was lowered); 0 when there are none. */
  extra: number;
  /** True when the maximum is too large to draw: one heart and the numbers instead. */
  compact: boolean;
}

/**
 * The hearts of `current` lives out of `max`: `current` filled and the rest empty. Lives above the
 * maximum are never cut: the maximum is drawn full and the rest is counted apart, as `extra`.
 */
export function livesHeartsView(current: number, max: number): LivesHeartsView {
  const lives = Math.max(0, current);
  const pool = Math.max(1, max);
  const compact = pool > MAX_DRAWN_HEARTS;
  return {
    current: lives,
    max: pool,
    hearts: compact ? [] : buildHeartLives(lives, pool),
    extra: Math.max(0, lives - pool),
    compact,
  };
}

/** Notes that say where the maximum of lives comes from when the cohort has no PAR-12 of its own. */
const LIVES_SOURCE_NOTES: Readonly<Partial<Record<LivesConfigSource, string>>> = {
  GLOBAL: 'admin.teacherPanel.lives.sourceGlobal',
  FACTORY_DEFAULT: 'admin.teacherPanel.lives.sourceFactoryDefault',
};

/**
 * i18n key of the note that says the hearts follow a maximum that is not the cohort's own (the
 * global PAR-12, or the factory default). Null for the cohort's own configuration or none at all.
 */
export function livesSourceNoteKey(source: LivesConfigSource | null | undefined): string | null {
  return (source ? LIVES_SOURCE_NOTES[source] : undefined) ?? null;
}

/** A count of lives the panel can draw: a whole number, 0 or more. */
const asLives = (value: number | null | undefined): number | null =>
  typeof value === 'number' && Number.isInteger(value) && value >= 0 ? value : null;

/** A maximum of lives the panel can draw: a whole number, 1 or more. */
const asMaxLives = (value: number | null | undefined): number | null => {
  const lives = asLives(value);
  return lives !== null && lives > 0 ? lives : null;
};

/** One student of the table, with everything the screen prints already worked out. */
export interface StudentRowView {
  studentId: string;
  /** Course of the enrollment: the same for every row of a course, one per row on the platform. */
  courseId: string;
  /** Name of the account, or a notice that the account is unknown. */
  name: string;
  /** Name as the student table lists it: "Last names, First names"; the notice for an unknown account. */
  listName: string;
  /** What the student column sorts by: last names, then first names; the notice for an unknown account. */
  sortName: string;
  /** Email of the account; empty when it is unknown or private. The student id is never shown. */
  email: string;
  /** False when the users directory does not know the account. */
  hasAccount: boolean;
  legajo: string;
  /** Photo of the account, when it has one; the avatar shows the initials otherwise. */
  avatarUrl?: string;
  /** Risk in words only, e.g. "Riesgo alto"; the semaphore emoji is never part of it. */
  riskWords: string;
  /** Position of the risk by severity (0 is the most severe), which the status column sorts by. */
  riskRank: number;
  riskTone: ArcadeTone;
  progressTone: ProgressTone;
  /** Risk factors one by one, for the detail. */
  factorList: string[];
  evolution: EvolutionView;
  /** When the risk was last computed. */
  computedAt: string;
  lastActivity: string;
  attempts: number;
  passed: number;
  /** "4 aprobados" */
  passedText: string;
  /** Maximum of the progress bar: never zero, so a student without attempts shows an empty bar. */
  progressMax: number;
  failed: number;
  /** "6 fallidos" */
  failedText: string;
  livesExhausted: number;
  /** Times the lives of the student ran out, in words: "1 vez", "3 veces". */
  livesExhaustedText: string;
  level: number | null;
  currentXp: number | null;
  levelXp: number | null;
  /**
   * Lives the student has now (T08), or null without a balance. Hearts are drawn only when both
   * this and `maxLives` are known; otherwise the panel keeps showing the times they ran out.
   */
  lives: number | null;
  /** Effective PAR-12 maximum of the cohort, or null when the panel did not report it. */
  maxLives: number | null;
  /** Where `maxLives` was resolved from; null when it did not come from the cohort config. */
  livesSource: LivesConfigSource | null;
  coins: number | null;
  actions: StudentActionItem[];
}

/**
 * Rows of the student table, in the order given. The panel carries ids and no names, so each row
 * takes its name, email and legajo from the users directory; a student the directory does not know
 * reads as a student without account data, with no email and no legajo. Its id is an internal code
 * that tells a teacher nothing, so it is never shown.
 *
 * @param students students as the panel lists them
 * @param identities users directory indexed by account id; empty when it could not be read
 */

/** Generates activity summary items for the student from aggregated metrics (Taiga #11597). */
export function buildStudentActions(
  student: StudentActivitySummary,
  studentName: string,
  i18n?: I18nPort,
  formatter?: RegionalFormatter,
): StudentActionItem[] {
  const actions: StudentActionItem[] = [];

  const challengesPassed = student.challenges_passed ?? student.challengesPassed ?? 0;

  if (challengesPassed > 0) {
    const actionText = i18n
      ? challengesPassed === 1
        ? i18n.t('admin.teacherPanel.actions.passedSingle')
        : i18n.t('admin.teacherPanel.actions.passedPlural', { count: challengesPassed })
      : // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
        `Aprobó ${challengesPassed === 1 ? '1 desafío' : `${challengesPassed} desafíos`}`;

    const detailText = i18n
      ? i18n.t('admin.teacherPanel.actions.passedDetail')
      : 'Suma XP y recompensas en el curso.';

    actions.push({
      id: `act-pass-${student.studentId}`,
      action: actionText,
      category: 'challenge',
      badgeTone: 'success',
      timestamp: null,
      detail: detailText,
    });
  }

  if (student.failed > 0) {
    const actionText = i18n
      ? student.failed === 1
        ? i18n.t('admin.teacherPanel.actions.failedSingle')
        : i18n.t('admin.teacherPanel.actions.failedPlural', { count: student.failed })
      : // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
        `Registró ${student.failed === 1 ? '1 intento fallido' : `${student.failed} intentos fallidos`}`;

    const detailText = i18n
      ? i18n.t('admin.teacherPanel.actions.failedDetail')
      : // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
        'Intentos pendientes de superación.';

    actions.push({
      id: `act-fail-${student.studentId}`,
      action: actionText,
      category: 'challenge',
      badgeTone: 'danger',
      timestamp: null,
      detail: detailText,
    });
  }

  if (student.livesExhausted > 0) {
    const actionText = i18n
      ? i18n.t('admin.teacherPanel.actions.livesExhausted')
      : // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
        'Agotó vidas en la plataforma';

    const detailText = i18n
      ? student.livesExhausted === 1
        ? i18n.t('admin.teacherPanel.actions.livesExhaustedDetailSingle')
        : i18n.t('admin.teacherPanel.actions.livesExhaustedDetailPlural', {
            count: student.livesExhausted,
          })
      : // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
        `Se quedó sin vidas ${student.livesExhausted === 1 ? '1 vez' : `${student.livesExhausted} veces`}.`;

    actions.push({
      id: `act-lives-${student.studentId}`,
      action: actionText,
      category: 'gamification',
      badgeTone: 'gold',
      timestamp: null,
      detail: detailText,
    });
  }

  if (student.lastActivityAt) {
    const actionText = i18n
      ? i18n.t('admin.teacherPanel.actions.lastActivity')
      : // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
        'Última actividad en el curso';

    const detailText = i18n
      ? i18n.t('admin.teacherPanel.actions.lastActivityDetail', { name: studentName })
      : `Registro del alumno ${studentName}.`;

    actions.push({
      id: `act-session-${student.studentId}`,
      action: actionText,
      category: 'session',
      badgeTone: 'neutral',
      timestamp: activityText(student.lastActivityAt, i18n, formatter),
      detail: detailText,
    });
  }

  return actions;
}

/**
 * @param livesConfig effective PAR-12 of the cohort, as the panel reports it (HU24); without it no
 *   hearts are drawn and the panel keeps showing the times the lives ran out
 */
export function toStudentRows(
  students: readonly StudentActivitySummary[],
  identities: ReadonlyMap<string, StudentIdentity>,
  i18n?: I18nPort,
  livesConfig?: LivesConfig | null,
  formatter?: RegionalFormatter,
): StudentRowView[] {
  const configMaxLives = asMaxLives(livesConfig?.maxLives);
  return students.map(student => {
    const identity = identities.get(student.studentId);
    const name = identity?.name ?? '';
    const factorList = describeRiskFactors(student.riskFactors, i18n);
    const unknownName = translatedOr(
      i18n,
      'admin.teacherPanel.unknownStudent',
      UNKNOWN_STUDENT_NAME,
    );
    // Gamification fields: only use verified contract values provided by the backend.
    // Never fabricate arbitrary balances or fallback curves when omitted by the backend.
    // Lives: the balance of T08 and the maximum of the cohort PAR-12 (HU24); the older per-student
    // fields only stand in when the new ones are missing.
    // A null balance is T08 saying it has none: only an absent field falls back to the older one.
    const lives = asLives(
      student.currentLives !== undefined ? student.currentLives : student.lives,
    );
    const maxLives = configMaxLives ?? asMaxLives(student.maxLives);
    const livesSource = configMaxLives !== null ? (livesConfig?.source ?? null) : null;

    const level: number | null = student.level ?? null;
    const currentXp: number | null = student.currentXp ?? null;
    const levelXp: number | null = student.levelXp ?? null;

    const coins = student.coins ?? null;
    const shownName: string = name === '' ? unknownName : name;
    const firstNames: string = identity?.firstNames ?? '';
    const lastNames: string = identity?.lastNames ?? '';
    const hasSplitName: boolean = firstNames !== '' || lastNames !== '';
    const actions = buildStudentActions(student, shownName, i18n, formatter);
    const passedText = i18n?.has('admin.teacherPanel.passedPlural')
      ? student.passed === 1
        ? i18n.t('admin.teacherPanel.passedSingle')
        : i18n.t('admin.teacherPanel.passedPlural', { count: student.passed })
      : countedText(student.passed, 'aprobado', 'aprobados');
    const failedText = i18n?.has('admin.teacherPanel.failedPlural')
      ? student.failed === 1
        ? i18n.t('admin.teacherPanel.failedSingle')
        : i18n.t('admin.teacherPanel.failedPlural', { count: student.failed })
      : countedText(student.failed, 'fallido', 'fallidos');
    const livesExhaustedText = i18n?.has('admin.teacherPanel.livesExhaustedPlural')
      ? student.livesExhausted === 1
        ? i18n.t('admin.teacherPanel.livesExhaustedSingle')
        : i18n.t('admin.teacherPanel.livesExhaustedPlural', { count: student.livesExhausted })
      : countedText(student.livesExhausted, 'vez', 'veces');
    return {
      studentId: student.studentId,
      courseId: student.courseId,
      name: shownName,
      listName: hasSplitName
        ? [lastNames, firstNames].filter(part => part !== '').join(', ')
        : shownName,
      sortName: hasSplitName ? `${lastNames} ${firstNames}`.trim() : shownName,
      email: identity?.email ?? '',
      hasAccount: identity !== undefined,
      legajo: identity?.legajo ?? NO_LEGAJO_LABEL,
      ...(identity?.avatarUrl ? { avatarUrl: identity.avatarUrl } : {}),
      riskWords: riskWords(student.riskLevel, i18n),
      riskRank: severityOf(student.riskLevel),
      riskTone: student.riskLevel ? (RISK_TONES[student.riskLevel] ?? 'neutral') : 'neutral',
      progressTone: student.riskLevel
        ? (PROGRESS_TONES[student.riskLevel] ?? 'primary')
        : 'primary',
      factorList,
      evolution: evolutionOf(student, i18n),
      computedAt: activityText(student.riskComputedAt, i18n, formatter),
      lastActivity: activityText(student.lastActivityAt, i18n, formatter),
      attempts: student.attempts,
      passed: student.passed,
      passedText,
      progressMax: Math.max(student.attempts, 1),
      failed: student.failed,
      failedText,
      livesExhausted: student.livesExhausted,
      livesExhaustedText,
      level,
      currentXp,
      levelXp,
      lives,
      maxLives,
      livesSource,
      coins,
      actions,
    };
  });
}

/**
 * Items of the risk filter menu: everyone first, then each level from the most severe, every one
 * with how many of the given students it holds. Pass the students the other filter lets through,
 * so the numbers match what the table would show if the item were picked.
 */
export function riskFilterItems(
  students: readonly StudentActivitySummary[],
  i18n?: I18nPort,
): GenericMenuItem[] {
  const all: GenericMenuItem = { id: 'ALL', label: allItemLabel(students.length, i18n) };
  const levels = RISK_LEVELS_BY_SEVERITY.map(level => ({
    id: level,
    label: `${riskWords(level, i18n)} (${students.filter(student => student.riskLevel === level).length})`,
  }));
  return [all, ...levels];
}

/**
 * Items of the evolution filter menu: everyone first, then each way a risk can move, every one with
 * how many of the given students moved that way (the ones the risk filter lets through).
 */
export function trendFilterItems(
  students: readonly StudentActivitySummary[],
  i18n?: I18nPort,
): GenericMenuItem[] {
  const counts = countTrends(students);
  const all: GenericMenuItem = { id: 'ALL', label: allItemLabel(students.length, i18n) };
  const groups = RISK_TRENDS.map(trend => ({
    id: trend,
    label: `${translatedOr(i18n, `admin.teacherPanel.trendGroup.${trend}`, TREND_GROUP_LABELS[trend])} (${counts[trend]})`,
  }));
  return [all, ...groups];
}

/** "Todos (12)": the first item of both filter menus. */
function allItemLabel(count: number, i18n?: I18nPort): string {
  return translatedOr(i18n, 'admin.teacherPanel.filterAll', `Todos (${count})`, { count });
}

/** Reads the id of a menu item back as an evolution filter; anything unknown means everyone. */
export function toTrendFilter(value: string | undefined): TrendFilter {
  return RISK_TRENDS.find(trend => trend === value) ?? 'ALL';
}

/** Reads the id of a menu item back as a filter; anything unknown means everyone. */
export function toRiskFilter(value: string | undefined): RiskFilter {
  return RISK_LEVELS_BY_SEVERITY.find(level => level === value) ?? 'ALL';
}

/** Page in force, first and last position (1-based) it shows, and the number of pages. */
export interface PageWindow {
  page: number;
  from: number;
  to: number;
  pageCount: number;
}

/**
 * Which rows a page shows. An empty list has one empty page, and a page outside the list is
 * brought back to the nearest one, so a page that no longer exists never leaves the table empty.
 *
 * @param page 1-based page asked for
 * @param pageSize rows per page
 * @param total rows in the whole list
 */
export function pageWindow(page: number, pageSize: number, total: number): PageWindow {
  const pageCount = Math.max(1, Math.ceil(total / pageSize));
  const current = Math.min(Math.max(page, 1), pageCount);
  const from = total === 0 ? 0 : (current - 1) * pageSize + 1;
  const to = Math.min(current * pageSize, total);
  return { page: current, from, to, pageCount };
}

/**
 * Columns of the student table. Every data column sorts from its header; the kit table sorts the
 * value of the row under the column key, so `toTableRows` keeps there what the column sorts by and
 * the words in `<key>Text`.
 */
export const STUDENT_TABLE_COLUMNS: GenericTableColumn[] = [
  { key: 'legajo', header: 'Legajo', sortable: true },
  { key: 'student', header: 'Alumno', sortable: true },
  { key: 'challenges', header: 'Intentos', sortable: true },
  { key: 'passed', header: 'Aprobados', sortable: true },
  { key: 'failed', header: 'Reprobados', sortable: true },
  // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
  { key: 'status', header: 'Estado académico', sortable: true },
  // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
  { key: 'gamification', header: 'Gamificación', sortable: true },
];

/** Key of the gamification column, which is left out when no student has gamification data. */
const GAMIFICATION_COLUMN = 'gamification';

/**
 * Whether any student of the panel has something the gamification column can draw: a level, a
 * balance of coins, or lives with a maximum to draw them against. The backend does not send level,
 * XP or coins today, so without lives the column would be a column of dashes: the page leaves it
 * out instead of inventing values. XP on its own does not count: the cell draws it nowhere (it
 * only goes with a level), so a column kept for it would still be a column of dashes.
 *
 * @param students students as the panel lists them
 * @param livesConfig effective PAR-12 of the cohort, as the panel reports it
 */
export function hasGamificationData(
  students: readonly StudentActivitySummary[],
  livesConfig?: LivesConfig | null,
): boolean {
  const configMaxLives = asMaxLives(livesConfig?.maxLives);
  return students.some(student => {
    const lives = asLives(
      student.currentLives !== undefined ? student.currentLives : student.lives,
    );
    const maxLives = configMaxLives ?? asMaxLives(student.maxLives);
    return (
      (student.level ?? null) !== null ||
      (student.coins ?? null) !== null ||
      (lives !== null && maxLives !== null)
    );
  });
}

/**
 * Returns localized student table columns when an i18n dictionary is active. The attempts are
 * three columns (all of them, the passed ones and the failed ones), each with a help text when the
 * dictionary has one, so a count is never read as another.
 *
 * @param withCourse adds the course of each row, for the panel of the whole platform
 * @param withAccountData shows the student file id and the email; users-service only gives both to an
 *   ADMIN (the same role that reads the panel of the whole platform), so for a PROFESSOR the two
 *   columns are left out instead of being columns full of dashes
 * @param withGamification shows the gamification column; false when no student has data for it
 */
export function buildStudentTableColumns(
  i18n?: I18nPort,
  withCourse = false,
  withAccountData = true,
  withGamification = true,
): GenericTableColumn[] {
  const localized = i18n?.has('admin.teacherPanel.columns.challenges') === true;
  const header = (column: GenericTableColumn): GenericTableColumn => {
    if (!localized) {
      return column;
    }
    const helpKey = `admin.teacherPanel.columnHelp.${column.key}`;
    return {
      key: column.key,
      header: translatedOr(i18n, `admin.teacherPanel.columns.${column.key}`, column.header),
      sortable: column.sortable,
      ...(i18n.has(helpKey) ? { help: i18n.t(helpKey) } : {}),
    };
  };
  const course: GenericTableColumn = localized
    ? { key: 'course', header: i18n.t('admin.teacherPanel.columns.course'), sortable: true }
    : { key: 'course', header: 'Curso', sortable: true };
  const base = STUDENT_TABLE_COLUMNS.map(header);
  // Legajo, student and email identity data come first, then course and metrics.
  return [
    ...(withAccountData ? [base[0]] : []),
    base[1],
    ...(withCourse ? [course] : []),
    ...base.slice(2).filter(column => withGamification || column.key !== GAMIFICATION_COLUMN),
  ];
}

/** Id of the row action that opens the detail of a student. */
export const DETAIL_ACTION = 'detail';

/** Id of the row action that sends a reminder to one student. */
export const REMIND_ACTION = 'remind';

/** Row actions of the student table. */
export const STUDENT_TABLE_ACTIONS: GenericTableAction[] = [
  { id: DETAIL_ACTION, label: 'Detalle' },
];

/** Row actions of the student table in the active language. */
export function buildStudentTableActions(i18n?: I18nPort, canRemind = false): GenericTableAction[] {
  const actions: GenericTableAction[] = [
    {
      id: DETAIL_ACTION,
      label: translatedOr(i18n, 'admin.teacherPanel.detailAction', STUDENT_TABLE_ACTIONS[0].label),
    },
  ];
  if (canRemind) {
    actions.push({
      id: REMIND_ACTION,
      label: translatedOr(i18n, 'admin.teacherPanel.remindAction', 'Enviar recordatorio'),
    });
  }
  return actions;
}

/** Separator of the course and the student in the row id of the panel of the whole platform. */
const ROW_KEY_SEPARATOR = '|';

/**
 * Id of a row of the panel of the whole platform: the course and the student, because a student
 * enrolled in two courses has a row in each.
 */
export function platformRowKey(courseId: string, studentId: string): string {
  return `${courseId}${ROW_KEY_SEPARATOR}${studentId}`;
}

/** The student of a row id, whether it is a plain student id or the key of a platform row. */
export function studentIdOfRowKey(key: string): string {
  const at = key.lastIndexOf(ROW_KEY_SEPARATOR);
  return at < 0 ? key : key.slice(at + 1);
}

/**
 * Rows of the kit table, in the order given. The id travels in the row so the Detail action can say
 * which student it was asked for; the rest is text: who, attempts passed and failed, and the
 * risk. The reasons, how the risk moved and the last activity live in the detail.
 *
 * @param courseName names the course of each row, for the panel of the whole platform: then the
 *   row id is the course and the student, and the row says its course
 */
export function toTableRows(
  rows: readonly StudentRowView[],
  courseName?: (courseId: string) => string,
): GenericTableRow[] {
  return rows.map(row => {
    const gamificationSegments: string[] = [];
    if (row.level !== null) {
      gamificationSegments.push(`Nivel ${row.level}`);
    }
    if (row.currentXp !== null && row.levelXp !== null) {
      gamificationSegments.push(`${row.currentXp}/${row.levelXp} XP`);
    }
    if (row.lives !== null && row.maxLives !== null) {
      gamificationSegments.push(`${row.lives}/${row.maxLives} vidas`);
    }
    if (row.coins !== null) {
      gamificationSegments.push(`${row.coins} monedas`);
    }
    return {
      id: courseName ? platformRowKey(row.courseId, row.studentId) : row.studentId,
      legajo: legajoSortValue(row.legajo),
      legajoText: row.legajo,
      student: row.sortName,
      studentText: row.listName,
      email: row.email,
      ...(courseName ? { course: courseName(row.courseId) } : {}),
      // Each sortable cell holds what its column sorts by, and `<key>Text` the words it shows.
      challenges: row.attempts,
      challengesText: `${row.passed}/${row.attempts} · ${row.passedText} · ${row.failedText}`,
      // The cell draws the share of the attempts that passed, so the column sorts by that share
      // (2 of 2 above 10 of 30), never by the count. The failed cell is a plain count.
      passed: passedShare(row),
      failed: row.failed,
      status: row.riskRank,
      statusText: row.riskWords,
      gamification: gamificationRank(row),
      gamificationText: gamificationSegments.length > 0 ? gamificationSegments.join(' · ') : '—',
    };
  });
}

/**
 * Share of the attempts of a student that passed, from 0 to 100: what the progress bar of the
 * passed column draws (`passed` over `progressMax`), so a student without attempts is at 0.
 */
function passedShare(row: Pick<StudentRowView, 'passed' | 'progressMax'>): number {
  return row.progressMax > 0 ? (row.passed / row.progressMax) * 100 : 0;
}

/** Most digits a legajo can have and still be an exact number (`Number.MAX_SAFE_INTEGER` has 16). */
const MAX_NUMERIC_LEGAJO_DIGITS = 15;

/**
 * What the legajo column sorts by. The kit compares two cells as numbers only when both are
 * numbers, and as text otherwise, so a legajo made only of digits travels as a number ("99999"
 * before "100000") and any other one as text ("L-1234"). A list that mixes both kinds compares each
 * mixed pair as text, which can place a numeric legajo among the textual ones by its digits as
 * words; the legajo is free text on the account (up to 20 characters), so that case stays as it is.
 * The words with their leading zeros are kept in `legajoText`. A student without legajo sorts
 * as an empty text, before every other one when ascending.
 */
export function legajoSortValue(legajo: string): number | string {
  if (legajo === NO_LEGAJO_LABEL) {
    return '';
  }
  const digitsOnly: boolean = /^\d+$/.test(legajo);
  return digitsOnly && legajo.length <= MAX_NUMERIC_LEGAJO_DIGITS ? Number(legajo) : legajo;
}

/** Gamification value of a student without a level: below every real level. */
const NO_GAMIFICATION_RANK = -1;

/**
 * What the gamification column sorts by: the level, plus how far the student is through it (the
 * XP over the XP of the level, never reaching the next level). A student without a level ranks
 * below all the others.
 */
export function gamificationRank(
  row: Pick<StudentRowView, 'level' | 'currentXp' | 'levelXp'>,
): number {
  if (row.level === null || !Number.isFinite(row.level)) {
    return NO_GAMIFICATION_RANK;
  }
  if (
    row.currentXp === null ||
    row.levelXp === null ||
    !Number.isFinite(row.currentXp) ||
    !Number.isFinite(row.levelXp) ||
    row.levelXp <= 0
  ) {
    return row.level;
  }
  const progress: number = Math.min(Math.max(row.currentXp / row.levelXp, 0), 0.999);
  return row.level + progress;
}

/** Student ids of the given table rows; a row without a text id is left out. */
export function rowStudentIds(rows: readonly GenericTableRow[]): string[] {
  return rows
    .map(row => row['id'])
    .filter((id): id is string => typeof id === 'string')
    .map(studentIdOfRowKey);
}

/** True when both lists hold the same ids in the same order. */
export function sameIds(a: readonly string[], b: readonly string[]): boolean {
  return a.length === b.length && a.every((id, index) => id === b[index]);
}

/** Words of each cohort status in the course picker. */
export const COHORT_STATUS_LABELS: Readonly<Record<CohortStatus, string>> = {
  ACTIVE: 'En curso',
  DRAFT: 'Sin empezar',
  ARCHIVED: 'Finalizado',
};

/** A date of a cohort; the stored value is a calendar day and must be read in UTC. */
function courseDateText(date: string, locale: string, formatter?: RegionalFormatter): string {
  return (
    formatter?.date(date, 'UTC') ??
    formatInstant(date, FALLBACK_DATE_PATTERN, locale, 'UTC', FALLBACK_DATE_PATTERN)
  );
}

/** What the course name and its status and dates are read from: a cohort of either T02 endpoint. */
export type CohortNameSource = Pick<MyCohortSummary, 'status' | 'startDate' | 'endDate'> & {
  courseBaseName?: string | null;
  settings?: Record<string, unknown>;
};

/**
 * Name of the course of a cohort: its course base name or, when T02 leaves it empty, the display
 * name kept in its settings (as `CoursesService.getCohortById` reads it). Empty when it has neither.
 */
export function cohortName(cohort: CohortNameSource): string {
  // An empty course base name counts as missing, not only a null one.
  const baseName = cohort.courseBaseName?.trim() ?? '';
  if (baseName !== '') {
    return baseName;
  }
  const displayName = cohort.settings?.['displayName'];
  return typeof displayName === 'string' ? displayName.trim() : '';
}

/** Status and dates of a cohort, e.g. "En curso · 03/08/2026 – 27/11/2026". */
export function cohortStatusAndDates(
  cohort: CohortNameSource,
  locale: string,
  i18n?: I18nPort,
  formatter?: RegionalFormatter,
): string {
  const spanish: string = COHORT_STATUS_LABELS[cohort.status] ?? cohort.status;
  const status = translatedOr(i18n, `admin.teacherPanel.cohortStatus.${cohort.status}`, spanish);
  return (
    `${status} · ` +
    `${courseDateText(cohort.startDate, locale, formatter)} – ${courseDateText(cohort.endDate, locale, formatter)}`
  );
}

/** Shown under the heading of a course whose name could not be read. */
export const COURSE_NAME_UNAVAILABLE = 'No se pudo leer el nombre del curso.';

/** Said as the name of a course nobody could read, instead of showing a piece of its identifier. */
export const UNNAMED_COURSE = 'Curso sin nombre';

/** The course on screen, as the panel names it above the students. */
export interface CourseHeadingView {
  /** Name of the course, or "unnamed course" when the name could not be read. */
  name: string;
  /** Status and dates of the cohort, or why the name is missing. */
  detail: string;
}

/**
 * How the panel names its course: by the course name, with the status and dates of the cohort so
 * two cohorts of the same course can be told apart. When the cohort could not be read (T02 down, a
 * 403 for an ADMIN, a 404, a cohort without a name) it says the course has no name and why, and
 * never shows the identifier, which tells a person nothing.
 *
 * @param cohort that cohort as T02 answered it, from the course catalog or read by its id;
 *   undefined when it could not be read
 * @param locale the app `LOCALE_ID` the dates are formatted with
 * @param i18n translation port, when the caller has one
 */
export function toCourseHeading(
  cohort: CohortNameSource | undefined,
  locale: string,
  i18n?: I18nPort,
  formatter?: RegionalFormatter,
): CourseHeadingView {
  const name = cohort ? cohortName(cohort) : '';
  if (cohort && name !== '') {
    return { name, detail: cohortStatusAndDates(cohort, locale, i18n, formatter) };
  }
  return {
    name: translatedOr(i18n, 'admin.courseCatalog.unnamed', UNNAMED_COURSE),
    detail: translatedOr(i18n, 'admin.teacherPanel.courseNameUnavailable', COURSE_NAME_UNAVAILABLE),
  };
}

/** What the screen says when the panel cannot be shown. */
export interface PanelFailure {
  title: string;
  message: string;
  /** True when trying again can help: a 403 or a 404 will answer the same next time. */
  retryable: boolean;
}

const HTTP_BAD_REQUEST = 400;
const HTTP_FORBIDDEN = 403;
const HTTP_NOT_FOUND = 404;

/**
 * Turns a failed panel request into the message of the screen. A 403 never carries data and says
 * so plainly; the backend text is not shown because it can name the rule that denied access.
 */
export function describePanelFailure(error: unknown, i18n?: I18nPort): PanelFailure {
  const failure = panelFailureOf(error);
  const kind = failureKind(error);
  return {
    title: translatedOr(i18n, `admin.teacherPanel.failure.${kind}Title`, failure.title),
    message: translatedOr(i18n, `admin.teacherPanel.failure.${kind}Message`, failure.message),
    retryable: failure.retryable,
  };
}

/** Which of the four messages a failed panel request gets. */
function failureKind(error: unknown): 'forbidden' | 'notFound' | 'badRequest' | 'generic' {
  const status = httpStatusOf(error);
  if (status === HTTP_FORBIDDEN) {
    return 'forbidden';
  }
  if (status === HTTP_NOT_FOUND) {
    return 'notFound';
  }
  return status === HTTP_BAD_REQUEST ? 'badRequest' : 'generic';
}

/** The Spanish message of a failed panel request, for callers without the port. */
function panelFailureOf(error: unknown): PanelFailure {
  const status = httpStatusOf(error);
  switch (status) {
    case HTTP_FORBIDDEN:
      return {
        title: 'Sin acceso a este curso',
        // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
        message: 'No tenés permiso para ver el panel de este curso.',
        retryable: false,
      };
    case HTTP_NOT_FOUND:
      return {
        title: 'No encontramos este curso en el panel',
        message:
          // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
          'El curso no está disponible en el panel: puede que no exista, que todavía no tenga datos o que no tengas acceso. Revisá el curso elegido.',
        retryable: false,
      };
    case HTTP_BAD_REQUEST:
      return {
        // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
        title: 'Identificador de curso inválido',
        // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
        message: 'El identificador del curso no es válido. Revisalo e intentá de nuevo.',
        retryable: false,
      };
    default:
      return {
        title: 'No se pudo cargar el panel',
        // i18n-exempt: Spanish fallback when there is no I18nPort; the dictionaries hold the translation
        message: 'Hubo un problema al leer el panel del curso. Podés intentar de nuevo.',
        retryable: true,
      };
  }
}

/**
 * True when the backend answered 403: the user has no access to the course, or no longer has it.
 * A panel that was on screen does not outlive that answer, because data the user may not see is
 * not kept.
 */
export function isAccessDenied(error: unknown): boolean {
  return httpStatusOf(error) === HTTP_FORBIDDEN;
}
