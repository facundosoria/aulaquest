import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericModal,
  GenericText,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';

/** The bounds the review-mark contract puts on a rationale. */
export const QUICK_MARK_MIN_LENGTH = 20;
export const QUICK_MARK_MAX_LENGTH = 2000;

/**
 * "Agregar marca" from the trail: one teacher observation about the inspected fact, written
 * without leaving the evidence. It only asks for the text; the container stores the mark.
 */
@Component({
  selector: 'app-evidence-quick-mark-modal',
  imports: [
    GenericButton,
    GenericCallout,
    GenericModal,
    GenericText,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <generic-modal
      size="sm"
      [open]="open()"
      [dismissable]="!saving()"
      [title]="'evidencePanel.review.quickMark.title' | t"
      [subtitle]="context()"
      [closeLabel]="'common.actions.close' | t"
      (closed)="cancel()"
    >
      <form
        class="quick-mark"
        [attr.aria-label]="'evidencePanel.review.quickMark.title' | t"
        (submit)="submit(); $event.preventDefault()"
      >
        <generic-textarea
          [label]="'evidencePanel.review.quickMark.label' | t"
          [placeholder]="'evidencePanel.review.quickMark.placeholder' | t"
          [hint]="'evidencePanel.review.quickMark.hint' | t"
          [rows]="5"
          [maxLength]="maxLength"
          [showCount]="true"
          [required]="true"
          [disabled]="saving()"
          [error]="error()"
          [(value)]="rationale"
        />
        <p class="quick-mark-scope">{{ 'evidencePanel.review.quickMark.scope' | t }}</p>
        @if (failed()) {
          <generic-callout
            tone="danger"
            density="compact"
            [title]="'evidencePanel.review.quickMark.failedTitle' | t"
          >
            <generic-text [muted]="false">
              {{ 'evidencePanel.review.quickMark.failedDetail' | t }}
            </generic-text>
          </generic-callout>
        }
      </form>
      <div class="quick-mark-actions" footer>
        <generic-button variant="ghost" size="sm" [disabled]="saving()" (click)="cancel()">
          {{ 'common.actions.cancel' | t }}
        </generic-button>
        <generic-button variant="primary" size="sm" [disabled]="saving()" (click)="submit()">
          {{ (saving() ? 'common.actions.saving' : 'evidencePanel.review.quickMark.save') | t }}
        </generic-button>
      </div>
    </generic-modal>
  `,
  styleUrl: './evidence-quick-mark-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceQuickMarkModalComponent {
  private readonly i18n = inject(I18nPort);
  /** Whether the dialog is shown. */
  readonly open = input(false);
  /** The fact being marked, as the professor reads it: what it is and when. */
  readonly context = input('');
  /** Whether the container is storing the mark. */
  readonly saving = input(false);
  /** Whether the last attempt to store it failed; the text stays so it can be sent again. */
  readonly failed = input(false);
  /** What was written for this fact before the dialog was closed without saving. */
  readonly draft = input('');
  /** Emitted with the trimmed observation once it is long enough. */
  readonly saved = output<string>();
  /**
   * Emitted when the professor leaves without saving, with what was written, so the container can
   * give it back when the same fact is marked again.
   */
  readonly closed = output<string>();

  readonly maxLength = QUICK_MARK_MAX_LENGTH;
  /** A new fact starts from what was written for it before, or blank. */
  readonly rationale = linkedSignal({
    source: () => [this.context(), this.draft()] as const,
    computation: ([, draft]) => draft,
  });
  private readonly attempted = linkedSignal(() => {
    this.context();
    return false;
  });
  private readonly tooShort = computed(
    () => this.rationale().trim().length < QUICK_MARK_MIN_LENGTH,
  );
  /** Shown once the professor tried to save, then kept live while they type. */
  readonly error = computed(() => {
    this.i18n.lang();
    return this.attempted() && this.tooShort()
      ? this.i18n.t('evidencePanel.review.quickMark.tooShort', { min: QUICK_MARK_MIN_LENGTH })
      : '';
  });

  submit(): void {
    if (this.saving()) return;
    this.attempted.set(true);
    if (this.tooShort()) return;
    this.saved.emit(this.rationale().trim());
  }

  cancel(): void {
    if (this.saving()) return;
    this.closed.emit(this.rationale());
  }
}
