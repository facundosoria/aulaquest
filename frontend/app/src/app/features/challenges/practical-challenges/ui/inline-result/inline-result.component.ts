import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import {
  GenericBadge,
  GenericGradeBadge,
  GenericIcon,
  GenericStatusIcon,
  GenericText,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import {
  BUGS_ITEM,
  InlineItemResult,
  InlineResult,
  InlineScoringMode,
} from '../../data-access/inline-attempt.models';
import { SqlVerdictPanelComponent } from '../sql-verdict-panel/sql-verdict-panel.component';

/**
 * How the student answered the blanks of a code completion: picking among the code blocks the
 * teacher wrote, writing the code, or both in different blanks.
 */
export type InlineAnswerKind = 'OPTIONS' | 'FREE_TEXT' | 'MIXED';

/** How many items of an answer were right and wrong, and the rule that turned them into a grade. */
export interface InlineCounts {
  readonly right: number;
  readonly wrong: number;
  readonly scoringMode: InlineScoringMode;
  /** Bug hunting counts marked ranges; code completion counts blanks. */
  readonly bugHunting: boolean;
  /** How the blanks were answered; null for bug hunting, which has no blanks. */
  readonly answerKind: InlineAnswerKind | null;
}

/** A graded item of bug hunting or code completion, ready to show. */
interface ItemRow {
  readonly id: string;
  readonly correct: boolean;
  readonly key: string;
  /** Number of the blank, from 1; 0 for the bugs verdict. */
  readonly blank: number;
}

/**
 * Grade of a finished inline attempt, read from `inline/result`, for the
 * review of "Mis intentos": inline attempts have no engine correction, so this
 * is their result. An SQL attempt shows the verdict of each dataset; bug
 * hunting and code completion show one line per graded item. The blank number
 * is the position of the item among the blanks, as the result lists them in
 * the order of the code. With `itemized` off only the grade, the counts and the scoring rule are
 * shown, for a reader who sees each item elsewhere: the rule explains a grade that the counts alone
 * would not (one right range out of two is 0 under all or nothing).
 */
@Component({
  selector: 'app-inline-result',
  imports: [
    GenericBadge,
    GenericGradeBadge,
    GenericIcon,
    GenericStatusIcon,
    GenericText,
    GenericTitle,
    SqlVerdictPanelComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (isSql()) {
      <app-sql-verdict-panel [items]="result().items" [quality]="result().quality" />
    } @else {
      <section class="result" aria-labelledby="inline-result-title">
        <generic-title id="inline-result-title" [level]="2">
          {{ 'inlineAttempt.result.title' | t }}
        </generic-title>
        @if (result().quality !== null) {
          <p class="grade">
            <generic-grade-badge [score]="result().quality ?? 0" />
            <span>
              {{ 'inlineAttempt.result.quality' | t: { quality: result().quality ?? 0 } }}
            </span>
          </p>
        }
        @if (itemized()) {
          <ul class="items">
            @for (row of rows(); track row.id) {
              <li class="item">
                <generic-status-icon [tone]="row.correct ? 'success' : 'danger'" [size]="20" />
                <span>{{ row.key | t: { n: row.blank } }}</span>
              </li>
            }
          </ul>
        } @else if (counts(); as count) {
          <!-- Tones and icons of the shared status families: done and failed. -->
          <p class="counts">
            <generic-badge size="sm" tone="success" appearance="soft">
              <generic-icon name="check" [size]="14" />
              {{ 'inlineAttempt.result.rightCount' | t: { n: count.right } }}
            </generic-badge>
            <generic-badge size="sm" tone="danger" appearance="soft">
              <generic-icon name="close" [size]="14" />
              {{ 'inlineAttempt.result.wrongCount' | t: { n: count.wrong } }}
            </generic-badge>
          </p>
          <!-- How the grade was reached: the scoring rule and, for blanks, how they were answered. -->
          <div class="rules">
            <generic-text [muted]="true" size="sm">{{ ruleKey(count) | t }}</generic-text>
            @if (count.answerKind; as kind) {
              <generic-text [muted]="true" size="sm">{{ answerKindKey(kind) | t }}</generic-text>
            }
          </div>
        }
      </section>
    }
  `,
  styleUrls: ['./inline-result.component.css'],
})
export class InlineResultComponent {
  /** The graded result of the attempt. */
  readonly result = input.required<InlineResult>();
  /** Whether each graded item is listed; off, only the grade and the counts are shown. */
  readonly itemized = input(true);
  /** How many items were right and wrong, shown when the items are not listed. */
  readonly counts = input<InlineCounts | null>(null);

  /** Whether the result is of an SQL attempt: its items carry feedback. */
  protected readonly isSql = computed(() =>
    this.result().items.some((item: InlineItemResult) => !!item.feedback),
  );

  /**
   * The sentence that says how the counts became the grade.
   * @param count the counts and the scoring rule
   * @returns the dictionary key of the rule
   */
  protected ruleKey(count: InlineCounts): string {
    if (count.scoringMode === 'PROPORTIONAL') return 'inlineAttempt.result.ruleProportional';
    return count.bugHunting
      ? 'inlineAttempt.result.ruleAllOrNothingBugs'
      : 'inlineAttempt.result.ruleAllOrNothingBlanks';
  }

  /**
   * The sentence that says how the blanks were answered.
   * @param kind how the blanks were answered
   * @returns the dictionary key of the sentence
   */
  protected answerKindKey(kind: InlineAnswerKind): string {
    switch (kind) {
      case 'OPTIONS':
        return 'inlineAttempt.result.answerOptions';
      case 'FREE_TEXT':
        return 'inlineAttempt.result.answerWritten';
      default:
        return 'inlineAttempt.result.answerMixed';
    }
  }

  protected readonly rows = computed<ItemRow[]>(() => {
    let blank = 0;
    return this.result().items.map(item => {
      const isBugs = item.itemId === BUGS_ITEM;
      if (!isBugs) blank += 1;
      const key = isBugs
        ? item.correct
          ? 'inlineAttempt.result.bugsFound'
          : 'inlineAttempt.result.bugsMissed'
        : item.correct
          ? 'inlineAttempt.result.blankRight'
          : 'inlineAttempt.result.blankWrong';
      return { id: item.itemId, correct: item.correct, key, blank: isBugs ? 0 : blank };
    });
  });
}
