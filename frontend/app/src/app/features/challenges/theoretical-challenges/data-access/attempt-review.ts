import { I18nPort } from '../../../../core/i18n';
import {
  ANSWERABLE_TYPES,
  responseField,
} from '../ui/theory-question-answer/theory-question-answer.models';
import {
  CalculatedStudentPayload,
  ClozePayloadView,
  MatchingPayload,
  MissingWordPayload,
  MultipleChoicePayload,
  formatCalculatedOption,
  formatCalculatedValue,
} from '../ui/theory-question-view/theory-question-view.models';

import {
  AttemptReview,
  AttemptReviewFeedback,
  ReviewAnswerLine,
  ReviewOutcome,
  ReviewQuestion,
} from './attempt-review.models';
import { CHALLENGE_CORRECTION_RELEASE_OPTIONS } from '../../types/challenge-settings';
import { formatInScale, gradeScaleOf } from './grade-scale';
import {
  AttemptResult,
  AttemptResultItem,
  StudentContent,
  StudentQuestion,
} from './student-attempt.models';
import { theoryItemTypeLabel } from './theory-bank.models';

/** Translates a key of the i18n dictionary; the page hands it over, so this file stays pure. */
export type ReviewTranslate = (key: string, params?: Record<string, string | number>) => string;

const line = (text: string, label: string | null = null): ReviewAnswerLine => ({ label, text });

/**
 * The types the review draws with the answer component, read-only, with the student's answer. Every
 * answerable type but an open answer, whose text is read as it is (a professor reads it, it is not drawn).
 */
const DRAWN_TYPES: ReadonlySet<string> = new Set(
  ANSWERABLE_TYPES.filter(type => type !== 'OPEN_ANSWER'),
);

/**
 * The key as the answer component marks it. A calculated choice marks the option of the student's draw,
 * which the key does not carry: its options come from the payload the student got.
 * @param type    the question type
 * @param key     the key of the question, or undefined
 * @param payload the payload the student got
 * @returns the key to mark with
 */
const markedKey = (type: string, key: unknown, payload: unknown): unknown => {
  if (key === undefined || key === null || typeof key !== 'object') {
    return key;
  }
  if (type !== 'CALCULATED_MULTIPLE_CHOICE' || 'options' in key) {
    return key;
  }
  const options = (payload as CalculatedStudentPayload | null)?.options;
  return options === undefined ? key : { ...key, options };
};

/**
 * Classifies what the student got in a question.
 * @param item the points of the question in the result, if the result lists it
 * @returns the outcome; a question without points yet is `pending`
 */
export const reviewOutcomeOf = (item: AttemptResultItem | undefined): ReviewOutcome => {
  if (item?.pointsObtained == null) {
    return 'pending';
  }
  if (item.pointsObtained < 0) {
    return 'penalized';
  }
  if (item.pointsObtained === 0) {
    return 'incorrect';
  }
  return item.pointsObtained >= item.pointsPossible ? 'correct' : 'partial';
};

const optionAt = (
  options: readonly string[] | undefined,
  index: unknown,
  t: ReviewTranslate,
): string =>
  typeof index === 'number' && options?.[index] !== undefined
    ? options[index]
    : t('theoretical.attempt.review.noChoice');

/** A response value as text; a missing one is shown empty instead of as "undefined". */
const shown = (value: unknown): string =>
  typeof value === 'string' || typeof value === 'number' ? String(value) : '';

const matchingLines = (payload: MatchingPayload | null, response: unknown): ReviewAnswerLine[] => {
  const pairs = responseField(response, 'pairs');
  if (!Array.isArray(pairs)) {
    return [];
  }
  const chosen = new Map<string, string>(
    pairs.map(pair => [shown(responseField(pair, 'left')), shown(responseField(pair, 'right'))]),
  );
  const lefts = payload?.left ?? [...chosen.keys()];
  return lefts.flatMap(left => {
    const right = chosen.get(left);
    return right === undefined ? [] : [line(right, left)];
  });
};

/**
 * Describes the response of one question (or of one blank of a CLOZE) as readable lines.
 * It reads the keys the backend correctors read; a response in another shape reads as not answered.
 * @param type     the question type, or the type of the CLOZE blank
 * @param payload  the payload the student got
 * @param response the saved response
 * @param t        the translator
 * @returns the lines, empty when there is nothing readable
 */
