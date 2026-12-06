import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericStep, GenericStepper } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

/**
 * The three steps of the AI question generator: request, review and add to the bank. It shows
 * where the professor is in that flow. Nothing here navigates: the kit draws every step as a
 * button, so each one is locked to keep the steps out of the tab order and silent on click.
 *
 * TODO(ui-kit#347): drop the locks when GenericStepper ships a read-only mode.
 */
@Component({
  selector: 'app-generator-steps',
  imports: [GenericStepper, TPipe],
  template: `
    <div role="group" [attr.aria-label]="'theoretical.generator.steps.label' | t">
      <generic-stepper [steps]="steps()" [currentIndex]="current()" />
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GeneratorStepsComponent {
  private readonly i18n = inject(I18nPort);

  /** The step the professor is on: 0 requests, 1 reviews the draft, 2 adds it to the bank. */
  readonly current = input.required<0 | 1 | 2>();

  /** The labels of the steps, translated again when the language changes. */
  protected readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return [
      { id: 'request', label: this.i18n.t('theoretical.generator.steps.request'), locked: true },
      { id: 'review', label: this.i18n.t('theoretical.generator.steps.review'), locked: true },
      {
        id: 'addToBank',
        label: this.i18n.t('theoretical.generator.steps.addToBank'),
        locked: true,
      },
    ];
  });
}
