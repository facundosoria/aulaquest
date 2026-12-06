import { computed, linkedSignal, Signal, WritableSignal } from '@angular/core';

import { I18nPort } from '../../../../../core/i18n';
import {
  entryLabelOf,
  ownValue,
  PARAMETER_VALUE_DISPLAY,
  ParameterValueDisplay,
  unitOf,
} from '../../01-parameters-catalog/data-access/parameter-value-labels';
import { orderKeys } from '../../01-parameters-catalog/data-access/parameter-value-view';
import {
  BASE_DIFFICULTIES,
  MAX_LEVEL_CURVE_COUNT,
  MIN_LEVEL_CURVE_COUNT,
  validateDynamicParameterValue,
  validateParameterValue,
} from './parameter-value.validator';

/** Parameters whose set of options the user can grow with the + button. */
const ADDABLE_OPTION_KEYS: ReadonlySet<string> = new Set(['PAR-01', 'PAR-02', 'PAR-09']);

/** Level curve: new options are the next levels, so their names are not typed. */
const LEVEL_CURVE_KEY = 'PAR-09';

/**
 * Why an entry cannot be deleted. The editor turns each reason into a sentence for the admin:
 * - `base-difficulty`: Desafíos looks the XP up by easy/medium/hard (low/medium/high for PAR-02).
 * - `first-level`: Roadmap needs level 1 to start at 0 XP, or it reads the curve as unavailable.
 */
export type DeleteBlockReason = 'base-difficulty' | 'first-level';

/** The parameter whose value is being edited: its key and the value in force. */
export interface ParameterValueSource {
  readonly key: string;
  readonly value: unknown;
  readonly name?: string;
  readonly isDynamic?: boolean;
  readonly valueType?: string;
  readonly value_type?: string;
  readonly constraints?: Record<string, unknown> | null;
}

/** An option the user is adding on top of the existing ones, before saving. */
export interface ExtraOption {
  readonly id: number;
  readonly name: string;
  readonly value: number | undefined;
}

/** An added option with the key it will be saved under and the label shown to the user. */
export interface ExtraRow extends ExtraOption {
  readonly key: string;
  readonly label: string;
}

/** A field of an object parameter, as the editor shows it. */
export interface ObjectField {
  readonly key: string;
  readonly label: string;
  readonly value: unknown;
}

/**
 * Editing state of one parameter value, with no DOM: the container that saves the value creates
 * it, and `ParameterValueEditorComponent` draws its controls. Keeping it apart lets the admin edit
 * form and the course parameters editor share the same rules.
 */
export interface ParameterValueDraft {
  /**
   * New value being edited, preloaded with the current one. A blank number field
   * is `undefined`, so it is reported as missing instead of being sent as `""`.
   */
  readonly draftValue: WritableSignal<unknown>;
  /** Options added with the + button; they start over with each parameter. */
  readonly extras: WritableSignal<ExtraOption[]>;
  /** The added options with their saved key and their label. */
  readonly extraRows: Signal<readonly ExtraRow[]>;
  /** Existing value plus the added options: what is validated and saved. */
  readonly finalValue: Signal<unknown>;
  readonly parameterDisplay: Signal<ParameterValueDisplay>;
  readonly unitLabel: Signal<string>;
  readonly prefixLabel: Signal<string>;
  readonly isDynamic: Signal<boolean>;
  readonly isPar15: Signal<boolean>;
  readonly parameterName: Signal<string>;
  readonly isNumericScalar: Signal<boolean>;
  readonly isStringScalar: Signal<boolean>;
  readonly isBooleanScalar: Signal<boolean>;
  readonly booleanScalarValue: Signal<boolean>;
  /** Dynamic ARRAY/OBJECT parameters are kept as JSON rather than guessed object fields. */
  readonly isJsonStructure: Signal<boolean>;
  readonly jsonValueText: WritableSignal<string>;
  readonly isObjectRecord: Signal<boolean>;
  readonly numericScalarValue: Signal<number | ''>;
  readonly stringScalarValue: Signal<string>;
  readonly canAddOptions: Signal<boolean>;
  /** The level curve names its new options itself ("Nivel 6", key `level_6`). */
  readonly hasFixedNames: Signal<boolean>;
  readonly isLevelCurve: Signal<boolean>;
  /** The entries are listed from the lowest value to the highest (difficulties, by their XP). */
  readonly sortsByValue: Signal<boolean>;
  readonly totalLevelsCount: Signal<number>;
  /** A course has at most 10 levels (RF-NIV-04): no level is added past the tenth. */
  readonly isAddLevelsDisabled: Signal<boolean>;
  /** False while the level curve is outside its allowed number of levels. */
  readonly hasValidLevelCount: Signal<boolean>;
  /** Fields of an object parameter, in the order of its label dictionary (jsonb reorders keys). */
  readonly objectFields: Signal<readonly ObjectField[]>;
  /** Problem of the value, shown once errors are on; empty when there is none. */
  readonly valueError: Signal<string>;
  /** Translation key for errors driven by a dynamic parameter's declared contract. */
  readonly valueErrorKey: Signal<string>;
  readonly hasValueError: Signal<boolean>;
  /** Problems of the added options: missing or repeated names, missing values. */
  readonly extrasError: Signal<string>;

