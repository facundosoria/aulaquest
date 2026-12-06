import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericBadge, GenericCodeBlock } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { VpcrSeverity } from '../../data-access/review-challenge.models';
import { vpcrSeverityLabelKey, vpcrSeverityTone } from '../vpcr-severity';

/**
 * One comment of a virtual peer code review, as the three screens that show one draw it: the
 * severity and where it points, what the reviewer wrote, and the suggested fix in a code box.
 * Read-only on purpose: acting on the comment is the host's business, through the `actions` slot.
 */
@Component({
  selector: 'app-vpcr-comment-card',
  standalone: true,
  imports: [GenericBadge, GenericCodeBlock, TPipe],
  template: `
    <article class="comment">
      <header class="head">
        @if (severity()) {
          <generic-badge [tone]="tone()">{{ labelKey() | t }}</generic-badge>
        }
        @if (location()) {
          <span class="location">{{ location() }}</span>
        }
        <ng-content select="[actions]" />
      </header>
      <p class="body">{{ body() }}</p>
      @if (suggestedFix(); as fix) {
        <div class="fix">
          <span class="fix-label">{{ 'vpcr.suggestedFix' | t }}</span>
          <generic-code-block [code]="fix" />
        </div>
      }
    </article>
  `,
  styles: `
    .comment {
      border: 1px solid var(--border-subtle);
      border-radius: var(--radius-card);
      background: var(--bg-surface);
      padding: var(--space-3);
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
    }
    .head {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      flex-wrap: wrap;
    }
    /* The location takes the room the actions leave, so they stay on the right. */
    .location {
      color: var(--text-secondary);
      font-size: var(--fs-small);
      overflow-wrap: anywhere;
      margin-right: auto;
    }
    .body {
      margin: 0;
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }
    .fix {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
    }
    .fix-label {
      color: var(--text-secondary);
      font-size: var(--fs-small);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class VpcrCommentCardComponent {
  /** Severity of the comment; a review read from the service may carry none. */
  readonly severity = input<VpcrSeverity | null>(null);
  /** File and range, or the part of the pull request, already in the reader's language. */
  readonly location = input('');
  readonly body = input.required<string>();
  /** The reviewer's code suggestion, shown in a code box only when there is one. */
  readonly suggestedFix = input<string | null>(null);

  protected readonly tone = computed(() => vpcrSeverityTone(this.severity()));
  protected readonly labelKey = computed(() => vpcrSeverityLabelKey(this.severity()));
}
