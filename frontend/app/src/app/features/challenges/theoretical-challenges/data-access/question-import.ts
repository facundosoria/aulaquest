import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map, of, switchMap } from 'rxjs';

import {
  HttpGenericService,
  RequestOptions,
  errorBody,
  skipErrorToast,
} from '../../../../core/http';
import { ProblemFieldError } from '../../../../core/models/problem-details.model';

import { TheoryTranslate } from './theory-translate';
import { DraftQuestion, DraftQuestionBlank, DraftView } from './question-generator.models';
import { sumPoints } from './draft-review.rules';
import { httpFailureOf } from './question-generator.rules';
import {
  TheoryItem,
  TheoryItemRequest,
  TheoryItemType,
  translateProblemCodes,
  hasBackendProblem,
} from './theory-bank.models';
import { COHORT_PARAM } from './course-bank';
import { ITEMS_PATH } from './theory-bank.service';
import { MAX_CATEGORIES_PER_ITEM } from './item-category.models';
import { shuffledCopy } from './shuffled-copy';

/**
 * Which generated question an imported item comes from (HU84). The request and
 * the position identify it across draft versions; the question id does not.
 * Wire: `origin` with `generation_request_id` and `position`.
 */
export interface ItemOrigin {
  generationRequestId: string;
  position: number;
  /** Cohort of the request. Optional for the bank, but without it the open answers get no correction suggestion (HU91). */
  courseCohortId?: string;
}

/** Body of `POST /items` for an imported question: the item plus its origin. */
export interface ImportedItemRequest extends TheoryItemRequest {
  origin: ItemOrigin;
}

/** An item as `POST /items` returns it, with the origin it was imported from. */
type ImportedTheoryItem = TheoryItem & { origin?: ItemOrigin };

/** What the bank answered for one imported question. */
export interface ImportedItem {
  item: ImportedTheoryItem;
  /** `true` with 201 (created now); `false` with 200 (it was already imported). */
  created: boolean;
  /**
   * HU111: an already imported question with no course: it was imported before the banks by
   * course, so it shows in no course bank (#11691). Only for `created: false`.
   */
  outsideCourse?: boolean;
  /**
   * HU110: whether an already imported question has the chosen categories now. The bank does not
   * touch an existing item, so they are added apart. Absent when it was created now or none were
   * chosen.
   */
  categoriesApplied?: boolean;
}

/** The key of one blank of a `CLOZE` question in the bank: its type, its points and its own key. */
interface ClozeBlankKey {
  type: DraftQuestionBlank['type'];
  points: number;
  criterion: unknown;
}

/** One blank of a `CLOZE` question as the bank holds it: what the student sees and its key. */
const toClozeBlank = (blank: DraftQuestionBlank): { payload: unknown; key: ClozeBlankKey } => {
  const key = (criterion: unknown): ClozeBlankKey => ({
    type: blank.type,
    points: blank.points,
    criterion,
  });
  switch (blank.type) {
    case 'MULTIPLE_CHOICE':
      return {
        payload: { options: [...(blank.options ?? [])] },
        key: key({ correctIndex: blank.correctOptionIndex }),
      };
    case 'SHORT_ANSWER':
      return {
        payload: {},
        key: key({ answers: blank.expectedAnswer ? [blank.expectedAnswer] : [] }),
      };
    case 'NUMERIC':
      return {
        payload: {},
        key: key({ expectedValue: blank.expectedValue, tolerance: blank.tolerance }),
      };
  }
};

/** What {@link toImportedItem} needs besides the question; every field is optional. */
export interface ImportedItemOptions {
  /** The cohort the request belongs to (HU91). */
  courseCohortId?: string;
  /** HU110: the professor's categories for the question; none is the default. */
  categoryIds?: readonly number[];
  /** Where the shuffle of `MATCHING` and `ORDERING` draws from. */
  random?: () => number;
  /**
   * HU123: whether an `OPEN_ANSWER` asks for the AI correction. Left out, the field is not sent and
   * the backend applies its default (on for generated questions). Other types ignore it.
   */
  aiCorrection?: boolean;
}