  /** Label of an option, whether it was just added or was already saved. */
  labelOf(key: string): string;
  /** True when the saved entry can be deleted right now. */
  canDeleteField(key: string): boolean;
  /** True when the value of the entry cannot be edited (the first level, while it is at 0 XP). */
  isFixedField(key: string): boolean;
  /** Why the saved entry cannot be deleted; null when it can, or when the parameter has no delete. */
  deleteBlockReason(key: string): DeleteBlockReason | null;
  removeExistingField(key: string): void;
  addOption(): void;
  removeOption(id: number): void;
  setExtraName(id: number, name: string): void;
  setExtraValue(id: number, value: number | undefined): void;
  /** Replaces a scalar value (number, text or PAR-15 option). */
  setValue(value: unknown): void;
  setBooleanValue(value: boolean): void;
  setJsonValueText(value: string): void;
  setObjectField(key: string, value: number | undefined): void;
}

/**
 * Creates the editing state of a parameter value. It starts over each time `source` gives
 * another parameter, so a reused container never leaks the draft of the last one.
 *
 * @param source The parameter being edited.
 * @param showErrors Whether problems are reported yet (after the first save attempt).
 * @param i18n Translation port: the labels of the platform's options, the units and the
 *   messages follow the active language; the name of an option a user adds is kept as typed.
 */
