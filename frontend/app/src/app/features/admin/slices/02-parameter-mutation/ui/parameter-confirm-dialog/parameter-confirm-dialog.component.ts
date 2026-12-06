import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  inject,
  Injector,
  input,
  output,
  viewChild,
} from '@angular/core';

import { GenericButton, GenericCallout } from '@2026-p4-fe/ui';

/** Gives each question its own id, so a screen reader can read its message as the description. */
let nextBodyId = 0;

/**
 * Question shown inside the parameter edit panel, above its buttons, while the form is locked.
 * The admin must accept or go back before anything else happens. It is inline on purpose: a
 * full-screen modal pulled the admin out of the panel they were editing.
 *
 * The safe option (go back) takes the focus when the question appears, so pressing Enter by
 * mistake does not discard anything. The message is projected by the parent. On a short screen
 * the question scrolls by itself instead of pushing the buttons out of the panel.
 */
@Component({
  selector: 'app-parameter-confirm-dialog',
  standalone: true,
  imports: [GenericButton, GenericCallout],
  template: `
    <section
      class="inline-confirm"
      role="alertdialog"
      [attr.aria-label]="title()"
      [attr.aria-describedby]="bodyId"
    >
      <generic-callout tone="warning" [title]="title()">
        <div class="inline-confirm-body" [id]="bodyId">
          <ng-content />
        </div>
        <div class="actions">
          <generic-button #safeAction type="button" variant="ghost" (click)="cancelled.emit()">
            {{ cancelLabel() }}
          </generic-button>
          <generic-button type="button" [variant]="confirmVariant()" (click)="confirmed.emit()">
            {{ confirmLabel() }}
          </generic-button>
        </div>
      </generic-callout>
    </section>
  `,
  styleUrl: './parameter-confirm-dialog.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ParameterConfirmDialogComponent {
  /** Question or situation the dialog is about. */
  readonly title = input.required<string>();

  /** Label of the button that goes ahead with the action. */
  readonly confirmLabel = input.required<string>();

  /** Label of the safe button that goes back to editing. */
  readonly cancelLabel = input.required<string>();

  /** Look of the confirm button: `danger` when it throws something away. */
  readonly confirmVariant = input<'danger' | 'primary'>('primary');

  /** Emitted when the admin accepts and wants to go ahead. */
  readonly confirmed = output<void>();

  /** Emitted when the admin goes back to editing. */
  readonly cancelled = output<void>();

  /** Id of the message, referenced by `aria-describedby`. */
  protected readonly bodyId = `parameter-confirm-body-${nextBodyId++}`;

  private readonly safeAction = viewChild.required<GenericButton, ElementRef<HTMLElement>>(
    'safeAction',
    { read: ElementRef },
  );
  private readonly injector = inject(Injector);

  constructor() {
    afterNextRender(
      () => this.safeAction().nativeElement.querySelector<HTMLButtonElement>('button')?.focus(),
      { injector: this.injector },
    );
  }
}
