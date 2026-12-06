import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericDisclosure,
  GenericOptionCards,
  GenericSearchField,
  GenericSwitch,
  GenericDataList,
  GenericDrawer,
  GenericInput,
  GenericSelect,
  GenericSpinner,
  GenericStepper,
  GenericTextarea,
  GenericTitle,
  type GenericOptionCard,
  type GenericSelectOption,
  type GenericStep,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../../core/i18n';

import {
  OWNER_MICROSERVICE_KEYS,
  VALUE_TYPE_KEYS,
  type ParameterCapability,
  type ParameterClassification,
  type ParameterDefinitionRequest,
  type ParameterRejection,
  allowsOrganizationScope,
} from '../../data-access/parameter-definition-creation.models';
import { parseCatalogDefaultValue } from '../../data-access/catalog-default-value';
import { foldText } from '../../../../../../core/utils/fold-text';

function stringifyDefaultValue(value: unknown): string {
  if (typeof value === 'string') return value;
  if (typeof value === 'number' || typeof value === 'boolean') return String(value);
  if (typeof value === 'object' && value !== null) return JSON.stringify(value, null, 2);
  return '';
}

/** Catalog-driven creation: only the initial value can be changed by the person. */
@Component({
  selector: 'app-parameter-create-drawer',
  imports: [
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericDisclosure,
    GenericOptionCards,
    GenericSearchField,
    GenericSwitch,
    GenericDataList,
    GenericDrawer,
    GenericInput,
    GenericSelect,
    GenericSpinner,
    GenericStepper,
    GenericTextarea,
    GenericTitle,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './parameter-create-drawer.component.html',
  styleUrl: './parameter-create-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ParameterCreateDrawerComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly open = input.required<boolean>();
  readonly defaultClassification = input<ParameterClassification>('COURSE');
  readonly organizationMode = input<boolean>(false);
  readonly submitting = input(false);
  readonly requestError = input<string | null>(null);
  /** Keys already registered: they stay visible but cannot be picked again (the API answers 409). */
  readonly existingKeys = input<readonly string[]>([]);
  readonly ownerMicroservice = model('T12_BACKOFFICE');
  readonly capabilities = input<readonly ParameterCapability[]>([]);
  readonly catalogVersion = input<number | null>(null);
  readonly rejectedCapabilities = input<readonly ParameterRejection[]>([]);
  readonly capabilitiesLoading = input(false);
  readonly capabilitiesFailed = input(false);
  readonly created = output<ParameterDefinitionRequest>();
  readonly cancelled = output<void>();
  readonly retryCapabilities = output<void>();

  readonly currentStep = signal(0);
  readonly selectedCapabilityKey = signal('');
  readonly catalogSearch = signal('');
  readonly confirmationOpen = signal(false);
  readonly defaultValue = signal('');
  readonly catalogBooleanValue = signal(false);
  readonly touched = signal(false);
  private readonly pendingConfirmation = signal<{ key: string; owner: string } | null>(null);
  /** The last request error is stale once the person changes the selection or the value. */
  private readonly errorDismissed = signal(false);
  readonly visibleRequestError = computed(() =>
    this.errorDismissed() ? null : this.requestError(),
  );
  private readonly existingKeySet = computed(() => new Set(this.existingKeys()));

  readonly catalogAvailable = computed(
    () =>
      !!this.ownerMicroservice() &&
      this.catalogVersion() !== null &&
      !this.capabilitiesLoading() &&
      !this.capabilitiesFailed(),
  );
  readonly catalogCandidates = computed(() =>
    this.capabilities().filter(
      capability =>
        capability.status === 'OFFERED' &&
        capability.parameter_type === this.defaultClassification(),
    ),
  );
  readonly offeredCapabilities = computed(() =>
    this.catalogCandidates().filter(
      capability =>
        (!this.organizationMode() || allowsOrganizationScope(capability)) &&
        this.isSupportedValueType(capability.value_type),
    ),
  );
  readonly platformOnlyCapabilities = computed(() =>
    this.organizationMode()
      ? this.catalogCandidates().filter(
          capability =>
            !allowsOrganizationScope(capability) &&
            this.isSupportedValueType(capability.value_type),
        )
      : [],
  );
  readonly unsupportedCapabilitiesCount = computed(
    () =>
      this.catalogCandidates().filter(
        capability =>
          (!this.organizationMode() || allowsOrganizationScope(capability)) &&
          !this.isSupportedValueType(capability.value_type),
      ).length,
  );
  readonly selectedCapability = computed(() =>
    this.offeredCapabilities().find(cap => cap.param_key === this.selectedCapabilityKey()),
  );
  readonly visibleCapabilityOptions = computed<GenericOptionCard[]>(() => {
    this.i18n.lang();
    const terms = foldText(this.catalogSearch()).trim().split(/\s+/).filter(Boolean);
    return this.offeredCapabilities()
      .filter(cap =>
        terms.every(term => foldText(`${cap.name} ${cap.description ?? ''}`).includes(term)),
      )
      .map(cap => ({
        value: cap.param_key,
        title: cap.name,
        description: cap.description,
        disabled:
          this.submitting() || !this.catalogAvailable() || this.existingKeySet().has(cap.param_key),
        tag: this.existingKeySet().has(cap.param_key)
          ? this.i18n.t('admin.backoffice.parameters.create.alreadyCreatedTag')
          : cap.readiness === 'PLANNED'
            ? this.i18n.t('admin.backoffice.parameters.create.plannedSuffix')
            : undefined,
      }));
  });
  readonly selectedCapabilityHiddenBySearch = computed(
    () =>
      !!this.selectedCapability() &&
      !this.visibleCapabilityOptions().some(
        option => option.value === this.selectedCapabilityKey(),
      ),
  );
  readonly hasCatalogSearch = computed(() => this.catalogSearch().trim().length > 0);
  readonly ownerMicroserviceOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return OWNER_MICROSERVICE_KEYS.map(option => ({
      value: option.value,
      label: this.i18n.t(option.labelKey),
    }));
  });
  readonly valueType = computed(() => this.selectedCapability()?.value_type);
  readonly catalogAllowsBlank = computed(
    () => this.selectedCapability()?.validation_rules?.['allow_blank'] === true,
  );
  readonly catalogParsedDefault = computed(() => {
    const capability = this.selectedCapability();
    return capability
      ? parseCatalogDefaultValue(
          capability.value_type,
          this.defaultValue(),
          this.catalogBooleanValue(),
          capability.validation_rules,
        )
      : { value: undefined, errorKey: 'courses.parameters.dynamicValue.errors.required' };
  });
  readonly catalogDefaultError = computed(() => {
    const key = this.catalogParsedDefault().errorKey;
    return key ? this.i18n.t(key) : '';
  });
  readonly isJsonStructureType = computed(
    () => this.valueType() === 'OBJECT' || this.valueType() === 'ARRAY',
  );
  readonly defaultValueInputType = computed(() =>
    this.valueType() === 'INTEGER' || this.valueType() === 'DECIMAL' ? 'number' : 'text',
  );
  readonly defaultValueHint = computed(() => {
    const keys = {
      INTEGER: 'defaultValueIntegerHint',
      DECIMAL: 'defaultValueDecimalHint',
      STRING: 'defaultValueStringHint',
      ARRAY: 'defaultValueArrayHint',
      OBJECT: 'defaultValueObjectHint',
      BOOLEAN: 'defaultValueBooleanHint',
    };
    const type = this.valueType();
    const hintKey = type && this.isSupportedValueType(type) ? keys[type] : 'defaultValueHint';
    const hint = this.i18n.t(`admin.backoffice.parameters.create.${hintKey}`);
    const rules = this.selectedCapability()?.validation_rules;
    return rules && Object.keys(rules).length > 0
      ? `${hint} ${this.formatCapabilityRules(rules)}`
      : hint;
  });
  readonly capabilityDetails = computed(() => {
    this.i18n.lang();
    const capability = this.selectedCapability();
    if (!capability) return [];
    const type = VALUE_TYPE_KEYS.find(option => option.value === capability.value_type);
    return [
      {
        label: this.i18n.t('admin.backoffice.parameters.create.nameLabel'),
        value: capability.name,
      },
      {
        label: this.i18n.t('admin.backoffice.parameters.create.valueTypeLabel'),
        value: type
          ? this.i18n.t(type.labelKey)
          : this.i18n.t('admin.backoffice.parameters.create.unknownValueTypeLabel'),
      },
      {
        label: this.i18n.t('admin.backoffice.parameters.create.rulesTitle'),
        value: this.formatCapabilityRules(capability.validation_rules),
        wide: true,
      },
    ];
  });
  readonly isStep0Valid = computed(() => this.catalogAvailable() && !!this.selectedCapability());
  readonly isValid = computed(() => this.isStep0Valid() && !this.catalogDefaultError());
  readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return [
      {
        id: 'source',
        label: this.i18n.t('admin.backoffice.parameters.create.sourceStepTitle'),
        locked: false,
      },
      {
        id: 'configure',
        label: this.i18n.t('admin.backoffice.parameters.create.configureStepTitle'),
        locked: !this.isStep0Valid(),
      },
    ];
  });

  constructor() {
    effect(() => {
      if (this.open()) untracked(() => this.resetForm());
      else {
        this.confirmationOpen.set(false);
        this.pendingConfirmation.set(null);
      }
    });
    // A new error from the host is shown; any later edit of the selection or value hides it.
    effect(() => {
      this.requestError();
      untracked(() => this.errorDismissed.set(false));
    });
  }

  onDefaultValueChange(value: string): void {
    this.defaultValue.set(value);
    this.errorDismissed.set(true);
  }

  onBooleanValueChange(value: boolean): void {
    this.catalogBooleanValue.set(value);
    this.errorDismissed.set(true);
  }

  onOwnerMicroserviceChange(owner: string): void {
    if (this.submitting() || owner === this.ownerMicroservice()) return;
    this.ownerMicroservice.set(owner);
    this.selectedCapabilityKey.set('');
    this.catalogSearch.set('');
    this.defaultValue.set('');
    this.catalogBooleanValue.set(false);
    this.confirmationOpen.set(false);
    this.pendingConfirmation.set(null);
    this.touched.set(false);
  }

  onCapabilityChange(key: string): void {
    if (this.submitting() || !this.catalogAvailable()) return;
    const capability = this.offeredCapabilities().find(cap => cap.param_key === key);
    if (!capability) {
      this.selectedCapabilityKey.set('');
      this.cancelConfirmation();
      return;
    }
    if (this.selectedCapabilityKey() === key || this.existingKeySet().has(key)) return;
    this.selectedCapabilityKey.set(key);
    this.errorDismissed.set(true);
    this.defaultValue.set(stringifyDefaultValue(capability.default_value));
    this.catalogBooleanValue.set(capability.default_value === true);
    this.confirmationOpen.set(false);
    this.pendingConfirmation.set(null);
    this.touched.set(false);
  }

  onStepClick(event: { step: GenericStep; index: number }): void {
    if (!event.step.locked) this.goToStep(event.index);
  }
  goToStep(index: number): void {
    if (this.submitting() || index < 0 || index > 1) return;
    if (index === 1 && !this.isStep0Valid()) {
      this.touched.set(true);
      return;
    }
    this.currentStep.set(index);
  }
  nextStep(): void {
    this.goToStep(1);
  }
  previousStep(): void {
    this.goToStep(0);
  }
  onFormSubmit(): void {
    if (this.currentStep() === 0) this.nextStep();
    else this.onSubmit();
  }
  onSubmit(): void {
    if (!this.validateSubmission()) return;
    const capability = this.selectedCapability();
    if (!capability) return;
    if (capability.parameter_type === 'SYSTEM') {
      this.pendingConfirmation.set({ key: capability.param_key, owner: this.ownerMicroservice() });
      this.confirmationOpen.set(true);
      return;
    }
    this.emitCreation();
  }
  cancelConfirmation(): void {
    this.confirmationOpen.set(false);
    this.pendingConfirmation.set(null);
  }
  confirmCreation(): void {
    const pending = this.pendingConfirmation();
    this.pendingConfirmation.set(null);
    this.confirmationOpen.set(false);
    if (
      pending?.key !== this.selectedCapabilityKey() ||
      pending?.owner !== this.ownerMicroservice()
    )
      return;
    this.emitCreation();
  }
  private validateSubmission(): boolean {
    if (this.submitting() || !this.open()) return false;
    this.touched.set(true);
    if (this.isValid()) return true;
    this.currentStep.set(this.isStep0Valid() ? 1 : 0);
    this.focusFirstInvalid();
    return false;
  }
  private emitCreation(): void {
    if (!this.validateSubmission()) return;
    const capability = this.selectedCapability();
    if (!capability) return;
    this.created.emit({
      param_key: capability.param_key,
      name: capability.name,
      description: capability.description,
      owner_microservice: this.ownerMicroservice(),
      parameter_type: capability.parameter_type,
      value_type: capability.value_type,
      default_value: this.catalogParsedDefault().value,
      validation_rules: capability.validation_rules ?? null,
    });
  }
  onCancel(): void {
    if (this.submitting()) return;
    this.resetForm();
    this.cancelled.emit();
  }
  private resetForm(): void {
    this.currentStep.set(0);
    this.selectedCapabilityKey.set('');
    this.ownerMicroservice.set('T12_BACKOFFICE');
    this.catalogSearch.set('');
    this.defaultValue.set('');
    this.catalogBooleanValue.set(false);
    this.confirmationOpen.set(false);
    this.pendingConfirmation.set(null);
    this.touched.set(false);
  }
  protected formatCapabilityRules(rules: Record<string, unknown> | null | undefined): string {
    if (!rules || Object.keys(rules).length === 0) {
      return this.i18n.t('admin.backoffice.parameters.create.catalogNoRules');
    }
    const labels: Record<string, string> = {
      min: 'minLabel',
      max: 'maxLabel',
      min_length: 'minLengthLabel',
      max_length: 'maxLengthLabel',
      pattern: 'patternLabel',
      allow_blank: 'allowBlankLabel',
      min_items: 'minItemsLabel',
      max_items: 'maxItemsLabel',
      required_keys: 'catalogRequiredKeys',
      min_properties: 'catalogMinProperties',
      max_properties: 'catalogMaxProperties',
      value_min: 'catalogValueMin',
      value_max: 'catalogValueMax',
    };
    const parts: string[] = [];
    let additional = 0;
    for (const [key, value] of Object.entries(rules)) {
      const label = labels[key];
      if (!label) {
        additional += 1;
        continue;
      }
      const displayValue =
        typeof value === 'boolean'
          ? this.i18n.t(
              value
                ? 'admin.backoffice.parameters.create.catalogYes'
                : 'admin.backoffice.parameters.create.catalogNo',
            )
          : Array.isArray(value)
            ? value.join(', ')
            : String(value);
      parts.push(`${this.i18n.t(`admin.backoffice.parameters.create.${label}`)}: ${displayValue}`);
    }
    if (additional > 0) {
      parts.push(
        this.i18n.t('admin.backoffice.parameters.create.catalogAdditionalRules', {
          count: additional,
        }),
      );
    }
    return parts.join(' · ');
  }

  private isSupportedValueType(value: string): value is ParameterCapability['value_type'] {
    return VALUE_TYPE_KEYS.some(option => option.value === value);
  }

  private focusFirstInvalid(): void {
    setTimeout(() => {
      this.host.nativeElement
        .querySelector<HTMLElement>('.step-pane:not([hidden]) [aria-invalid="true"]')
        ?.focus();
    }, 0);
  }
}
