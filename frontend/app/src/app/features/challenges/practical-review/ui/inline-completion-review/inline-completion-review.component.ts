import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import {
  GenericBadge,
  GenericIcon,
  GenericText,
  GenericTitle,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { InlineReviewBlank } from '../../../practical-challenges/data-access/inline-attempt.models';

/** A blank placeholder of the code, as the backend renders it. */
const BLANK_PLACEHOLDER = /\[\[(\d+)\]\]/g;

/** A piece of the code: plain text, or the place of a blank. */
export interface CompletionSegment {
  readonly text: string;
  readonly blank?: InlineReviewBlank;
}

/**
 * Splits the code at its blank placeholders. A placeholder without a blank stays as text.
 * @param source the code, with `[[n]]` placeholders
 * @param blanks the blanks of the review
 * @returns the pieces of the code, in order
 */
export function completionSegments(
  source: string,
  blanks: readonly InlineReviewBlank[],
): CompletionSegment[] {
  const byNumber = new Map(blanks.map(blank => [blank.number, blank]));
  const segments: CompletionSegment[] = [];
  let last = 0;
  for (const match of source.matchAll(BLANK_PLACEHOLDER)) {
    const blank = byNumber.get(Number(match[1]));
    if (blank) {
      segments.push({ text: source.slice(last, match.index) }, { text: '', blank });
      last = match.index + match[0].length;
    }
  }
  segments.push({ text: source.slice(last) });
  return segments.filter(segment => segment.blank !== undefined || segment.text !== '');
}

/**
 * Teacher review of a code completion answer. Each blank shows, in its place in the code, what the
 * student answered, as a kit badge: green with a check when it is right, red with a cross when it is
 * not. The badge is interactive so it takes the focus: hovering or focusing it opens the kit tooltip
 * above it, which says whether the answer is right or which one was expected, and its accessible
 * name carries the same sentence for screen readers.
 */
@Component({
  selector: 'app-inline-completion-review',
  imports: [GenericBadge, GenericIcon, GenericText, GenericTitle, GenericTooltip, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './inline-completion-review.component.html',
  styleUrl: './inline-completion-review.component.css',
})
export class InlineCompletionReviewComponent {
  /** Code of the challenge, with `[[n]]` placeholders for the blanks. */
  readonly source = input.required<string>();
  /** Blanks with the answer of the student and the expected one. */
  readonly blanks = input.required<readonly InlineReviewBlank[]>();

  protected readonly segments = computed(() => completionSegments(this.source(), this.blanks()));

  protected readonly rightCount = computed(
    () => this.blanks().filter(blank => blank.correct).length,
  );
}