export function createParameterValueDraft(
  source: Signal<ParameterValueSource>,
  showErrors: Signal<boolean>,
  i18n: I18nPort,
): ParameterValueDraft {
  const draftValue = linkedSignal<unknown>(() => source().value);
  const isDynamic = computed(() => source().isDynamic === true);
  const declaredValueType = computed(() => source().valueType ?? source().value_type ?? '');
  const parameterName = computed(() => {
    const name = source().name?.trim();
    return name === undefined || name === '' ? source().key : name;
  });
  const isJsonStructure = computed(() => {
    if (!isDynamic()) return false;
    const valueType = declaredValueType().toUpperCase();
    const value = source().value;
    return (
      ['ARRAY', 'OBJECT'].includes(valueType) ||
      (valueType === '' && (Array.isArray(value) || isRecord(value)))
    );
  });
  const jsonValueText = linkedSignal(() =>
    isJsonStructure() ? (JSON.stringify(source().value, null, 2) ?? '') : '',
  );
  const parsedJsonValue = computed(() => {
    try {
      return { valid: true, value: JSON.parse(jsonValueText()) as unknown };
    } catch {
      return { valid: false, value: undefined };
    }
  });
  const extras = linkedSignal<ParameterValueSource, ExtraOption[]>({
    source,
    computation: () => [],
  });
  let nextExtraId = 0;

  const isLevelCurve = computed(() => source().key === LEVEL_CURVE_KEY);
  const hasFixedNames = isLevelCurve;
  const canAddOptions = computed(
    () => ADDABLE_OPTION_KEYS.has(source().key) && isRecord(source().value),
  );

  const extraRows = computed<readonly ExtraRow[]>(() => {
    i18n.lang();
    const draft = draftValue();
    const existing = isRecord(draft) ? Object.keys(draft) : [];
    const lastLevel = Math.max(0, ...existing.map(levelNumber));
    return extras().map((extra, index) => {
      if (hasFixedNames()) {
        const level = lastLevel + index + 1;
        return {
          ...extra,
          key: `level_${level}`,
          label: i18n.t('admin.parameterValues.level', { n: level }),
        };
      }
      const name = extra.name.trim().replace(/\s+/g, ' ');
      return { ...extra, key: name.toLowerCase().replace(/ /g, '_'), label: name };
    });
  });

  const finalValue = computed(() => {
    if (isJsonStructure()) {
      return parsedJsonValue().value;
    }
    const draft = draftValue();
    if (!isRecord(draft) || extras().length === 0) {
      return draft;
    }
    return {
      ...draft,
      ...Object.fromEntries(extraRows().map(row => [row.key, row.value])),
    };
  });

  const parameterDisplay = computed<ParameterValueDisplay>(
    () => ownValue(PARAMETER_VALUE_DISPLAY, source().key) ?? {},
  );

  // The kind of control follows the type of the current value, not of the draft,
  // so clearing a field never swaps the control under the user's cursor.
  const isNumericScalar = computed(() => {
    if (!isDynamic()) return typeof source().value === 'number';
    const valueType = declaredValueType().toUpperCase();
    return (
      ['INTEGER', 'DECIMAL'].includes(valueType) ||
      (valueType === '' && typeof source().value === 'number')
    );
  });
  const isStringScalar = computed(() => {
    if (!isDynamic()) return typeof source().value === 'string';
    const valueType = declaredValueType().toUpperCase();
    return valueType === 'STRING' || (valueType === '' && typeof source().value === 'string');
  });
  const isBooleanScalar = computed(() => {
    if (!isDynamic()) return false;
    const valueType = declaredValueType().toUpperCase();
    return valueType === 'BOOLEAN' || (valueType === '' && typeof source().value === 'boolean');
  });
  const isObjectRecord = computed(() => isRecord(source().value));

  const totalLevelsCount = computed(() => {
    const draft = draftValue();
    const existingCount = isRecord(draft) ? Object.keys(draft).length : 0;
    return existingCount + extras().length;
  });
  const sortsByValue = computed(
    () => parameterDisplay().sortByValue === true && isRecord(source().value),
  );
  const isAddLevelsDisabled = computed(
    () => isLevelCurve() && totalLevelsCount() >= MAX_LEVEL_CURVE_COUNT,
  );
  const hasValidLevelCount = computed(
    () =>
      !isLevelCurve() ||
      (totalLevelsCount() >= MIN_LEVEL_CURVE_COUNT && totalLevelsCount() <= MAX_LEVEL_CURVE_COUNT),
  );

  const objectFields = computed<readonly ObjectField[]>(() => {
    const draft = draftValue();
    if (!isRecord(draft)) {
      return [];
    }
    i18n.lang();
    const display = parameterDisplay();
    let keys = Object.keys(draft);
    if (isLevelCurve()) {
      keys = [...keys].sort((a, b) => levelNumber(a) - levelNumber(b));
    } else {
      // The saved value orders the rows, not what is being typed, so a row never jumps away
      // from under the cursor; a new difficulty takes its place once it is saved.
      const saved = source().value;
      keys = orderKeys(keys, display, isRecord(saved) ? saved : undefined);
    }
    return keys.map(key => ({
      key,
      label: entryLabelOf(i18n, display, key),
      value: draft[key],
    }));
  });

  const extrasError = computed(() => {
    if (!showErrors()) return '';
    i18n.lang();
    const draft = draftValue();
    const display = parameterDisplay();
    const taken = new Set<string>();
    if (isRecord(draft)) {
      for (const key of Object.keys(draft)) {
        taken.add(key.toLowerCase());
        taken.add(entryLabelOf(i18n, display, key).toLowerCase());
      }
    }
    for (const row of extraRows()) {
      if (!row.key) return i18n.t('admin.parameterValues.errors.extraNameRequired');
      if (taken.has(row.key) || taken.has(row.label.toLowerCase())) {
        return i18n.t('admin.parameterValues.errors.extraDuplicate', { name: row.label });
      }
      taken.add(row.key);
      taken.add(row.label.toLowerCase());
      if (!isFiniteNumber(row.value)) {
        return i18n.t('admin.parameterValues.errors.extraValueRequired');
      }
    }
    return '';
  });

  const valueErrorKey = computed(() => {
    if (!showErrors() || !isDynamic()) return '';
    const valueType = declaredValueType().toUpperCase();
    if (isJsonStructure()) {
      if (jsonValueText().trim() === '') {
        return 'courses.parameters.dynamicValue.errors.required';
      }
      if (!parsedJsonValue().valid) {
        return 'courses.parameters.invalidJson';
      }
    }
    const value = finalValue();
    if (value === undefined || value === null || (value === '' && valueType !== 'STRING')) {
      return 'courses.parameters.dynamicValue.errors.required';
    }
    return validateDynamicParameterValue(valueType, value, source().constraints);
  });

  const valueError = computed(() => {
    if (!showErrors()) return '';
    if (isDynamic()) return '';
    i18n.lang();
    const draft = draftValue();
    if (draft === undefined || draft === null || draft === '') {
      return i18n.t('admin.parameterValues.errors.valueRequired');
    }
    if (isRecord(draft) && Object.values(draft).some(entry => !isFiniteNumber(entry))) {
      return i18n.t('admin.parameterValues.errors.fieldsNeedNumber');
    }
    // An unfinished added option is reported by `extrasError`; validating it here would repeat it.
    return extrasError() ? '' : validateParameterValue(source().key, finalValue(), i18n);
  });
  const hasValueError = computed(() => Boolean(valueError() || valueErrorKey()));

  function deleteBlockReason(key: string): DeleteBlockReason | null {
    if (!canAddOptions()) {
      return null;
    }
    if (isLevelCurve()) {
      return isFirstLevel(key) ? 'first-level' : null;
    }
    const base = BASE_DIFFICULTIES.get(source().key);
    return base?.some(b => b.toLowerCase() === key.toLowerCase()) ? 'base-difficulty' : null;
  }

  /** True for the first level of the curve, the one Roadmap needs at 0 XP. */
  function isFirstLevel(key: string): boolean {
    const draft = draftValue();
    if (!isLevelCurve() || !isRecord(draft)) {
      return false;
    }
    return levelNumber(key) === Math.min(...Object.keys(draft).map(levelNumber));
  }

  /** The first level is locked while it is at 0; a stored one that is not can still be fixed. */
  function isFixedField(key: string): boolean {
    const draft = draftValue();
    return isFirstLevel(key) && isRecord(draft) && draft[key] === 0;
  }

  function canDeleteField(key: string): boolean {
    return canAddOptions() && deleteBlockReason(key) === null;
  }

  function removeExistingField(key: string): void {
    const draft = draftValue();
    if (!isRecord(draft)) return;

    if (!canAddOptions() || deleteBlockReason(key) !== null) return;
    if (isLevelCurve()) {
      const remaining = Object.entries(draft)
        .map(([entryKey, val]) => ({ key: entryKey, num: levelNumber(entryKey), val }))
        .sort((a, b) => a.num - b.num)
        .filter(entry => entry.key !== key);
      // The levels are renumbered so the curve has no gaps.
      const renumbered: Record<string, unknown> = {};
      remaining.forEach((entry, idx) => {
        renumbered[`level_${idx + 1}`] = entry.val;
      });
      draftValue.set(renumbered);
      return;
    }
    const copy = { ...draft };
    delete copy[key];
    draftValue.set(copy);
  }

  return {
    draftValue,
    extras,
    extraRows,
    finalValue,
    parameterDisplay,
    unitLabel: computed(() => {
      i18n.lang();
      return unitOf(i18n, parameterDisplay()) ?? '';
    }),
    prefixLabel: computed(() => parameterDisplay().prefix ?? ''),
    isDynamic,
    isPar15: computed(() => source().key === 'PAR-15'),
    parameterName,
    isNumericScalar,
    isStringScalar,
    isBooleanScalar,
    booleanScalarValue: computed(() => draftValue() === true),
    isJsonStructure,
    jsonValueText,
    isObjectRecord,
    numericScalarValue: computed(() => {
      const draft = draftValue();
      return typeof draft === 'number' ? draft : '';
    }),
    stringScalarValue: computed(() => {
      const draft = draftValue();
      return typeof draft === 'string' ? draft : '';
    }),
    canAddOptions,
    hasFixedNames,
    isLevelCurve,
    sortsByValue,
    totalLevelsCount,
    isAddLevelsDisabled,
    hasValidLevelCount,
    objectFields,
    valueError,
    valueErrorKey,
    hasValueError,
    extrasError,

    labelOf(key: string): string {
      const added = extraRows().find(row => row.key === key);
      return added?.label ?? entryLabelOf(i18n, parameterDisplay(), key);
    },
    canDeleteField,
    isFixedField,
    deleteBlockReason,
    removeExistingField,
    addOption(): void {
      if (isAddLevelsDisabled()) {
        return;
      }
      extras.update(list => [...list, { id: nextExtraId++, name: '', value: undefined }]);
    },
    removeOption(id: number): void {
      // An added option was never saved, so it can always be dropped, even at the minimum of levels.
      extras.update(list => list.filter(extra => extra.id !== id));
    },
    setExtraName(id: number, name: string): void {
      extras.update(list => list.map(extra => (extra.id === id ? { ...extra, name } : extra)));
    },
    setExtraValue(id: number, value: number | undefined): void {
      extras.update(list => list.map(extra => (extra.id === id ? { ...extra, value } : extra)));
    },
    setValue(value: unknown): void {
      draftValue.set(value);
    },
    setBooleanValue(value: boolean): void {
      draftValue.set(value);
    },
    setJsonValueText(value: string): void {
      jsonValueText.set(value);
    },
    setObjectField(key: string, value: number | undefined): void {
      const draft = draftValue();
      if (isRecord(draft)) {
        draftValue.set({ ...draft, [key]: value });
      }
    },
  };
}

/** Number of a level key such as "level_3"; 0 for any other key. */
function levelNumber(key: string): number {
  return Number(/^level_(\d+)$/.exec(key)?.[1] ?? 0);
}

function isFiniteNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value);
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}
