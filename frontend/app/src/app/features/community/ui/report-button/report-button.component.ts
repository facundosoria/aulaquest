import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  booleanAttribute,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericIcon, GenericIconButton, GenericTooltip } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import type { ReportTargetType } from '../../data-access/community.models';
import { REPORT_DUPLICATE_KEY, describeCommunityFailure } from '../../data-access/community.errors';
import { CommunityService } from '../../data-access/community.service';
import { type ReportDraft, ReportModalComponent } from '../report-modal/report-modal.component';

/**
 * Report action the thread plugs next to the actions of a question, an answer or a
 * comment: the icon button, the dialog and the request, in one drop-in piece. The host
 * only states what is being reported.
 */
@Component({
  selector: 'app-community-report-button',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, GenericIconButton, GenericTooltip, ReportModalComponent, TPipe],
  template: `
    @if (!hideTrigger()) {
      <generic-tooltip #reportTip [text]="'community.report.action' | t" position="top">
        <button
          genericIconButton
          type="button"
          size="sm"
          [attr.aria-label]="'community.report.action' | t"
          [attr.aria-describedby]="reportTip.visible() ? reportTip.tooltipId : null"
          (click)="openDialog()"
        >
          <generic-icon name="alert" [size]="18" />
        </button>
      </generic-tooltip>
    }

    <app-community-report-modal
      [open]="open()"
      (openChange)="onOpenChange($event)"
      [kind]="targetType()"
      [author]="author()"
      [submitting]="submitting()"
      [duplicate]="duplicate()"
      [errorKey]="errorKey()"
      (submitted)="submit($event)"
    />
  `,
  styleUrl: './report-button.component.css',
})
export class ReportButtonComponent {
  private readonly community = inject(CommunityService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  /** Cohort the reported content belongs to. */
  readonly cohortId = input.required<string>();

  /** Kind of the reported content. */
  readonly targetType = input.required<ReportTargetType>();

  /** Identifier of the reported content. */
  readonly targetId = input.required<string>();

  /** Author of the reported content, when the host knows it. */
  readonly author = input<string | null>(null);

  /**
   * Whether the icon button is left out: the host then opens the dialog from its own control
   * (a menu item) through `openDialog()`.
   */
  readonly hideTrigger = input(false, { transform: booleanAttribute });

  /** Emitted once the backend accepted the report. */
  readonly reported = output<void>();

  /** Emitted when the dialog closes, however it closed, so a host can place the focus. */
  readonly dialogClosed = output<void>();

  protected readonly open = signal(false);
  protected readonly submitting = signal(false);
  protected readonly duplicate = signal(false);
  protected readonly errorKey = signal<string | null>(null);

  /** Toast left behind by a report, dismissed when the host screen goes away. */
  private toastId: string | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      if (this.toastId) this.toast.dismiss(this.toastId);
    });
  }

  /** Opens the report dialog; the host calls it when it hides the icon button. */
  openDialog(): void {
    this.clearFailure();
    this.open.set(true);
  }

  protected onOpenChange(open: boolean): void {
    this.open.set(open);
    if (!open) {
      this.clearFailure();
      this.dialogClosed.emit();
    }
  }

  /** Files the report and keeps the dialog open when the backend refuses it. */
  protected submit(draft: ReportDraft): void {
    // A double click lands before the disabled button is rendered: one report, one request.
    if (this.submitting()) return;
    this.submitting.set(true);
    this.errorKey.set(null);
    this.community
      .createReport(this.cohortId(), {
        targetType: this.targetType(),
        targetId: this.targetId(),
        reason: draft.reason,
        description: draft.description,
      })
      .subscribe({
        next: () => {
          this.submitting.set(false);
          this.open.set(false);
          this.dialogClosed.emit();
          this.toastId = this.toast.success(this.i18n.t('community.report.success'));
          this.reported.emit();
        },
        error: (error: unknown) => {
          this.submitting.set(false);
          const key = describeCommunityFailure(error, 'report');
          const alreadyReported = key === REPORT_DUPLICATE_KEY;
          this.duplicate.set(alreadyReported);
          this.errorKey.set(alreadyReported ? null : key);
        },
      });
  }

  private clearFailure(): void {
    this.duplicate.set(false);
    this.errorKey.set(null);
  }
}
