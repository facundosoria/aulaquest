import { I18nPort } from '../../../../../core/i18n';
import { ChallengeHistoryEntry } from '../../data-access/content-catalog.models';

/** The settings of a quiz the history snapshot keeps, in the order they are told. */
const CONFIG_FIELDS = [
  'gradeScale',
  'quizMode',
  'presentationMode',
  'navigation',
  'levelKind',
  'shuffleQuestions',
] as const;

/** How many questions a snapshot holds, or null when it holds none (a creation has no "before"). */
function questionCount(snapshot: unknown): number | null {
  const items = (snapshot as { items?: unknown } | null | undefined)?.items;
  return Array.isArray(items) ? items.length : null;
}

/** A setting as the professor reads it: a word of the composer, "sí"/"no", or the scale itself. */
function settingValue(field: string, value: unknown, i18n: I18nPort): string {
  if (field === 'shuffleQuestions') {
    return i18n.t(value === true ? 'quizHistory.config.yes' : 'quizHistory.config.no');
  }
  if (field === 'gradeScale') return String(value);
  return i18n.t(`quizHistory.config.values.${String(value)}`);
}

/** The settings that differ between two snapshots, each as "Navegación: Libre → Secuencial". */
function configChanges(before: unknown, after: unknown, i18n: I18nPort): string[] {
  const was = (before ?? {}) as Record<string, unknown>;
  const now = (after ?? {}) as Record<string, unknown>;
  return CONFIG_FIELDS.filter(
    field => was[field] !== undefined && now[field] !== undefined && was[field] !== now[field],
  ).map(
    field =>
      `${i18n.t(`quizHistory.config.fields.${field}`)}: ${settingValue(field, was[field], i18n)} → ${settingValue(field, now[field], i18n)}`,
  );
}

/** What changed in the questions, told by how many there were and are: that is all a snapshot can tell. */
function questionChange(before: unknown, after: unknown, i18n: I18nPort): string {
  const total = questionCount(after);
  const was = questionCount(before);
  if (total === null) return i18n.t('quizHistory.changeDetail');
  if (was === null) return i18n.t('quizHistory.questionDetail', { count: total });
  const delta = total - was;
  if (delta === 0) return i18n.t('quizHistory.questionsSameCount', { count: total });
  const key = delta > 0 ? 'questionsAdded' : 'questionsRemoved';
  const count = Math.abs(delta);
  return i18n.t(`quizHistory.${key}${count === 1 ? 'One' : ''}`, { count, total });
}

/** The entry a restore went back to: its number and what it was. */
export interface RestoredEntry {
  versionNumber: number;
  operation: ChallengeHistoryEntry['operation'];
}

/**
 * The entry a restore went back to: the history entry that created the content it copied. The back
 * repeats version numbers (a creation and a change of points are both "1"), so the entry is found by
 * its content id; when several entries hold that content and tell different stories, none is named.
 * @param entry the restore entry
 * @param history every entry of the quiz
 * @returns the entry it points to, or undefined when the history does not hold it
 */
export function restoredEntry(
  entry: ChallengeHistoryEntry,
  history: readonly ChallengeHistoryEntry[],
): RestoredEntry | undefined {
  const contentId = entry.restoredFromContentId;
  if (!contentId) return undefined;
  const same = history.filter(
    candidate => candidate.contentId === contentId && candidate.id !== entry.id,
  );
  const when = (candidate: ChallengeHistoryEntry): number => Date.parse(candidate.occurredAt);
  const earlier = same.filter(candidate => when(candidate) <= when(entry));
  const pool = earlier.length > 0 ? earlier : same;
  // The back does not say which entry was picked: when the candidates tell different stories (a
  // creation and a change of points hold the same content), none is named.
  const [first] = pool;
  if (!first) return undefined;
  const agree = pool.every(
    candidate =>
      candidate.versionNumber === first.versionNumber && candidate.operation === first.operation,
  );
  return agree ? { versionNumber: first.versionNumber, operation: first.operation } : undefined;
}

