import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  input,
  TemplateRef,
  viewChild,
} from '@angular/core';

/**
 * One step of a `generic-wizard`. Its content is projected and only rendered while the step is
 * the active one, so inactive steps keep no focusable controls in the page. Projected components
 * are still instantiated eagerly by Angular (only their DOM is attached lazily), so keep heavy
 * work out of step constructors or wrap it in `@defer`.
 */
@Component({
  selector: 'generic-wizard-step',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: '<ng-template #content><ng-content /></ng-template>',
})
export class GenericWizardStep {
  /** Unique id of the step inside its wizard. */
  readonly id = input.required<string>();
  /** Visible title of the step. */
  readonly label = input.required<string>();
  /** Optional secondary line shown by the stepper in vertical orientation. */
  readonly description = input('');
  /** Whether the step is complete. In linear mode an invalid step blocks moving forward. */
  readonly valid = input(true, { transform: booleanAttribute });

  /** Template the wizard renders while this step is active. */
  readonly content = viewChild.required<TemplateRef<unknown>>('content');
}