export const describeResponse = (
  type: string,
  payload: unknown,
  response: unknown,
  t: ReviewTranslate,
): ReviewAnswerLine[] => {
  if (response === undefined || response === null) {
    return [];
  }
  switch (type) {
    case 'MULTIPLE_CHOICE': {
      const options = (payload as MultipleChoicePayload | null)?.options;
      const many = responseField(response, 'selectedIndexes');
      const indexes = Array.isArray(many) ? many : [responseField(response, 'selectedIndex')];
      return indexes
        .filter(index => typeof index === 'number')
        .map(index => line(optionAt(options, index, t)));
    }
    case 'CALCULATED_MULTIPLE_CHOICE': {
      const options = (payload as CalculatedStudentPayload | null)?.options;
      const index = responseField(response, 'selectedIndex');
      return typeof index === 'number' && options?.[index] !== undefined
        ? [line(formatCalculatedOption(options[index]))]
        : [];
    }
    case 'TRUE_FALSE': {
      const value = responseField(response, 'value');
      return typeof value === 'boolean'
        ? [line(t(value ? 'theoretical.attempt.review.true' : 'theoretical.attempt.review.false'))]
        : [];
    }
    case 'NUMERIC':
    case 'CALCULATED':
    case 'CALCULATED_SIMPLE': {
      const value = responseField(response, 'value');
      return typeof value === 'number' || (typeof value === 'string' && value !== '')
        ? [line(formatCalculatedValue(Number(value)))]
        : [];
    }
    case 'SHORT_ANSWER':
    case 'OPEN_ANSWER': {
      const answer = responseField(response, 'answer');
      return typeof answer === 'string' && answer.trim() !== '' ? [line(answer)] : [];
    }
    case 'ORDERING': {
      const order = responseField(response, 'order');
      return Array.isArray(order)
        ? order.map((item, index) => line(shown(item), String(index + 1)))
        : [];
    }
    case 'MATCHING':
    case 'RANDOM_MATCHING':
      return matchingLines(payload as MatchingPayload | null, response);
    case 'MISSING_WORD': {
      const gaps = (payload as MissingWordPayload | null)?.gaps ?? [];
      const chosen = responseField(response, 'selectedIndexes');
      return Array.isArray(chosen)
        ? chosen.map((index, position) =>
            line(
              optionAt(gaps[position]?.options, index, t),
              t('theoretical.attempt.review.gap', { number: position + 1 }),
            ),
          )
        : [];
    }
    case 'CLOZE':
      return clozeLines(payload as ClozePayloadView | null, response, t);
    default:
      return [];
  }
};

/**
 * Describes the correct answer of one question (its criterion, the key the professor's view sends)
 * as readable lines, with the same labels as the student's answer. It covers the types whose key can be read
 * off the criterion; a type it does not know reads as no key to show. For an open answer the key is the
 * rubric, which is what the professor needs when rectifying.
 * @param type      the question type
 * @param criterion the criterion of the question, as the back sends it (camelCase after the converter)
 * @param payload   the payload the question was graded with, for the option texts
 * @param t         the translator
 * @returns the lines of the key, empty when there is nothing readable
 */