/**
 * The title of a history entry: its operation and its version. The back repeats version numbers, so
 * each operation is named in its own words: "Creación · v1", "Cambio de puntajes (sobre v1)".
 * @param entry the entry as the backend sent it
 * @param i18n the translations
 * @returns the title of the entry
 */
export function entryTitle(entry: ChallengeHistoryEntry, i18n: I18nPort): string {
  const number = entry.versionNumber;
  switch (entry.operation) {
    case 'CREATE':
      return i18n.t('quizHistory.titles.create', { number });
    case 'EDIT_POINTS':
      return i18n.t('quizHistory.titles.editPoints', { number });
    case 'RESTORE':
      return i18n.t('quizHistory.titles.restore', { number });
    default:
      return i18n.t('quizHistory.titles.other', {
        operation: i18n.t(`quizHistory.operations.${entry.operation}`),
        number,
      });
  }
}

/** The questions a text edit named (position and statement), or none when the backend did not say. */
function editedQuestions(value: unknown): { order: number; statement: string }[] {
  if (!Array.isArray(value)) return [];
  return value.flatMap((entry: unknown) => {
    const { order, statement } = (entry ?? {}) as Record<string, unknown>;
    return typeof order === 'number' && typeof statement === 'string' && statement.trim() !== ''
      ? [{ order, statement: statement.trim() }]
      : [];
  });
}

/**
 * What a history entry says it changed, in the professor's words. A snapshot keeps the questions of
 * each version under new ids (every save copies them), so a question cannot be followed from one
 * version to the next: the questions are told by count, and the settings by their values.
 * @param entry the entry as the backend sent it
 * @param restored the entry a restore went back to, when the history knows it
 * @param i18n the translations
 * @returns one sentence, or two when a save changed the questions and the settings
 */
export function entryDetail(
  entry: ChallengeHistoryEntry,
  restored: RestoredEntry | undefined,
  i18n: I18nPort,
): string {
  const { before, after } = entry.detail;
  switch (entry.operation) {
    case 'DEACTIVATE':
      return i18n.t('quizHistory.deactivated');
    case 'EDIT_POINTS': {
      const affected = entry.detail['affectedCount'];
      return i18n.t('quizHistory.pointsDetail', {
        count: typeof affected === 'number' ? affected : 0,
      });
    }
    case 'RESTORE':
      return restored === undefined
        ? i18n.t('quizHistory.restoreDetailUnknown')
        : i18n.t('quizHistory.restoreDetail', {
            number: restored.versionNumber,
            operation: i18n.t(`quizHistory.operations.${restored.operation}`),
          });
    case 'EDIT_QUESTION_TEXT': {
      const named = editedQuestions(entry.detail['editedQuestions']);
      if (named.length === 1) {
        return i18n.t('quizHistory.textDetailNamed', named[0]);
      }
      if (named.length > 1) {
        return i18n.t('quizHistory.textDetailNamedMany', {
          count: named.length,
          list: named.map(question => i18n.t('quizHistory.editedQuestion', question)).join('; '),
        });
      }
      const edited = entry.detail['editedItemIds'];
      const count = Array.isArray(edited) ? edited.length : 0;
      if (count === 0) return i18n.t('quizHistory.changeDetail');
      return i18n.t(`quizHistory.textDetail${count === 1 ? 'One' : ''}`, { count });
    }
    case 'EDIT_CONFIG': {
      const changes = configChanges(before, after, i18n);
      return changes.length > 0
        ? i18n.t('quizHistory.configDetail', { changes: changes.join('; ') })
        : i18n.t('quizHistory.changeDetail');
    }
    case 'CREATE': {
      const count = questionCount(after);
      if (count === null) return i18n.t('quizHistory.changeDetail');
      return i18n.t(`quizHistory.createDetail${count === 1 ? 'One' : ''}`, { count });
    }
    default: {
      const changes = configChanges(before, after, i18n);
      const questions = questionChange(before, after, i18n);
      return changes.length > 0
        ? `${questions} ${i18n.t('quizHistory.configDetail', { changes: changes.join('; ') })}`
        : questions;
    }
  }
}