/**
 * Converts a generated question into an item of the bank (contract with Tema
 * 07, section 9). The answer goes only in the `criterion`, which students never
 * see; the difficulty and the source fragment are not imported.
 * @param question an approved question of an approved draft
 * @param generationRequestId the request the draft belongs to
 * @param options the course, categories, shuffle and AI correction of the item
 * @returns the body of `POST /items`, or undefined for a type the bank cannot hold
 */
export const toImportedItem = (
  question: DraftQuestion,
  generationRequestId: string,
  {
    courseCohortId,
    categoryIds = [],
    random = Math.random,
    aiCorrection,
  }: ImportedItemOptions = {},
): ImportedItemRequest | undefined => {
  const origin: ItemOrigin = { generationRequestId, position: question.position, courseCohortId };
  const item = (
    type: TheoryItemType,
    payload: unknown,
    criterion: unknown,
  ): ImportedItemRequest => ({
    statement: question.statement,
    type,
    payload,
    criterion,
    origin,
    ...(categoryIds.length > 0 ? { categoryIds: [...categoryIds] } : {}),
  });
  switch (question.type) {
    case 'MULTIPLE_CHOICE':
      // Several right options score only when the student marks exactly those.
      return (question.correctOptionIndexes?.length ?? 0) > 1
        ? item(
            'MULTIPLE_CHOICE',
            { options: [...(question.options ?? [])], multipleAnswers: true },
            {
              correctIndexes: [...(question.correctOptionIndexes ?? [])],
              scoring: { mode: 'ALL_OR_NOTHING' },
            },
          )
        : item(
            'MULTIPLE_CHOICE',
            { options: [...(question.options ?? [])] },
            { correctIndex: question.correctOptionIndex },
          );
    case 'TRUE_FALSE':
      return item('TRUE_FALSE', {}, { correctValue: question.correctAnswer });
    case 'SHORT_ANSWER':
      // Without an answer the list is empty, so the bank rejects it with its own message (answers_min_size).
      return item(
        'SHORT_ANSWER',
        {},
        { answers: question.expectedAnswer ? [question.expectedAnswer] : [] },
      );
    case 'OPEN_ANSWER':
      // OPEN_ANSWER needs a prompt: the generator only writes the statement, so it is also the
      // prompt, and the guide answer stays as the professor's rubric.
      return {
        ...item(
          'OPEN_ANSWER',
          { instructions: question.statement },
          { rubric: question.expectedAnswer },
        ),
        ...(aiCorrection !== undefined ? { aiCorrection } : {}),
      };
    case 'MATCHING': {
      // The right side goes shuffled: in order, each concept would sit next to its definition.
      const pairs = (question.pairs ?? []).map(pair => ({ ...pair }));
      return item(
        'MATCHING',
        {
          left: pairs.map(pair => pair.left),
          right: shuffledCopy(
            pairs.map(pair => pair.right),
            random,
          ),
        },
        { pairs },
      );
    }
    case 'ORDERING': {
      const order = [...(question.orderedItems ?? [])];
      return item('ORDERING', { items: shuffledCopy(order, random) }, { order });
    }
    case 'MISSING_WORD': {
      const gaps = question.gaps ?? [];
      return item(
        'MISSING_WORD',
        { text: question.text, gaps: gaps.map(gap => ({ options: [...gap.options] })) },
        { gaps: gaps.map(gap => ({ correctIndex: gap.correctIndex })) },
      );
    }
    case 'NUMERIC':
      return item(
        'NUMERIC',
        {},
        { expectedValue: question.expectedValue, tolerance: question.tolerance },
      );
    case 'CLOZE': {
      // The bank checks that the total is the sum of the blanks (points_sum_mismatch).
      const blanks = (question.blanks ?? []).map(toClozeBlank);
      return item(
        'CLOZE',
        { text: question.text, blanks: blanks.map(blank => ({ payload: blank.payload })) },
        {
          totalPoints: sumPoints(blanks.map(blank => blank.key.points)),
          blanks: blanks.map(blank => blank.key),
        },
      );
    }
    default:
      return undefined;
  }
};

