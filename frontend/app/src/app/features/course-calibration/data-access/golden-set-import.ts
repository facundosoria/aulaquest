import {
  DIMENSIONS,
  Dimension,
  DimensionNotes,
  DimensionScores,
  MAX_REFERENCE_SCORE,
  MIN_REFERENCE_SCORE,
  parseReferenceScore,
  TranscriptMessage,
} from './calibration.models';

/**
 * Golden Set import, client side. llm-service validates a whole batch but only answers READY or
 * FAILED, so the screen checks every row with the same rules first and says which row fails and
 * why. A CSV becomes the same JSON rows the service reads; the format only labels the batch.
 */

/** One case of a batch, as `POST /golden-set-imports` reads it. */
export interface ImportRow {
  author: string;
  challengeContext: { statement: string; externalChallengeId?: string };
  transcript: TranscriptMessage[];
  reference_scores: DimensionScores;
  score_justifications?: DimensionNotes;
}

/** Why a row would be rejected; the same reasons llm-service gives. */
export type ImportIssue = 'transcript' | 'context-or-author' | 'referenceScores' | 'invalid-row';

/** A parsed row with what is wrong with it (nothing, when it can be imported). */
export interface CheckedRow {
  number: number;
  row: ImportRow | null;
  issues: ImportIssue[];
}

export type ImportFormat = 'CSV' | 'JSON';

/** Columns of the CSV template, in order. */
export const CSV_COLUMNS = ['author', 'statement', 'transcript', ...DIMENSIONS] as const;

const ROLE_ALIASES: Record<string, TranscriptMessage['role']> = {
  STUDENT: 'STUDENT',
  ALUMNO: 'STUDENT',
  TUTOR: 'TUTOR',
};

/**
 * Reads RFC 4180 CSV: quoted cells may hold commas, line breaks and doubled quotes.
 *
 * @param text the file or pasted text
 * @returns its records, without the empty ones
 */
export function parseCsv(text: string): string[][] {
  const records: string[][] = [];
  let record: string[] = [];
  let cell = '';
  let quoted = false;
  const source = text.charCodeAt(0) === 0xfeff ? text.slice(1) : text;
  for (let i = 0; i < source.length; i++) {
    const char = source[i];
    if (quoted) {
      if (char === '"' && source[i + 1] === '"') {
        cell += '"';
        i++;
      } else if (char === '"') {
        quoted = false;
      } else {
        cell += char;
      }
    } else if (char === '"') {
      quoted = true;
    } else if (char === ',') {
      record.push(cell);
      cell = '';
    } else if (char === '\n' || char === '\r') {
      if (char === '\r' && source[i + 1] === '\n') {
        i++;
      }
      record.push(cell);
      records.push(record);
      record = [];
      cell = '';
    } else {
      cell += char;
    }
  }
  if (cell !== '' || record.length > 0) {
    record.push(cell);
    records.push(record);
  }
  return records.filter(item => item.some(value => value.trim() !== ''));
}

/**
 * @param text a transcript cell: one message per line, each starting with `STUDENT:`,
 *   `ALUMNO:` or `TUTOR:`
 * @returns its messages (a line without a prefix continues the previous message), or null when a
 *   line names an unknown role or the first line has none
 */
export function parseTranscript(text: string): TranscriptMessage[] | null {
  const lines = text
    .split(/\r?\n/)
    .map(line => line.trim())
    .filter(line => line !== '');
  const messages: TranscriptMessage[] = [];
  for (const line of lines) {
    const match = /^([A-Za-zÁÉÍÓÚáéíóú]+)\s*:\s*(.*)$/.exec(line);
    if (!match && messages.length > 0) {
      // No `ROLE:` prefix: the previous message goes on in this line.
      messages[messages.length - 1].content += `\n${line}`;
      continue;
    }
    const role = match ? ROLE_ALIASES[match[1].toUpperCase()] : undefined;
    if (!match || !role) {
      return null;
    }
    messages.push({ role, content: match[2].trim(), position: messages.length });
  }
  return messages;
}

