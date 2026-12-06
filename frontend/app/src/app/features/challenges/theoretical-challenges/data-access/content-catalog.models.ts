import { GradeScale } from './grade-scale';
import { TheoryItemRequest, TheoryItemType } from './theory-bank.models';

/**
 * How a content gets corrected (CI-73), decided by the backend when composing.
 */
export type CorrectionMode = 'IMMEDIATE' | 'DEFERRED';

/**
 * How the student sees a content (HU74), chosen by the professor when composing.
 * It is presentation only: the answers sent and the grading are the same in both.
 */
export type PresentationMode = 'CLASSIC' | 'ARCADE';

/**
 * How the quiz is played (HU78): `STANDARD` shows the questions together, `WIZARD` one at a time.
 * The composer never picks it, but editing a saved quiz has to send it back as it was read,
 * or a wizard quiz would silently become a standard one.
 */
export type QuizMode = 'STANDARD' | 'WIZARD';

/**
 * Whether the student can go back to questions already answered (HU74). It
 * applies to every mode: `FREE` lets them change answers, `FORWARD_ONLY`
 * fixes each answer once they move on.
 */
export type NavigationMode = 'FREE' | 'FORWARD_ONLY';

/**
 * The shape of the arcade level (HU74). `TOWER` is not built in the game yet:
 * the professor cannot pick it until it is.
 */
export type LevelKind = 'WALKWAY' | 'TOWER';

/**
 * One row of the professor's "Mis cuestionarios" listing, as returned by
 * `GET /api/theoretical-challenge/contents` (`ContentSummaryResponse`).
 *
 * It never carries the questions: those come from the `teacher-view`
 * projection ({@link TeacherContent}).
 */
export interface ContentSummary {
  contentId: string;
  totalPoints: number;
  correction: CorrectionMode;
  itemCount: number;
  createdAt: string;
  /** HU71: the scale points and grades show in; absent means 100 (`gradeScaleOf`). */
  gradeScale?: GradeScale;
  /** HU74: how the quiz is played; absent (a backend older than HU74) means `CLASSIC`. */
  presentationMode?: PresentationMode;
  /** HU74: absent means `FREE`. */
  navigation?: NavigationMode;
  /** HU100: whether each attempt draws its own question order; absent means `false`. */
  shuffleQuestions?: boolean;
}

/**
 * A page of the professor's own contents, from the newest to the oldest
 * (`ContentPageResponse`).
 */
