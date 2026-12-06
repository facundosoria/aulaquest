import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericCallout, GenericConfirmModal } from '@2026-p4-fe/ui';

import { SectionResponse } from '../../data-access/section.models';
import { TPipe } from '../../../../core/i18n';

/**
 * Confirmation modal for the logical removal (baja) of a section (US #2197 — T3).
 *
 * Clearly separated from the show/hide (visibility) action: this is a
 * destructive operation. It informs the number of affected activities and the
 * consequences before confirming. Cancelling performs no changes.
 *
 * It waits for the server: confirming keeps it open, and neither button works
 * while the removal is in flight; the host closes it when the request answers.
 */
@Component({
  selector: 'app-section-delete-confirm-modal',
  standalone: true,
  imports: [GenericCallout, GenericConfirmModal, TPipe],
  template: `
    <generic-confirm-modal
      destructive
      [open]="true"
      [closeOnConfirm]="false"
      [confirmDisabled]="submitting()"
      [cancelDisabled]="submitting()"
      [title]="'courses.sectionDelete.title' | t"
      [confirmLabel]="
        (submitting() ? 'courses.settings.deleting' : 'courses.sectionCard.menu.delete') | t
      "
      [cancelLabel]="'courses.common.cancel' | t"
      (confirmed)="confirmed.emit()"
      (cancelled)="cancelled.emit()"
    >
      <p class="section-name">{{ section().title }}</p>

      @if (error()) {
        <generic-callout tone="danger" [title]="'courses.sectionDelete.errorTitle' | t">
          <p>{{ error() }}</p>
        </generic-callout>
      }

      <p class="lead">
        {{ 'courses.sectionDelete.leadStart' | t }}
        <strong>{{ 'courses.sectionDelete.leadStrong' | t }}</strong>
        .
      </p>

      <ul class="consequences">
        <li>
          {{ 'courses.sectionDelete.affectsStart' | t }}
          <strong>{{ section().activeActivityCount }}</strong>
          {{ 'courses.sectionDelete.affectsEnd' | t }}
        </li>
        <li>{{ 'courses.sectionDelete.studentsLoseAccess' | t }}</li>
        <li>{{ 'courses.sectionDelete.dataKept' | t }}</li>
      </ul>
    </generic-confirm-modal>
  `,
  styles: `
    .section-name {
      margin: 0;
      font-weight: 600;
      color: var(--tpi-text);
    }

    .lead {
      margin: 0;
    }

    .consequences {
      margin: 0;
      padding-left: 1.1rem;
      display: grid;
      gap: 0.35rem;
      color: var(--tpi-text);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionDeleteConfirmModalComponent {
  readonly section = input.required<SectionResponse>();
  readonly submitting = input(false);
  readonly error = input('');

  readonly confirmed = output<void>();
  readonly cancelled = output<void>();
}