/**
 * @param text a CSV with the template's header
 * @returns its rows (from 1), each with the reasons it cannot be imported
 */
export function rowsFromCsv(text: string): CheckedRow[] {
  const [header, ...body] = parseCsv(text);
  const columns = (header ?? []).map(name => name.trim());
  const index = (name: string): number =>
    columns.findIndex(column => column.toLowerCase() === name.toLowerCase());
  return body.map((cells, position) => {
    const cell = (name: string): string => cells[index(name)]?.trim() ?? '';
    const transcript = parseTranscript(cell('transcript'));
    const scores: DimensionScores = {};
    for (const dimension of DIMENSIONS) {
      const value = parseReferenceScore(cell(dimension));
      if (value !== null) {
        scores[dimension] = value;
      }
    }
    const row: ImportRow = {
      author: cell('author'),
      challengeContext: { statement: cell('statement') },
      transcript: transcript ?? [],
      reference_scores: scores,
    };
    return { number: position + 1, row, issues: checkRow(row) };
  });
}

/**
 * @param text a JSON array of rows (or `{ "rows": [...] }`)
 * @returns its rows (from 1), each with the reasons it cannot be imported; a text that is not
 *   JSON gives one invalid row
 */
export function rowsFromJson(text: string): CheckedRow[] {
  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch {
    return [{ number: 1, row: null, issues: ['invalid-row'] }];
  }
  const list = Array.isArray(parsed) ? parsed : (parsed as { rows?: unknown } | null)?.rows;
  if (!Array.isArray(list)) {
    return [{ number: 1, row: null, issues: ['invalid-row'] }];
  }
  return list.map((item, position) => {
    if (!item || typeof item !== 'object') {
      return { number: position + 1, row: null, issues: ['invalid-row'] };
    }
    const row = item as ImportRow;
    return { number: position + 1, row, issues: checkRow(row) };
  });
}

/**
 * The rules llm-service applies to each row: a transcript of STUDENT/TUTOR messages with text,
 * a challenge statement and an author, and a whole score on the reference scale for every
 * dimension.
 *
 * @param row a row of a batch
 * @returns the reasons it would be rejected, none when it can be imported
 */
export function checkRow(row: ImportRow): ImportIssue[] {
  const issues: ImportIssue[] = [];
  const transcript = Array.isArray(row.transcript) ? row.transcript : [];
  if (
    transcript.length === 0 ||
    transcript.some(
      message =>
        (message?.role !== 'STUDENT' && message?.role !== 'TUTOR') ||
        typeof message.content !== 'string' ||
        message.content.trim() === '',
    )
  ) {
    issues.push('transcript');
  }
  const statement: unknown = row.challengeContext?.statement;
  const author: unknown = row.author;
  if (
    typeof statement !== 'string' ||
    statement.trim() === '' ||
    typeof author !== 'string' ||
    author.trim() === ''
  ) {
    issues.push('context-or-author');
  }
  const scores = row.reference_scores ?? {};
  if (
    DIMENSIONS.some((dimension: Dimension) => {
      const value = scores[dimension];
      return (
        !Number.isInteger(value) || value! < MIN_REFERENCE_SCORE || value! > MAX_REFERENCE_SCORE
      );
    })
  ) {
    issues.push('referenceScores');
  }
  return issues;
}

/** @returns the CSV template with one example row */
export function csvTemplate(): string {
  const example = [
    'Docente',
    'Sumar los números de una lista',
    '"STUDENT: No sé por dónde empezar\nTUTOR: ¿Qué datos te da el enunciado?"',
    '80',
    '70',
    '75',
    '90',
    '60',
  ];
  return `${CSV_COLUMNS.join(',')}\n${example.join(',')}\n`;
}
