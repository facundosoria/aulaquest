import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { ResourceWizardState, WizardStep } from './resource-wizard.state';

/** One step of the strip: its number and the key of its name. */
export interface WizardStepItem {
  readonly number: WizardStep;
  readonly key: string;
}

/**
 * The steps of the resource wizard, as a strip: the one on screen, the ones done and the ones still
 * out of reach. It is drawn by the wizard itself or, on a page, beside the page's title.
 */
@Component({
  selector: 'app-resource-wizard-steps',
  imports: [GenericButtonStyle, TPipe],
  templateUrl: './resource-wizard-steps.component.html',
  styleUrl: './resource-wizard-steps.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ResourceWizardStepsComponent {
  readonly steps = input.required<readonly WizardStepItem[]>();
  readonly state = input.required<ResourceWizardState>();
  readonly busy = input(false);
  /**
   * Editing a resource opens every step at once, so reaching a step says nothing about it: a step
   * is done only when it is behind the one on screen. Adding one marks the steps already visited.
   */
  readonly editing = input(false);

  /** The teacher picked a step that is within reach. */
  readonly stepSelected = output<WizardStep>();
}