/**
 * The questions an import takes: only the approved ones of an approved draft,
 * in position order (HU87 CA5, CA6).
 * @param draft the draft shown
 * @returns the questions to import, or none while the draft is in review
 */
export const importableQuestions = (draft: DraftView): DraftQuestion[] =>
  draft.status === 'APPROVED'
    ? draft.questions
        .filter(question => question.reviewStatus === 'APPROVED')
        .sort((a, b) => a.position - b.position)
    : [];

/** How one question of an import ended. */
export type ImportOutcome = 'created' | 'existing' | 'failed' | 'unsupported';

/** One line of the import summary. */
export interface ImportResult {
  position: number;
  outcome: ImportOutcome;
  /** Why it failed, for `failed` and `unsupported`. */
  reason?: string;
  /** HU111: already imported before the banks by course, so it is in no course bank. */
  outsideCourse?: boolean;
  /** HU110: already imported, and the chosen categories could not be added to it. */
  categoriesNotApplied?: boolean;
}

/**
 * Explains why the bank rejected an imported question, in words. The bank sends the rejection
 * as `field: code` in `message` (HU110, HU111).
 * @param error what `POST /items` failed with
 * @returns the reason shown in the summary
 */
export const importFailureReason = (error: unknown, t: TheoryTranslate = key => key): string => {
  const failure = httpFailureOf(error);
  if (!failure) {
    return t('theoretical.draftReview.importErrors.unexpected');
  }
  const body = failure.problem as { message?: unknown };
  const message = typeof body.message === 'string' ? body.message.trim() : '';
  switch (failure.status) {
    case 0:
      return t('theoretical.draftReview.importErrors.offline');
    case 400: {
      if (hasBackendProblem(error, 'origin.course_cohort_id', 'item.origin.course_mismatch')) {
        return t('theoretical.draftReview.importErrors.courseMismatch');
      }
      // UUID-015: only cataloged rejection codes are shown, translated; an arbitrary
      // server string falls back to a generic localized copy instead of being interpolated.
      const errors = errorBody(error)?.['errors'];
      const structured = Array.isArray(errors)
        ? (errors as readonly Partial<ProblemFieldError>[]).flatMap(entry => {
            const rule = entry?.params?.['rule'] ?? entry?.code;
            const params =
              entry?.params && typeof entry.params === 'object'
                ? Object.fromEntries(
                    Object.entries(entry.params).filter(
                      (part): part is [string, string | number] =>
                        typeof part[1] === 'string' || typeof part[1] === 'number',
                    ),
                  )
                : {};
            const translated =
              typeof rule === 'string' ? translateProblemCodes(t, rule, params) : null;
            return translated ? [translated] : [];
          })
        : [];
      const rejection = structured.length
        ? [...new Set(structured)].join('; ')
        : Array.isArray(errors) && errors.length
          ? null
          : message !== ''
            ? translateProblemCodes(t, message)
            : null;
      return rejection !== null
        ? t('theoretical.draftReview.importErrors.rejected', { message: rejection })
        : t('theoretical.draftReview.importErrors.rejectedGeneric');
    }
    case 403:
      // item.course.not_teacher: also a read-only teacher, and a user id that is not a UUID.
      return t('theoretical.draftReview.importErrors.forbidden');
    case 404:
      // The bank answers 404 to a category that is not the professor's, as to one removed.
      return t('theoretical.draftReview.importErrors.categoryMissing');
    case 422:
      return hasBackendProblem(error, 'category_ids', 'item.category.too_many')
        ? t('theoretical.draftReview.importErrors.tooManyCategories', {
            max: MAX_CATEGORIES_PER_ITEM,
          })
        : t('theoretical.draftReview.importErrors.failed');
    case 503:
      return t(
        errorBody(error)?.['params'] &&
          (errorBody(error)?.['params'] as Record<string, unknown>)['dependency'] === 'courses'
          ? 'theoretical.draftReview.importErrors.coursesUnavailable'
          : 'theoretical.draftReview.importErrors.failed',
      );
    default:
      return t('theoretical.draftReview.importErrors.failed');
  }
};

