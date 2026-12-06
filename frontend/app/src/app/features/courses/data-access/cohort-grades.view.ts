import { formatPlatformNumber, numberSeparators } from '../../../core/format';
import { CohortParticipant, isParticipantInactive } from './cohort-participant.models';
import {
  CourseGradeBreakdown,
  CourseGradeChallenge,
  CourseGradeMatrix,
  CourseGradeMatrixCell,
  CourseGradeStatus,
  GradeCellState,
  GradeContentType,
  GradebookCell,
  GradebookColumn,
  GradebookRoadmapDto,
  GradebookRow,
  GradebookStudent,
} from './cohort-grades.models';
import { neutralizeCsvFormula } from '../../../core/utils/csv-formula';

/** Trimmed text, or null when it is missing or blank. */
const nonBlank = (value: string | null | undefined): string | null => {
  const trimmed = value?.trim() ?? '';
  return trimmed.length > 0 ? trimmed : null;
};

const byOrder = <T extends { sortOrder?: number | null }>(a: T, b: T): number =>
  (a.sortOrder ?? Number.MAX_SAFE_INTEGER) - (b.sortOrder ?? Number.MAX_SAFE_INTEGER);

/** Maps a roadmap node type to Motor's challenge content type when known. */
export function roadmapNodeContentType(type: string | null | undefined): GradeContentType | null {
  switch (type?.trim().toUpperCase()) {
    case 'PRACTICAL_CHALLENGE':
    case 'PRACTICAL':
      return 'PRACTICAL';
    case 'THEORETICAL_CHALLENGE':
    case 'THEORETICAL':
    case 'EXAM':
      return 'THEORETICAL';
    default:
      return null;
  }
}

/**
 * Challenge columns of a cohort, in roadmap order (section, then node). A challenge placed in
 * several nodes keeps its first position and is mandatory when any of its nodes is.
 */
export function gradebookColumns(roadmap: GradebookRoadmapDto | null): GradebookColumn[] {
  const columns = new Map<string, GradebookColumn>();
  for (const section of [...(roadmap?.sections ?? [])].sort(byOrder)) {
    for (const node of [...(section.nodes ?? [])].sort(byOrder)) {
      const challengeId = node.challengeId?.trim();
      if (!challengeId) {
        continue;
      }
      const contentType = roadmapNodeContentType(node.type);
      const known = columns.get(challengeId);
      if (known) {
        known.mandatory ||= node.mandatory === true;
        known.contentType ??= contentType;
        continue;
      }
      columns.set(challengeId, {
        challengeId,
        title: nonBlank(node.name) ?? challengeId,
        sectionId: section.id,
        sectionName: section.name?.trim() ?? '',
        mandatory: node.mandatory === true,
        approvalThreshold: null,
        ...(contentType ? { contentType } : {}),
      });
    }
  }
  return [...columns.values()];
}

/**
 * Columns Motor can grade. Motor drops drafts and challenges it cannot show, so a roadmap
 * node pointing to one of those is not a column; Motor's title, content type and threshold win.
 */
export function gradedColumns(
  columns: GradebookColumn[],
  matrix: CourseGradeMatrix | null,
  untitled = '',
): GradebookColumn[] {
  if (!matrix) {
    return [];
  }
  const graded = new Map(matrix.challenges.map(challenge => [challenge.challengeId, challenge]));
  return columns
    .filter(column => graded.has(column.challengeId))
    .map(column => {
      const challenge = graded.get(column.challengeId);
      const contentType = challenge?.contentType ?? column.contentType ?? null;
      return {
        ...column,
        title: nonBlank(challenge?.title) ?? nonBlank(column.title) ?? untitled,
        approvalThreshold: challenge?.approvalThreshold ?? null,
        ...(contentType ? { contentType } : {}),
      };
    });
}

/**
 * Validated, active students of the cohort, keeping the order from the backend (no frontend re-sorting).
 */
export function toGradebookStudents(participants: CohortParticipant[]): GradebookStudent[] {
  return participants
    .filter(
      participant =>
        participant.role === 'STUDENT' &&
        participant.status?.trim().toUpperCase() === 'VALIDATED' &&
        !isParticipantInactive(participant.status),
    )
    .map(participant => ({
      userId: participant.userId,
      fullName: participantName(participant),
      studentNumber: nonBlank(participant.studentNumber),
      groupIds: participantGroupIds(participant),
    }));
}

/** Validated, active students of the cohort, sorted by name. */
export function gradebookStudents(participants: CohortParticipant[]): GradebookStudent[] {
  return toGradebookStudents(participants).sort((a, b) =>
    a.fullName.localeCompare(b.fullName, 'es', { sensitivity: 'base' }),
  );
}

function participantName(participant: CohortParticipant): string {
  const full = nonBlank(participant.fullName);
  if (full) {
    return full;
  }
  const parts = [participant.lastName, participant.firstName].map(nonBlank).filter(Boolean);
  return parts.length ? parts.join(', ') : participant.email;
}

function participantGroupIds(participant: CohortParticipant): string[] {
  const ids = new Set((participant.groups ?? []).map(group => group.id));
  if (participant.groupId) {
    ids.add(participant.groupId);
  }
  return [...ids];
}

