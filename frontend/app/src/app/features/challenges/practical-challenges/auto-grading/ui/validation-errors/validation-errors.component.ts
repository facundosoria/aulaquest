import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { ServerFieldError } from '../../data-access/validation/grading-validation.models';
import { serverErrorKey, serverErrorParams } from '../../data-access/validation/server-error-text';

/**
 * Presentational list of Sandbox validation errors (HU-8.3-T9). Each text comes from the
 * `grading.errors.<RULE>` key with the error params, never from the server `detail`. Used under the
 * totals counters, at card level, under section 1 and as the general list above the tests.
 */
@Component({
  selector: 'app-validation-errors',
  standalone: true,
  imports: [TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './validation-errors.component.html',
  styleUrl: './validation-errors.component.css',
})
export class ValidationErrorsComponent {
  readonly errors = input<readonly ServerFieldError[]>([]);
  /** Shows the path the Sandbox reported before each text, for errors without their own control. */
  readonly showField = input(false);

  protected readonly key = serverErrorKey;
  protected readonly params = serverErrorParams;
}
