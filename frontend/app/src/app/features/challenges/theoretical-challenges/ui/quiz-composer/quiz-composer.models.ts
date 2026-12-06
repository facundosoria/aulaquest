import {
  TheoryItem,
  TheoryItemBase,
  TheoryItemRequest,
  TheoryItemSummary,
  TheoryItemType,
} from '../../data-access/theory-bank.models';
import { QuizPointsEntry } from '../../data-access/quiz-points';

/** A bank question chosen for the quiz. `request` holds the professor's edit, saved as a new version. */
export interface BankSelection extends QuizPointsEntry {
  kind: 'bank';
  key: string;
  item: TheoryItemBase;
  request?: TheoryItemRequest;
  /** Question pool: the rule of the saved quiz this question belongs to. The composer only carries it. */
  drawRule?: number;
}

/** A unique question created in this quiz: saved with it, never listed in the bank. */
export interface DraftSelection extends QuizPointsEntry {
  kind: 'draft';
  key: string;
  type: TheoryItemType;
  request: TheoryItemRequest;
}

/**
 * The kinds of question the theoretical quizzes work with: the fifteen of the bank, which the
 * composer filters by and offers when a new question is written.
 */
export const QUIZ_QUESTION_TYPES: readonly TheoryItemType[] = [
  'MULTIPLE_CHOICE',
  'TRUE_FALSE',
  'SHORT_ANSWER',
  'NUMERIC',
  'OPEN_ANSWER',
  'MATCHING',
  'RANDOM_MATCHING',
  'ORDERING',
  'MISSING_WORD',
  'CLOZE',
  'CALCULATED',
  'CALCULATED_SIMPLE',
  'CALCULATED_MULTIPLE_CHOICE',
  'DRAG_AND_DROP_MARKERS',
  'DRAG_AND_DROP_IMAGE',
];

/**
 * Types that the new-question picker leaves out because they are still "Próximamente": random
 * matching is built by the bank from short answers, and the drag and drop editors are still to
 * come. They stay in the model and come back this sprint; removing them from this set reopens them.
 */
export const NOT_AUTHORED_TYPES: ReadonlySet<TheoryItemType> = new Set<TheoryItemType>([
  'RANDOM_MATCHING',
  'DRAG_AND_DROP_MARKERS',
  'DRAG_AND_DROP_IMAGE',
]);

/** How a multiple choice question is graded, as the review shows it. */
export interface McGrading {
  mode: string;
  penalty: boolean;
  options: { text: string; mark: string; correct: boolean }[];
}

/** The detail of a question in the review. */
export interface ReviewDetail {
  loading: boolean;
  /** The question failed to load, so the detail offers to try again. */
  error: boolean;
  statement: string;
  type: TheoryItemType;
  payload: unknown;
  grading: McGrading | null;
}

/** A question of the quiz being composed. */
export type QuizSelection = BankSelection | DraftSelection;

/** One question of the bank panel, ready to render. */
export interface QuizBankRow {
  summary: TheoryItemSummary;
  typeLabel: string;
  added: boolean;
  checked: boolean;
  previewOpen: boolean;
  previewLoading: boolean;
  previewError: boolean;
  preview: TheoryItem | null;
}

/** One question of the quiz list, ready to render. */
export interface QuizQuestionRow {
  key: string;
  position: number;
  statement: string;
  typeLabel: string;
  pointsInput: string;
  pointsError: string;
  /** Question pool: the points are not typed (every question is worth the same), so the field is left out. */
  pointsHidden?: boolean;
  /** A bank question edited here: saving writes the edit to the bank as a new version. */
  pendingBankWrite: boolean;
  /**
   * A question "Crear con IA" generated, still under the professor's review: it is not in the quiz
   * yet, so it has no points and its actions are the review ones the page projects.
   */
  aiReview?: 'PENDING' | 'APPROVED';
  /** The professor's categories of a bank question, by name; empty for one written here. */
  categories?: readonly string[];
}
