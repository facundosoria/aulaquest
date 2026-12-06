import {
  DrawRule,
  LevelKind,
  NavigationMode,
  PresentationMode,
  QuizMode,
  TeacherContent,
} from '../../data-access/content-catalog.models';
import { GradeScale, formatCents, gradeScaleOf, toScaleCents } from '../../data-access/grade-scale';
import { TheoryItemBase } from '../../data-access/theory-bank.models';
import { BankSelection } from './quiz-composer.models';
import { editableDrawCount } from './quiz-pool-rules';

/**
 * What the composer cannot change but has to send back as it read it. Composing a quiz again replaces
 * it whole, so anything left out would fall back to its default: a wizard quiz would become a
 * standard one, an arcade quiz a classic one, a quiz graded on 10 one graded on 100.
 */
export interface PreservedQuizSettings {
  presentationMode: PresentationMode;
  levelKind: LevelKind;
  gradeScale?: GradeScale;
  quizMode?: QuizMode;
  /** Question pool: the composer cannot author it, so saving would otherwise turn it into a fixed quiz. */
  drawRules?: DrawRule[];
}

/** The composer's starting point when it opens a quiz that was already saved. */
export interface QuizEditSeed {
  /** The content being replaced; the save targets it. */
  contentId: string;
  /** The questions in their saved order, each with its saved points fixed. */
  selections: BankSelection[];
  navigation: NavigationMode;
  randomOrder: boolean;
  /**
   * How many questions each student gets, when the quiz is exactly the draw the composer authors
   * (one rule over every question); null otherwise. The composer then edits it as the draw switch.
   */
  drawCount: number | null;
  preserved: PreservedQuizSettings;
}

/**
 * Turns the quiz as it was saved into the composer's state.
 *
 * The questions of a saved quiz are the quiz's own copies, which are read and edited by `itemId`
 * like a bank question, so each one comes back as a bank selection. Their saved points come back as
 * they were: the composer only spreads the points again when the professor adds or removes one.
 * The backend sends the points on 100 (HU71); they come back in the quiz's own scale, the one the
 * composer reads and saves them in.
 * @param content the quiz as the owning professor reads it to edit it
 * @returns the questions, the options and the settings to send back untouched
 */
export function quizEditSeed(content: TeacherContent): QuizEditSeed {
  const scale = gradeScaleOf(content.gradeScale);
  return {
    contentId: content.contentId,
    selections: content.questions.map((question): BankSelection => ({
      kind: 'bank',
      key: `bank-${question.itemVersionId}`,
      item: savedQuestion(question),
      pointsInput: formatCents(toScaleCents(question.points, scale)),
      ...(question.drawRule === undefined ? {} : { drawRule: question.drawRule }),
    })),
    navigation: content.navigation ?? 'FREE',
    randomOrder: content.shuffleQuestions ?? false,
    drawCount: editableDrawCount(
      content.drawRules,
      content.questions.map(question => question.drawRule),
    ),
    preserved: {
      presentationMode: content.presentationMode ?? 'CLASSIC',
      levelKind: content.levelKind ?? 'WALKWAY',
      ...(content.gradeScale === undefined ? {} : { gradeScale: content.gradeScale }),
      ...(content.quizMode === undefined ? {} : { quizMode: content.quizMode }),
      ...(content.drawRules?.length ? { drawRules: content.drawRules } : {}),
    },
  };
}

/**
 * A saved question as the bank item the composer works with; the version is the copy's own.
 * @throws Error when the read did not name the copy: without it, an edit of the question has no target
 */
function savedQuestion(question: TeacherContent['questions'][number]): TheoryItemBase {
  if (question.itemId === undefined) {
    throw new Error(`The saved question ${question.itemVersionId} came without its item`);
  }
  return {
    itemId: question.itemId,
    itemVersionId: question.itemVersionId,
    versionNumber: 1,
    statement: question.statement,
    type: question.type,
    // The composer never reads these two for a saved question.
    authorId: '',
    totalVersions: 1,
    createdAt: '',
  };
}
