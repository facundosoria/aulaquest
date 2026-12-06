import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericCallout, GenericSkeleton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { withoutInternalSections } from '../../data-access/statement-internal-sections';
import { MandatoryConditionKind } from '../../data-access/mandatory-conditions';
import { AttemptRequirementNoticeComponent } from '../attempt-requirement-notice/attempt-requirement-notice.component';
import { MarkdownViewerComponent } from '../markdown-viewer/markdown-viewer.component';

/**
 * Presentational statement of the challenge: what the student has to solve, shown whole and never
 * truncated (rendered as Markdown when the challenge type authors it so), and the deadline as a
 * sentence. While the statement loads a skeleton stands in, and
 * when it could not be read a non-blocking notice takes its place, because the launch flow must
 * work without it. The title and the facts of the challenge live in the launch hero above.
 */
@Component({
  selector: 'app-attempt-launch-brief',
  imports: [
    AttemptRequirementNoticeComponent,
    GenericCallout,
    GenericSkeleton,
    MarkdownViewerComponent,
    TPipe,
  ],
  template: `
    <section class="brief" aria-labelledby="launch-brief-title">
      <h2 id="launch-brief-title" class="brief-eyebrow">
        {{ 'attemptLaunch.statementTitle' | t }}
      </h2>
      @if (loading()) {
        <div aria-busy="true" data-testid="statement-loading">
          <generic-skeleton variant="text" [lines]="4" />
        </div>
      } @else if (failed()) {
        <generic-callout tone="warning" [title]="'attemptLaunch.statementErrorTitle' | t">
          <p>{{ 'attemptLaunch.statementErrorBody' | t }}</p>
        </generic-callout>
      } @else if (statement()) {
        @if (markdown()) {
          <app-markdown-viewer
            class="brief-statement brief-statement-markdown"
            data-testid="statement"
            [source]="markdownStatement()"
          />
        } @else {
          <p class="brief-statement" data-testid="statement">{{ statement() }}</p>
        }
      }
      @if (mandatoryKind(); as kind) {
        <app-attempt-requirement-notice [kind]="kind" />
      }
      @if (deadlineText(); as deadline) {
        <!-- Plain text on purpose: it is never inside a live region. -->
        <p class="brief-deadline">
          <span class="brief-eyebrow">{{ 'attemptLaunch.deadlineLabel' | t }}</span>
          <strong data-testid="deadline">{{ deadline }}</strong>
        </p>
      }
    </section>
  `,
  styleUrl: './attempt-launch-brief.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptLaunchBriefComponent {
  /** When the deadline falls and the time left, or null without a deadline. */
  readonly deadlineText = input<string | null>(null);
  /** Statement of the challenge, plain text unless `markdown` is set. */
  readonly statement = input<string | null>(null);
  /** The statement is Markdown (with Mermaid diagrams) and is rendered instead of shown as typed. */
  readonly markdown = input(false);
  /** The Markdown statement without the sections written for the generator, never shown to the student. */
  readonly markdownStatement = computed(() => withoutInternalSections(this.statement() ?? ''));
  /** The statement is still loading. */
  readonly loading = input(false);
  /** The statement could not be read. */
  readonly failed = input(false);
  /** The mandatory condition of the challenge, shown as the requirement a new attempt will be pinned to. */
  readonly mandatoryKind = input<MandatoryConditionKind | null>(null);
}