/** Maps Motor's cell to what the professor needs to know; a missing cell was never started. */
export function gradeCellState(cell: CourseGradeMatrixCell | undefined): GradeCellState {
  if (!cell) {
    return 'notStarted';
  }
  if (cell.pendingCorrection) {
    return 'pendingCorrection';
  }
  if (cell.verdict === 'PASSED' || cell.status === 'COMPLETED') {
    return 'passed';
  }
  if (cell.verdict === 'FAILED' || cell.status === 'FAILED') {
    return 'failed';
  }
  return cell.status === 'IN_PROGRESS' ? 'inProgress' : 'notStarted';
}

/**
 * One row per validated student, in column order. Motor only reports students with attempts,
 * so the rest are not started; Motor rows of students no longer in the roster are dropped.
 */
export function gradebookRows(
  students: GradebookStudent[],
  columns: GradebookColumn[],
  matrix: CourseGradeMatrix | null,
): GradebookRow[] {
  const rowsByStudent = new Map((matrix?.rows ?? []).map(row => [row.studentId, row]));
  return students.map(student => {
    const row = rowsByStudent.get(student.userId);
    const cellsByChallenge = new Map((row?.cells ?? []).map(cell => [cell.challengeId, cell]));
    const cells: GradebookCell[] = columns.map(column => {
      const cell = cellsByChallenge.get(column.challengeId);
      return {
        challengeId: column.challengeId,
        score: cell?.countedScore ?? null,
        state: gradeCellState(cell),
      };
    });
    return {
      student,
      finalScore: row?.finalScore ?? null,
      status: row?.status ?? 'NOT_STARTED',
      cells,
      passedChallenges: cells.filter(cell => cell.state === 'passed').length,
      pendingCorrections: cells.filter(cell => cell.state === 'pendingCorrection').length,
    };
  });
}

/** Score as shown to people: Motor's 0-100 scale, at most one decimal, in the active locale. */
export function formatGradeScore(score: number | null, locale?: string): string | null {
  return score === null ? null : formatPlatformNumber(score, '1.0-1', locale);
}

/** Challenge ids and the mandatory subset Motor needs to grade exactly the cohort's columns. */
export function gradebookScope(columns: GradebookColumn[]): {
  challengeIds: string[];
  mandatoryChallengeIds: string[];
} {
  return {
    challengeIds: columns.map(column => column.challengeId),
    mandatoryChallengeIds: columns
      .filter(column => column.mandatory)
      .map(column => column.challengeId),
  };
}

/**
 * Whether two column lists send the same scope to Motor: the same challenges, in the same order,
 * with the same mandatory ones. A reload that brings new objects but the same scope is not a new read.
 */
export function sameGradebookScope(a: GradebookColumn[], b: GradebookColumn[]): boolean {
  return (
    a === b ||
    (a.length === b.length &&
      a.every(
        (column, index) =>
          column.challengeId === b[index].challengeId && column.mandatory === b[index].mandatory,
      ))
  );
}

/** Breakdown challenges in the gradebook's column order; any extra one Motor sent goes last. */
export function orderedBreakdown(
  breakdown: CourseGradeBreakdown,
  columns: GradebookColumn[],
): CourseGradeChallenge[] {
  const position = new Map(columns.map((column, index) => [column.challengeId, index]));
  const rank = (challenge: CourseGradeChallenge): number =>
    position.get(challenge.challengeId) ?? Number.MAX_SAFE_INTEGER;
  return [...breakdown.challenges].sort((a, b) => rank(a) - rank(b));
}

/** Translated texts the CSV needs; the data layer never reads the dictionaries itself. */
export interface GradebookCsvLabels {
  student: string;
  studentNumber: string;
  final: string;
  status: string;
  cellState: Record<GradeCellState, string>;
  courseStatus: Record<CourseGradeStatus, string>;
}

/**
 * One CSV field: a text a spreadsheet would run as a formula opens as plain text (CSV injection),
 * and the field is quoted when it holds the active delimiter (`;` in es-AR, `,` in en-US), a quote
 * or a line break, so a name such as "Doe, Jane" stays in a single cell.
 */
const csvField = (value: string, delimiter: string): string => {
  const safe = neutralizeCsvFormula(value);
  return safe.includes(delimiter) || /["\r\n]/.test(safe) ? `"${safe.replace(/"/g, '""')}"` : safe;
};

/**
 * The rows the professor is looking at (every page, current filters) as CSV: one column per
 * challenge with the counted score, or the state when there is no score. Starts with a BOM so
 * spreadsheets read the accents as UTF-8, and neutralizes any cell a spreadsheet would run as a
 * formula, challenge titles included (CSV injection).
 */
export function gradebookCsv(
  columns: GradebookColumn[],
  rows: GradebookRow[],
  labels: GradebookCsvLabels,
  locale: string,
): string {
  const header = [
    labels.student,
    labels.studentNumber,
    ...columns.map(column => column.title),
    labels.final,
    labels.status,
  ];
  const lines = rows.map(row => [
    row.student.fullName,
    row.student.studentNumber ?? '',
    ...row.cells.map(cell => formatGradeScore(cell.score, locale) ?? labels.cellState[cell.state]),
    formatGradeScore(row.finalScore, locale) ?? '',
    labels.courseStatus[row.status],
  ]);
  const delimiter: string = numberSeparators(locale).csvDelimiter;
  return (
    '﻿' +
    [header, ...lines]
      .map(line => line.map(value => csvField(value, delimiter)).join(delimiter))
      .join('\r\n') +
    '\r\n'
  );
}
