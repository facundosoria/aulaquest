import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericIcon,
  GenericText,
  GenericTitle,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import {
  InlineReviewBug,
  InlineReviewRange,
  LineRange,
  linesOf,
} from '../../../practical-challenges/data-access/inline-attempt.models';

/** How a line reads in the review: inside a right mark, a wrong mark or a bug of the key. */
export type BugLineMark = 'right' | 'wrong' | 'bug';

/** A line of the code with its mark, ready to show. */
export interface BugReviewLine {
  readonly number: number;
  readonly text: string;
  readonly mark: BugLineMark | null;
  /** Whether the line opens its range, where the range tag is shown. */
  readonly opensRange: boolean;
  /** 1-based number of the bug of the key that holds the line, 0 when none does. */
  readonly bug: number;
}

/** Keys that hold the reveal button down from the keyboard. */
const HOLD_KEYS = new Set([' ', 'Enter']);

/**
 * Builds the lines of the review: the student's marks, or the bugs of the key while they are
 * revealed. A line takes the first range that holds it.
 * @param source the code
 * @param marked the ranges the student marked, each judged
 * @param bugs the bugs of the key
 * @param revealed whether the bugs of the key are shown instead of the student's marks
 * @returns the lines with their marks
 */
export function bugReviewLines(
  source: string,
  marked: readonly InlineReviewRange[],
  bugs: readonly InlineReviewBug[],
  revealed: boolean,
): BugReviewLine[] {
  const holds = (range: LineRange, line: number): boolean => range.from <= line && line <= range.to;
  return linesOf(source).map((text, index) => {
    const number = index + 1;
    const shown = text === '' ? ' ' : text;
    if (revealed) {
      const bugIndex = bugs.findIndex(bug => holds(bug.lines, number));
      const bug = bugs[bugIndex];
      return {
        number,
        text: shown,
        mark: bug ? 'bug' : null,
        opensRange: !!bug && bug.lines.from === number,
        bug: bugIndex + 1,
      };
    }
    const range = marked.find(item => holds(item, number));
    return {
      number,
      text: shown,
      mark: range ? (range.correct ? 'right' : 'wrong') : null,
      opensRange: !!range && range.from === number,
      bug: 0,
    };
  });
}

/**
 * Teacher review of a bug hunting answer. The lines the student marked are underlined in green
 * when the range is exactly a bug of the key and in red when it is not, each range tagged in text
 * too. Holding the eye button down (pointer, Space or Enter) swaps the student's marks for the bugs
 * the teacher declared, without their descriptions; letting it go brings the answer back, so the two
 * are never mixed up. The button sits on the code frame and the code scrolls under it, so it stays
 * within reach however long the code is.
 */
@Component({
  selector: 'app-inline-bug-review',
  imports: [
    GenericBadge,
    GenericButtonStyle,
    GenericIcon,
    GenericText,
    GenericTitle,
    GenericTooltip,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './inline-bug-review.component.html',
  styleUrl: './inline-bug-review.component.css',
})
export class InlineBugReviewComponent {
  /** Code of the challenge, as the student read it. */
  readonly source = input.required<string>();
  /** Ranges the student marked, each judged against the key. */
  readonly markedRanges = input.required<readonly InlineReviewRange[]>();
  /** Bugs of the answer key. */
  readonly bugs = input.required<readonly InlineReviewBug[]>();

  /** Whether the reveal button is held down, showing the bugs of the key. */
  readonly revealed = signal(false);

  protected readonly lines = computed(() =>
    bugReviewLines(this.source(), this.markedRanges(), this.bugs(), this.revealed()),
  );

  protected readonly rightCount = computed(
    () => this.markedRanges().filter(range => range.correct).length,
  );
  protected readonly wrongCount = computed(() => this.markedRanges().length - this.rightCount());

  /**
   * Starts the reveal with the main pointer button.
   * @param event the press on the button
   */
  press(event: PointerEvent): void {
    if (event.button === 0) this.revealed.set(true);
  }

  /** Ends the reveal: the button was let go, left, or lost the focus. */
  release(): void {
    this.revealed.set(false);
  }

  /**
   * Starts the reveal from the keyboard. Space would also scroll the page, so it is kept.
   * @param event the key pressed on the button
   */
  keyDown(event: KeyboardEvent): void {
    if (!HOLD_KEYS.has(event.key)) return;
    event.preventDefault();
    this.revealed.set(true);
  }

  /**
   * Ends the reveal when the holding key is let go.
   * @param event the key released on the button
   */
  keyUp(event: KeyboardEvent): void {
    if (HOLD_KEYS.has(event.key)) this.release();
  }
}
