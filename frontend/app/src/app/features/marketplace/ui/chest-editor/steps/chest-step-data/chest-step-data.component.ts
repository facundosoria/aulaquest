import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericCallout,
  GenericCard,
  GenericInput,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSwitch,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { CodeFieldDirective } from '../../../../../../core/ui/code-field/code-field.directive';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { ApiFieldErrors } from '../../../../data-access/catalog-manage.service';
import {
  ChestDataStepErrors,
  ChestEditorFormValue,
  validateChestDataStep,
} from '../../../../data-access/chest-editor-form';
import { DIGIT_CHAR, MARKET_FIELD_LENGTH } from '../../../../data-access/market-input-limits';
import {
  CHEST_ICON_KINDS,
  CHEST_ICON_NAME_KEYS,
  chestVariantForShape,
  pickableChestVariants,
} from '../../../../data-access/chest-icon';
import { type ItemIconColor } from '../../../../data-access/item-icon';
import { ItemIconPickerComponent } from '../../../item-icon-picker/item-icon-picker.component';
import { CHEST_EDITOR_HELP_TOPICS } from '../../chest-editor-help';

/**
 * Step 1 (Datos) of the chest editor wizard.
 * Captures name, coin price, icon, description, show-probabilities toggle,
 * and per-student purchase limit with period radios.
 */
@Component({
  selector: 'app-chest-step-data',
  standalone: true,
  imports: [
    CodeFieldDirective,
    GenericCallout,
    GenericCard,
    GenericInput,
    GenericRadioGroup,
    GenericSwitch,
    GenericTextarea,
    HelpHintComponent,
    ItemIconPickerComponent,
    TPipe,
  ],
  templateUrl: './chest-step-data.component.html',
  styleUrl: './chest-step-data.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestStepDataComponent {
  private readonly i18n = inject(I18nPort);
  protected readonly helpTopics = CHEST_EDITOR_HELP_TOPICS;
  protected readonly fieldLength = MARKET_FIELD_LENGTH;
  protected readonly digitChar = DIGIT_CHAR;
  protected readonly iconKinds = CHEST_ICON_KINDS;
  protected readonly iconNameKeys = CHEST_ICON_NAME_KEYS;

  readonly form = input.required<ChestEditorFormValue>();
  readonly isFrozen = input(false);
  readonly touched = input(false);
  readonly serverErrors = input<ApiFieldErrors>({});

  readonly formChange = output<ChestEditorFormValue>();

  private readonly localTouched = signal<Partial<Record<keyof ChestDataStepErrors, boolean>>>({});

  protected readonly iconVariants = computed(() => pickableChestVariants(this.form().iconShape));

  readonly periodOptions = computed<GenericRadioOption[]>(() => [
    {
      value: 'DAY',
      label: this.i18n.t('marketplace.chests.editor.data.periods.DAY'),
    },
    {
      value: 'WEEK',
      label: this.i18n.t('marketplace.chests.editor.data.periods.WEEK'),
    },
    {
      value: 'COHORT',
      label: this.i18n.t('marketplace.chests.editor.data.periods.COHORT'),
    },
  ]);

  protected readonly errors = computed<ChestDataStepErrors>(() =>
    validateChestDataStep(this.form(), this.i18n),
  );

  showError(field: keyof ChestDataStepErrors): boolean {
    if (this.serverErrors()[field]) {
      return true;
    }
    if (this.touched() || this.localTouched()[field]) {
      return Boolean(this.errors()[field]);
    }
    return false;
  }

  errorOf(field: keyof ChestDataStepErrors): string {
    return this.serverErrors()[field] ?? this.errors()[field] ?? '';
  }

  onNameChange(name: string): void {
    this.markLocalTouched('name');
    this.formChange.emit({
      ...this.form(),
      name,
    });
  }

  onPriceChange(coinPrice: string): void {
    this.markLocalTouched('coinPrice');
    this.formChange.emit({
      ...this.form(),
      coinPrice,
    });
  }

  onIconShapeChange(iconShape: number): void {
    this.formChange.emit({
      ...this.form(),
      iconShape,
      iconVariant: chestVariantForShape(iconShape, this.form().iconVariant),
    });
  }

  onIconVariantChange(iconVariant: ItemIconColor): void {
    this.formChange.emit({
      ...this.form(),
      iconVariant,
    });
  }

  onDescriptionChange(description: string): void {
    this.markLocalTouched('description');
    this.formChange.emit({
      ...this.form(),
      description,
    });
  }

  onShowProbabilitiesChange(showProbabilities: boolean): void {
    this.formChange.emit({
      ...this.form(),
      showProbabilities,
    });
  }

  onLimitEnabledChange(limitEnabled: boolean): void {
    this.markLocalTouched('limitMax');
    this.formChange.emit({
      ...this.form(),
      limitEnabled,
    });
  }

  onLimitMaxChange(limitMax: string): void {
    this.markLocalTouched('limitMax');
    this.formChange.emit({
      ...this.form(),
      limitMax,
    });
  }

  onPeriodChange(value: string | undefined): void {
    if (value === 'DAY' || value === 'WEEK' || value === 'COHORT') {
      this.formChange.emit({
        ...this.form(),
        limitPeriod: value,
      });
    }
  }

  markLocalTouched(field: keyof ChestDataStepErrors): void {
    this.localTouched.update(curr => ({ ...curr, [field]: true }));
  }
}