/** Summary counts of an import. */
export interface ImportSummary {
  created: number;
  existing: number;
  /** Already imported questions that show in no course bank (HU111). */
  outsideCourse: number;
  /** Already imported questions that did not get the chosen categories (HU110). */
  categoriesNotApplied: number;
  failed: ImportResult[];
}

/**
 * Adds up an import.
 * @param results one line per question
 * @returns how many were created, how many were already there and which failed
 */
export const summarizeImport = (results: ImportResult[]): ImportSummary => ({
  created: results.filter(result => result.outcome === 'created').length,
  existing: results.filter(result => result.outcome === 'existing').length,
  outsideCourse: results.filter(result => result.outsideCourse).length,
  categoriesNotApplied: results.filter(result => result.categoriesNotApplied).length,
  failed: results.filter(result => result.outcome === 'failed' || result.outcome === 'unsupported'),
});

/**
 * Imports generated questions into the professor's bank (HU87). It reads the
 * status of `POST /items`: with an `origin`, the bank answers 201 when it
 * creates the item and 200 when that question was already imported (HU84), so
 * repeating an import never duplicates questions.
 */
@Injectable({ providedIn: 'root' })
export class QuestionImportService {
  private readonly http = inject(HttpGenericService);

  /**
   * Imports one question.
   * @param request the converted question with its origin
   * @param cohortId HU111: the course of the generation request, where the question lands
   * @returns the item and whether it was created now
   */
  importItem(
    request: ImportedItemRequest,
    cohortId: string,
    options: RequestOptions = {},
  ): Observable<ImportedItem> {
    return this.http
      .postResponse<ImportedTheoryItem>(ITEMS_PATH, request, {
        params: { [COHORT_PARAM]: cohortId },
        ...options,
      })
      .pipe(
        switchMap(response => {
          const item = response.body!;
          if (response.status === 201) {
            return of<ImportedItem>({ item, created: true });
          }
          // HU111: the server completes the origin cohort of every item in a course, so an item
          // without it was imported before the banks by course and has no course (#11691).
          const existing: ImportedItem = {
            item,
            created: false,
            outsideCourse: !item.origin?.courseCohortId,
          };
          return request.categoryIds?.length
            ? this.addCategories(item, request.categoryIds).pipe(
                map(categoriesApplied => ({ ...existing, categoriesApplied })),
              )
            : of(existing);
        }),
      );
  }

  /**
   * HU110: adds the chosen categories to a question that was already imported. The bank returns
   * it untouched, and `PUT` replaces the whole set, so its own categories are kept.
   * @param item the question as the bank returned it
   * @param chosen the categories chosen for the import
   * @returns whether the question has them now
   */
  private addCategories(item: ImportedTheoryItem, chosen: readonly number[]): Observable<boolean> {
    const current = (item.categories ?? []).map(category => category.id);
    const wanted = [...new Set([...current, ...chosen])];
    if (wanted.length === current.length) {
      return of(true);
    }
    // An extra of the import: a failure is reported as false and the import says so, with no toast.
    return this.http
      .put(
        `${ITEMS_PATH}/${item.itemId}/categories`,
        { categoryIds: wanted },
        { context: skipErrorToast() },
      )
      .pipe(
        map(() => true),
        catchError(() => of(false)),
      );
  }
}
