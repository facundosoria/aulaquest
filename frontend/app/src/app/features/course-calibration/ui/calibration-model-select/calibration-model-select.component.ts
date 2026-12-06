import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericSelect,
  GenericSelectOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { CalibrationModelOption } from '../../data-access/calibration-models';

/**
 * "Modelo para la calibración": the picker of the model (provider and model) the calibration is
 * launched with. It starts on the default one and says which that is, and it has no empty choice:
 * a model is required. When there is no model, or the list could not be read, it says so (with a
 * retry) and the screen keeps its start button disabled.
 */
@Component({
  selector: 'app-calibration-model-select',
  imports: [GenericButton, GenericButtonStyle, GenericCallout, GenericSelect, RouterLink, TPipe],
  templateUrl: './calibration-model-select.component.html',
  styleUrl: './calibration-model-select.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CalibrationModelSelectComponent {
  private readonly i18n = inject(I18nPort);

  readonly options = input.required<readonly CalibrationModelOption[]>();
  /** The model chosen; '' while there is none. */
  readonly value = input('');
  /** The model used when the choice is left alone. */
  readonly defaultId = input('');
  /** The server names a default model that is not listed: nothing is preselected. */
  readonly defaultMissing = input(false);
  /** Where the models are assigned ("Funciones"), to send the person there when none is set. */
  readonly manageLink = input<string[] | null>(null);
  /** The platform's picker (the admin) instead of a course's (the teacher). */
  readonly platform = input(false);
  readonly loading = input(false);
  /** The list of models could not be read. */
  readonly error = input(false);
  readonly disabled = input(false);
  readonly valueChange = output<string>();
  readonly retry = output<void>();

  /** The default model is marked "recomendado", so the person sees which one to leave alone. */
  protected readonly selectOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return this.options().map(item => ({
      value: item.id,
      label:
        item.id === this.defaultId()
          ? this.i18n.t('calibrationFlow.model.recommended', { name: item.label })
          : item.label,
    }));
  });

  protected readonly hint = computed(() => {
    this.i18n.lang();
    const standard = this.options().find(item => item.id === this.defaultId());
    return this.i18n.t(
      standard ? 'calibrationFlow.model.hintDefault' : 'calibrationFlow.model.hintPick',
      { name: standard?.label ?? '' },
    );
  });
}