export interface ContentPage {
  items: ContentSummary[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/**
 * A draw rule of the question pool (`DrawRuleRequest`): each attempt gets `drawCount` different
 * questions, at random, of the ones that name this rule.
 */
export interface DrawRule {
  rule: number;
  drawCount: number;
}

/**
 * One question inside a content being composed (`ContentItemRequest`). It
 * travels as `item_version_id`, `order` and `points`, plus the rule of the pool it belongs to.
 */
export interface ComposeQuestionRequest {
  itemVersionId: number;
  order: number;
  points: number;
  /** Question pool: the `rule` this question belongs to; absent for a fixed question. */
  drawRule?: number;
}

/**
 * Body of `POST /api/theoretical-challenge/contents` (`ComposeContentRequest`).
 * `challengeId` is the engine challenge the professor arrived from (HU64).
 * The points always go on 100. The composer does not choose a grade scale, so it leaves
 * `gradeScale` out and the backend keeps 100 (HU71).
 */
export interface ComposeContentRequest {
  challengeId: string;
  items: ComposeQuestionRequest[];
  presentationMode: PresentationMode;
  /** HU71: 10 or 100; absent means 100. */
  gradeScale?: GradeScale;
  /** HU74: absent means `FREE`. */
  navigation?: NavigationMode;
  /** HU74: absent means `WALKWAY`. Only the arcade mode has a level. */
  levelKind?: LevelKind;
  /**
   * HU51 (CI-54): the Cursos cohort the challenge is published in, from the authoring context.
   * Lets the backend refuse edits once the course is archived; absent leaves the course unknown.
   */
  courseCohortId?: string;
  /**
   * HU100: true draws a question order for each attempt, saved with it; false keeps the order of
   * `items`. Absent means false.
   */
  shuffleQuestions?: boolean;
  /** HU78: absent means `STANDARD`. Editing sends back the mode the quiz had. */
  quizMode?: QuizMode;
  /** Question pool: the rules of the quiz. The composer does not author them; editing sends them back. */
  drawRules?: DrawRule[];
}

/**
 * What a successful composition returns (`ComposedContentResponse`).
 */
export interface ComposedContent {
  contentId: string;
  totalPoints: number;
  correction: CorrectionMode;
  /** HU71: the scale points and grades show in; absent means 100 (`gradeScaleOf`). */
  gradeScale?: GradeScale;
}

/**
 * A question as the owning professor sees it, with its correction key
 * (`TeacherContentResponse.Question`). `criterion` exists here for contract
 * completeness only: no component in this feature reads it, so the key is
 * never rendered (HU60 CA4).
 */
export interface TeacherContentQuestion {
  itemVersionId: number;
  /**
   * The question (the quiz's own copy) this version belongs to. Only the read made to edit
   * fills it: it is what lets the composer edit the statement or the options of a saved question.
   */
  itemId?: number;
  statement: string;
  type: TheoryItemType;
  points: number;
  /** Question pool: the `rule` this question belongs to; absent for a fixed question. */
  drawRule?: number;
  payload: unknown;
  criterion: unknown;
}

/**
 * The professor's own view of a composed content (`TeacherContentResponse`).
 */
export interface TeacherContent {
  contentId: string;
  questions: TeacherContentQuestion[];
  /** Missing from a backend older than HU74, which means `CLASSIC`. */
  presentationMode?: PresentationMode;
  /** HU74: missing from a backend older than it, which means `FREE`. */
  navigation?: NavigationMode;
  /** HU74: missing from a backend older than it, which means `WALKWAY`. */
  levelKind?: LevelKind;
  /** HU71: the scale points and grades show in; absent means 100 (`gradeScaleOf`). */
  gradeScale?: GradeScale;
  /** HU100: whether each attempt draws its own question order; absent means `false`. */
  shuffleQuestions?: boolean;
  /** HU78: absent means `STANDARD`. */
  quizMode?: QuizMode;
  /** Question pool: absent when every question is fixed. */
  drawRules?: DrawRule[];
}

/**
 * The body that replaces the quiz of a challenge (`EditContentRequest`): the whole quiz, as when composing
 * it, and the saved questions the professor changed. The backend applies both together, so a rejection
 * changes nothing.
 */
export interface EditContentRequest {
  content: ComposeContentRequest;
  /** The saved questions that changed, each by its copy (`itemId` of the edit read). */
  questionEdits: QuestionEdit[];
}

/** The new data of a saved question of the quiz being edited (`QuestionEdit`). */
export interface QuestionEdit {
  /** The copy of the question, as the edit read names it. */
  itemId: number;
  /** The same body as editing a bank question, with its recalculation confirmation and reason (HU51). */
  question: TheoryItemRequest;
}

/**
 * The quiz of a challenge as it was saved, to open it in the composer again
 * (`EditableContentResponse`). Attempts do not stop the edit: saving creates a new version for the
 * attempts opened afterwards, and the open and submitted ones keep theirs. The counts are there to
 * tell the professor so.
 */
export interface EditableContent {
  challengeId: string;
  content: TeacherContent;
  /** Attempts a student is still answering, in any version of the quiz. */
  openAttempts: number;
  /** Submissions, in any version of the quiz. */
  submittedAttempts: number;
  /** The course the quiz was created in, fixed for every later edit; null when it has none. */
  courseCohortId?: string | null;
}

export interface ChallengeHistoryEntry {
  id: number;
  contentId: string;
  versionNumber: number;
  operation:
    | 'CREATE'
    | 'EDIT_QUESTIONS'
    | 'EDIT_QUESTION_TEXT'
    | 'EDIT_POINTS'
    | 'EDIT_CONFIG'
    | 'RESTORE'
    | 'DEACTIVATE';
  actorId: string;
  actorRole: string | null;
  restoredFromContentId: string | null;
  detail: Record<string, unknown>;
  occurredAt: string;
}

export interface ContentPointsImpact {
  affectedCount: number;
}

export interface DeactivationCheck {
  allowed: boolean;
  reasons: string[];
  openAttempts: number;
  pendingCorrections: number;
  pendingAppeals: number;
}

export interface RecalculationConflict {
  correctionId: string;
  contentId: string;
  statement: string;
  pointsObtained: number;
  currentPoints: number;
  pendingPoints: number;
  gradeScale: number;
}
