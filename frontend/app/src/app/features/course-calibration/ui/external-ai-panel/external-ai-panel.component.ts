import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCodeBlock,
  GenericSkeleton,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { AUTHORING_LIMITS } from '../../data-access/rubric-authoring.models';

/** The result of checking what was pasted: valid, or the problems in words. */
export type PasteCheck = { valid: true } | { valid: false; problems: string[] } | null;

/**
 * "Con IA externa": copy a text into the AI the teacher uses and paste its answer back. Nothing is
 * saved nor any platform AI spent until the calibration starts.
 */
@Component({
  selector: 'app-external-ai-panel',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCodeBlock,
    GenericSkeleton,
    GenericTextarea,
    TPipe,
  ],
  templateUrl: './external-ai-panel.component.html',
  styleUrl: './external-ai-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExternalAiPanelComponent {
  private readonly i18n = inject(I18nPort);

  /** The text to copy; null while it loads. */
  readonly copyText = input<string | null>(null);
  readonly loadError = input('');
  readonly pasted = input('');
  readonly checking = input(false);
  readonly check = input<PasteCheck>(null);
  readonly pastedChange = output<string>();
  readonly validate = output<void>();
  readonly review = output<void>();
  readonly retry = output<void>();

  protected readonly max = AUTHORING_LIMITS.pastedMax;
  protected readonly shownProblems = 8;
  protected readonly length = computed(() =>
    new Intl.NumberFormat(this.i18n.locale()).format(this.pasted().length),
  );
  protected readonly maxText = computed(() =>
    new Intl.NumberFormat(this.i18n.locale()).format(this.max),
  );
  protected readonly problems = computed(() => {
    const check = this.check();
    return check && !check.valid ? check.problems : [];
  });
}