export const describeCriterion = (
  type: string,
  criterion: unknown,
  payload: unknown,
  t: ReviewTranslate,
): ReviewAnswerLine[] => {
  if (criterion === undefined || criterion === null) {
    return [];
  }
  switch (type) {
    case 'MULTIPLE_CHOICE': {
      const options = (payload as MultipleChoicePayload | null)?.options;
      const weights = responseField(criterion, 'weights');
      if (Array.isArray(weights) && weights.some(weight => typeof weight === 'number')) {
        // A weighted question: every option that scores is part of the key, with what it is worth.
        return weights.flatMap((weight, index) =>
          typeof weight === 'number' && weight > 0
            ? [line(`${optionAt(options, index, t)} (${String(weight).replace('.', ',')} %)`)]
            : [],
        );
      }
      const many = responseField(criterion, 'correctIndexes');
      const indexes = Array.isArray(many) ? many : [responseField(criterion, 'correctIndex')];
      return indexes
        .filter(index => typeof index === 'number')
        .map(index => line(optionAt(options, index, t)));
    }
    case 'TRUE_FALSE': {
      const value = responseField(criterion, 'correctValue');
      return typeof value === 'boolean'
        ? [line(t(value ? 'theoretical.attempt.review.true' : 'theoretical.attempt.review.false'))]
        : [];
    }
    case 'SHORT_ANSWER': {
      const answers = responseField(criterion, 'answers');
      return Array.isArray(answers)
        ? answers
            .filter(
              (answer): answer is string => typeof answer === 'string' && answer.trim() !== '',
            )
            .map(answer => line(answer))
        : [];
    }
    case 'NUMERIC': {
      const expected = responseField(criterion, 'expectedValue');
      return typeof expected === 'number' ? [line(formatCalculatedValue(expected))] : [];
    }
    case 'MISSING_WORD': {
      const gaps = (payload as MissingWordPayload | null)?.gaps ?? [];
      const keys = responseField(criterion, 'gaps');
      return Array.isArray(keys)
        ? keys.map((gap, position) =>
            line(
              optionAt(gaps[position]?.options, responseField(gap, 'correctIndex'), t),
              t('theoretical.attempt.review.gap', { number: position + 1 }),
            ),
          )
        : [];
    }
    case 'OPEN_ANSWER': {
      const rubric = responseField(criterion, 'rubric');
      const instructions = responseField(criterion, 'gradingInstructions');
      const text = [rubric, instructions].find(
        (each): each is string => typeof each === 'string' && each.trim() !== '',
      );
      return text === undefined ? [] : [line(text)];
    }
    case 'ORDERING': {
      const order = responseField(criterion, 'order');
      return Array.isArray(order)
        ? order.map((item, index) => line(shown(item), String(index + 1)))
        : [];
    }
    case 'MATCHING':
    case 'RANDOM_MATCHING': {
      const pairs = responseField(criterion, 'pairs');
      return Array.isArray(pairs)
        ? pairs.map(pair =>
            line(shown(responseField(pair, 'right')), shown(responseField(pair, 'left'))),
          )
        : [];
    }
    case 'CALCULATED':
    case 'CALCULATED_SIMPLE':
    case 'CALCULATED_MULTIPLE_CHOICE': {
      const formula = responseField(criterion, 'formula');
      return typeof formula === 'string' && formula.trim() !== ''
        ? [line(calculatedKeyText(formula, criterion))]
        : [];
    }
    case 'CLOZE':
      return clozeKeyLines(criterion, payload as ClozePayloadView | null, t);
    default:
      return [];
  }
};

/**
 * The key of a calculated question with the draw of the attempt (H-30): "b = 7 → b * 4 = 28". The draw
 * (`values`) and the result (`expectedValue`) are shown when the back sends them; without them the
 * formula goes alone.
 * @param formula   the formula of the question
 * @param criterion the criterion, with the draw and the result when the back computed them
 * @returns the text of the key
 */
const calculatedKeyText = (formula: string, criterion: unknown): string => {
  const values = responseField(criterion, 'values');
  const drawn =
    values !== null && typeof values === 'object'
      ? Object.entries(values as Record<string, unknown>)
          .filter((entry): entry is [string, number] => typeof entry[1] === 'number')
          .map(([name, value]) => `${name} = ${formatCalculatedValue(value)}`)
      : [];
  const expected = responseField(criterion, 'expectedValue');
  const withDraw = drawn.length > 0 ? `${drawn.join(', ')} → ${formula}` : formula;
  return typeof expected === 'number'
    ? `${withDraw} = ${formatCalculatedValue(expected)}`
    : withDraw;
};

/** The key of a CLOZE, blank by blank, each read as the criterion of its own subtype (HU40). */
const clozeKeyLines = (
  criterion: unknown,
  payload: ClozePayloadView | null,
  t: ReviewTranslate,
): ReviewAnswerLine[] => {
  const blanks = responseField(criterion, 'blanks');
  if (!Array.isArray(blanks)) {
    return [];
  }
  return blanks.flatMap((blank, index) => {
    const view = payload?.blanks?.[index];
    const declared = responseField(blank, 'type');
    const blankType = typeof declared === 'string' ? declared : (view?.type ?? '');
    const text = describeCriterion(blankType, responseField(blank, 'criterion'), view?.payload, t)
      .map(each => each.text)
      .join(', ');
    return text === ''
      ? []
      : [line(text, t('theoretical.attempt.review.blank', { number: index + 1 }))];
  });
};

/** A CLOZE answers blank by blank, each in the shape of its own subtype (HU40). */
const clozeLines = (
  payload: ClozePayloadView | null,
  response: unknown,
  t: ReviewTranslate,
): ReviewAnswerLine[] => {
  const blanks = responseField(response, 'blanks');
  if (!Array.isArray(blanks)) {
    return [];
  }
  return blanks
    .map(blank => {
      const index = Number(responseField(blank, 'index'));
      const view = payload?.blanks?.[index];
      const text = describeResponse(
        view?.type ?? '',
        view?.payload,
        responseField(blank, 'response'),
        t,
      )
        .map(each => each.text)
        .join(', ');
      return { index, text };
    })
    .filter(blank => blank.text !== '')
    .sort((a, b) => a.index - b.index)
    .map(blank =>
      line(blank.text, t('theoretical.attempt.review.blank', { number: blank.index + 1 })),
    );
};

