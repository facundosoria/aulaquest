import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericDisclosure } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import { buildParameterValueView } from '../../data-access/parameter-value-view';

/**
 * Shows the value of a global parameter the way an admin reads it: a single
 * value with its unit, a list of labelled values for object parameters, or a
 * folded JSON when the shape is not a flat object. Presentational: it only
 * receives the value and the parameter key.
 */
@Component({
  selector: 'app-parameter-value',
  imports: [GenericDisclosure],
  templateUrl: './parameter-value.component.html',
  styleUrl: './parameter-value.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ParameterValueComponent {
  /** Value as the backend sends it; `null` or `undefined` when there is none. */
  readonly value = input.required<unknown>();

  /** Key of the parameter, e.g. "PAR-01"; selects the labels and units to apply. */
  readonly parameterKey = input<string | null>(null);

  private readonly i18n = inject(I18nPort);

  readonly view = computed(() => {
    // Read the language so the labels, units and numbers are built again when it changes.
    this.i18n.lang();
    return buildParameterValueView(this.parameterKey(), this.value(), this.i18n);
  });
}
