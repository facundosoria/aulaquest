import { CohortParticipant } from './cohort-participant.models';
import { csvDocument } from './csv';

/** Columns a professor can pick when exporting the participants, in the order of the file. */
export const PARTICIPANT_CSV_COLUMNS = [
  'fullName',
  'email',
  'studentNumber',
  'role',
  'groups',
  'status',
  'enrolled',
  'lastConnection',
] as const;

/** One exportable column of the participants CSV. */
export type ParticipantCsvColumn = (typeof PARTICIPANT_CSV_COLUMNS)[number];

/** Texts of the file, already translated: the header of each column and the role and status names. */
export interface ParticipantCsvLabels {
  header: Record<ParticipantCsvColumn, string>;
  /** Name of a role as the table shows it. */
  role: (role: CohortParticipant['role']) => string;
  /** Name of a status as the table shows it. */
  status: (status: string) => string;
}

/** Name shown for a participant: the full name, or first and last name, or nothing. */
function participantName(participant: CohortParticipant): string {
  const full = participant.fullName?.trim();
  if (full) {
    return full;
  }
  return [participant.firstName, participant.lastName]
    .map(part => part?.trim() ?? '')
    .filter(Boolean)
    .join(' ');
}

/** Every group of a participant, or the single one older responses carry. */
function participantGroups(participant: CohortParticipant): string {
  const names = (participant.groups ?? []).map(group => group.name.trim()).filter(Boolean);
  if (names.length > 0) {
    return names.join(', ');
  }
  return participant.groupName?.trim() ?? '';
}

/**
 * A date and time as the professor reads it (`dd/mm/aaaa hh:mm` in es-AR), or nothing when the
 * participant has none. The file keeps the exact moment, not the "hace 2 horas" of the table.
 */
export function formatCsvDateTime(value: string | null | undefined, locale: string): string {
  if (!value) {
    return '';
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return '';
  }
  // 24-hour clock and no comma, so spreadsheets read the cell as a date and time.
  return new Intl.DateTimeFormat(locale, {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  })
    .format(date)
    .replace(',', '');
}

/** The value of one column for one participant. */
function cell(
  participant: CohortParticipant,
  column: ParticipantCsvColumn,
  labels: ParticipantCsvLabels,
  locale: string,
): string {
  switch (column) {
    case 'fullName':
      return participantName(participant);
    case 'email':
      return participant.email ?? '';
    case 'studentNumber':
      return participant.studentNumber?.trim() ?? '';
    case 'role':
      return labels.role(participant.role);
    case 'groups':
      return participantGroups(participant);
    case 'status':
      return labels.status(participant.status);
    case 'enrolled':
      return formatCsvDateTime(participant.enrolledDatetime, locale);
    case 'lastConnection':
      // Only a recorded connection: the table fills the gap with the enrollment (or the current
      // time), but a file is a record, and the enrollment already has its own column.
      return formatCsvDateTime(participant.lastConnectionDatetime, locale);
  }
}

/**
 * The participants the professor is looking at (current filters and order) as CSV, with only the
 * chosen columns and in the fixed order of {@link PARTICIPANT_CSV_COLUMNS}.
 */
export function participantsCsv(
  participants: readonly CohortParticipant[],
  columns: readonly ParticipantCsvColumn[],
  labels: ParticipantCsvLabels,
  locale: string,
): string {
  const chosen = PARTICIPANT_CSV_COLUMNS.filter(column => columns.includes(column));
  const header = chosen.map(column => labels.header[column]);
  const rows = participants.map(participant =>
    chosen.map(column => cell(participant, column, labels, locale)),
  );
  return csvDocument([header, ...rows]);
}
