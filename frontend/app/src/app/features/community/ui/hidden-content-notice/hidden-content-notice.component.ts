import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
} from '@angular/core';

import { GenericBadge, GenericButtonStyle } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import type { ReportReason, ReportTargetType } from '../../data-access/community.models';
import { reasonLabelKey, reasonTone } from '../../data-access/community.view';
import { ModerationDecisionModalComponent } from '../moderation-decision-modal/moderation-decision-modal.component';

/** Restore a moderator confirmed on a hidden piece of content, for the host to run. */
export interface HiddenContentRestoreRequest {
  readonly targetType: ReportTargetType;
  readonly targetId: string;
  readonly reportId: string | null;
  /** Reason the moderator wrote, already trimmed by the decision dialog. */
  readonly reason: string;
}

/**
 * Notice the thread shows in place of a piece of content that moderation hid. It carries
 * the reason, who hid it, and — for moderators and professors — the action that puts the
 * content back, which goes through the same reasoning as hiding it.
 *
 * Presentational: it only asks for the restore. The host (the thread page) runs the
 * request, shows the toast, and feeds back `submitting` and `errorKey` (clearing it when
 * `restoreOpen` turns true again); it closes the dialog by setting `restoreOpen` to false
 * once the backend answered.
 */
@Component({
  selector: 'app-community-hidden-content-notice',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge, GenericButtonStyle, ModerationDecisionModalComponent, TPipe],
  template: `
    <section class="hidden-notice" [attr.aria-label]="'community.hidden.badge' | t">
      <div class="hidden-head">
        <generic-badge tone="neutral">{{ 'community.hidden.badge' | t }}</generic-badge>
        @if (reason()) {
          <generic-badge [tone]="tone()">{{ reasonLabel() }}</generic-badge>
        }
      </div>

      <p class="hidden-reason">{{ reasonLine() }}</p>

      <div class="hidden-foot">
        <span class="hidden-byline">{{ byline() }}</span>
        @if (canRestore()) {
          <button genericButton type="button" variant="secondary" (click)="askRestore()">
            {{ 'community.hidden.restore' | t }}
          </button>
        }
      </div>
    </section>

    <app-community-moderation-decision-modal
      [(open)]="restoreOpen"
      decision="restore"
      [author]="author()"
      [quoted]="quoted()"
      [submitting]="submitting()"
      [errorKey]="errorKey()"
      (confirmed)="requestRestore($event)"
    />
  `,
  styleUrl: './hidden-content-notice.component.css',
})
export class HiddenContentNoticeComponent {
  private readonly i18n = inject(I18nPort);
  // Dates follow the pattern, zone and locale the admin configures (SYS-02..04).
  private readonly format = inject(RegionalFormatService);

  /** Kind of the hidden content. */
  readonly targetType = input.required<ReportTargetType>();

  /** Identifier of the hidden content. */
  readonly targetId = input.required<string>();

  /** Report the moderation closed, when the host knows it. */
  readonly reportId = input<string | null>(null);

  /** Reason of the report, shown as a badge. */
  readonly reason = input<ReportReason | null>(null);

  /** Explanation moderation left, when the backend exposes it. */
  readonly reasonText = input<string | null>(null);

  /** Author of the hidden content, for the restore dialog. */
  readonly author = input<string | null>(null);

  /** Hidden content itself, for the restore dialog. */
  readonly quoted = input<string | null>(null);

  /** Who hid the content, when the host knows it. */
  readonly moderatorName = input<string | null>(null);

  /** When the content was hidden, when the host knows it. */
  readonly hiddenAt = input<string | null>(null);

  /** Whether the reader may put the content back. */
  readonly canRestore = input(false);

  /** Whether the host is running the restore; the dialog locks its actions meanwhile. */
  readonly submitting = input(false);

  /** Translation key of the failed restore, shown inside the dialog; `null` while fine. */
  readonly errorKey = input<string | null>(null);

  /** Whether the restore dialog is open; the host closes it once the restore succeeded. */
  readonly restoreOpen = model(false);

  /** Emitted when the moderator confirmed the restore with a reason. */
  readonly restoreRequested = output<HiddenContentRestoreRequest>();

  protected readonly tone = computed(() => {
    const reason = this.reason();
    return reason ? reasonTone(reason) : 'neutral';
  });

  protected readonly reasonLabel = computed(() => {
    const reason = this.reason();
    return reason ? this.message(reasonLabelKey(reason)) : '';
  });

  /** Line under the badges: the moderation reason, when there is one. */
  protected readonly reasonLine = computed(() => {
    const text = this.reasonText();
    return text
      ? this.message('community.hidden.reasonWithText', { reason: text })
      : this.message('community.hidden.reason');
  });

  /** Who hid the content and when, with the parts the host could not provide left out. */
  protected readonly byline = computed(() => {
    const name = this.moderatorName();
    const date = this.format.dateTime(this.hiddenAt());
    if (name && date) return this.message('community.hidden.by', { name, date });
    if (name) return this.message('community.hidden.byName', { name });
    if (date) return this.message('community.hidden.byDate', { date });
    return '';
  });

  protected askRestore(): void {
    this.restoreOpen.set(true);
  }

  /** Hands the confirmed restore to the host, which runs it. */
  protected requestRestore(reason: string): void {
    this.restoreRequested.emit({
      targetType: this.targetType(),
      targetId: this.targetId(),
      reportId: this.reportId(),
      reason,
    });
  }

  /** Translates with the active language as the reactivity anchor of the computed. */
  private message(key: string, params?: Record<string, string>): string {
    this.i18n.lang();
    return this.i18n.t(key, params);
  }
}