const variablesOf = (question: StudentQuestion): ReviewQuestion['variables'] =>
  Object.entries((question.payload as CalculatedStudentPayload | null)?.values ?? {}).map(
    ([name, value]) => ({ name, text: formatCalculatedValue(value) }),
  );

/**
 * Builds the review of a submitted attempt from what the backend gives the student: the
 * questions with the saved answers (`student-view`) and the points per question (`result`).
 * The correction key comes only in the feedback, and only once the answers are revealed; without
 * it the review tells how each question went, never what the right answer was.
 * @param view   the student view of the attempt
 * @param result the result of the attempt
 * @param i18n   the translation port, read in the active language
 * @param feedback the professor's feedback per question (HU121), when the review could be read
 * @returns the review, one row per question in the order the student saw them
 */
export const buildAttemptReview = (
  view: StudentContent,
  result: AttemptResult,
  i18n: I18nPort,
  feedback: AttemptReviewFeedback | null = null,
): AttemptReview => {
  const t: ReviewTranslate = (key, params) => i18n.t(key, params);
  const scale = gradeScaleOf(result.gradeScale ?? view.gradeScale);
  // Without the review call the back's decision is unknown: a withheld correction still reaches
  // the result as no items, so the questions then show neutral instead of as pending.
  const correctionVisible = feedback
    ? feedback.correctionVisible !== false
    : result.items.length > 0 || view.questions.length === 0;
  // Without the review the mode is unknown, and a NEVER challenge shows the grade alone: the
  // answers then follow the correction, so a failed read never shows more than the back allows.
  const submittedAnswersVisible = feedback?.submittedAnswersVisible ?? correctionVisible;
  const items = new Map(result.items.map(item => [item.itemVersionId, item]));
  const answers = new Map(
    (view.draft?.answers ?? []).map(answer => [answer.itemVersionId, answer.response]),
  );
  const feedbacks = new Map(
    (feedback?.questions ?? []).map(question => [question.itemVersionId, question]),
  );
  const questions = view.questions.map((question, index): ReviewQuestion => {
    const item = correctionVisible ? items.get(question.itemVersionId) : undefined;
    const written = correctionVisible ? feedbacks.get(question.itemVersionId) : undefined;
    const teacherFeedback = written?.teacherFeedback?.trim() ?? '';
    const lines = describeResponse(
      question.type,
      question.payload,
      answers.get(question.itemVersionId),
      t,
    );
    return {
      position: index + 1,
      itemVersionId: question.itemVersionId,
      statement: question.statement,
      type: question.type,
      typeLabel: theoryItemTypeLabel(i18n, question.type),
      variables: variablesOf(question),
      answered: lines.length > 0,
      lines,
      outcome: reviewOutcomeOf(item),
      pointsObtained:
        item?.pointsObtained == null
          ? null
          : formatInScale(item.pointsObtained, scale, i18n.locale()),
      pointsPossible: formatInScale(item?.pointsPossible ?? question.points, scale, i18n.locale()),
      teacherFeedback: teacherFeedback.length > 0 ? teacherFeedback : null,
      aiAssisted: written?.aiAssisted === true,
      annulled: written?.annulled === true,
      points: question.points,
      // Only the types the page draws with their options; an open answer never carries its payload here.
      payload: DRAWN_TYPES.has(question.type) ? (question.payload ?? null) : null,
      response: answers.get(question.itemVersionId),
      // The key only once the review reveals it; a null key counts as none.
      answerKey:
        correctionVisible && feedback?.answersRevealed
          ? markedKey(question.type, written?.correctAnswer ?? undefined, question.payload)
          : undefined,
    };
  });
  return {
    attemptId: result.attemptId,
    status: result.status,
    submitted: result.submitted,
    grade:
      result.status === 'GRADED' ? formatInScale(result.grade ?? 0, scale, i18n.locale()) : null,
    manuallyAdjusted: result.manuallyAdjusted,
    scale,
    correctCount: questions.filter(question => question.outcome === 'correct').length,
    correctionVisible,
    // Same condition as each question's key: the note hides only when the key is really shown.
    answersRevealed: correctionVisible && feedback?.answersRevealed === true,
    submittedAnswersVisible,
    correctionRelease:
      CHALLENGE_CORRECTION_RELEASE_OPTIONS.find(
        release => release === feedback?.correctionRelease,
      ) ?? null,
    annulled: feedback?.annulled === true,
    questions,
  };
};
