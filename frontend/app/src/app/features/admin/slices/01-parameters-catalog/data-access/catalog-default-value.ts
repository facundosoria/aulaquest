import { validateDynamicParameterValue } from '../../02-parameter-mutation/data-access/parameter-value.validator';
import { ParameterValueType } from './parameter-definition-creation.models';

export interface ParsedCatalogDefaultValue {
  readonly value: unknown;
  readonly errorKey: string;
}

/** Parse only the editable value; the selected capability remains the source of its metadata. */
export function parseCatalogDefaultValue(
  valueType: ParameterValueType,
  text: string,
  checked: boolean,
  rules: Record<string, unknown> | null | undefined,
): ParsedCatalogDefaultValue {
  let value: unknown;
  const raw = text.trim();

  switch (valueType) {
    case 'BOOLEAN':
      value = checked;
      break;
    case 'INTEGER':
      if (!/^-?\d+$/.test(raw) || !Number.isSafeInteger(Number(raw))) {
        return { value: undefined, errorKey: 'courses.parameters.dynamicValue.errors.integerType' };
      }
      value = Number(raw);
      break;
    case 'DECIMAL':
      if (!/^-?\d+(?:\.\d+)?$/.test(raw) || !Number.isFinite(Number(raw))) {
        return { value: undefined, errorKey: 'courses.parameters.dynamicValue.errors.numberType' };
      }
      value = Number(raw);
      break;
    case 'STRING':
      value = text;
      break;
    case 'ARRAY':
    case 'OBJECT':
      try {
        value = JSON.parse(text) as unknown;
      } catch {
        return { value: undefined, errorKey: 'courses.parameters.invalidJson' };
      }
      break;
  }

  return { value, errorKey: validateDynamicParameterValue(valueType, value, rules) };
}
