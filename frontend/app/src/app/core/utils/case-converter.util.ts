/**
 * Converts a string from camelCase to snake_case.
 */
export const camelToSnake = (str: string): string =>
  str.replace(/[A-Z]/g, letter => `_${letter.toLowerCase()}`);

/**
 * Converts a string from snake_case to camelCase.
 */
export const snakeToCamel = (str: string): string =>
  str.replace(/_([a-z])/g, (_, letter: string) => letter.toUpperCase());

/** Options for the recursive key transformation. */
export interface TransformKeysOptions {
  /** Object properties whose direct child keys are dynamic and must be preserved. */
  readonly preserveChildKeysFor?: readonly string[];
}

/**
 * Recursively transforms keys of an object using the provided key mapping function.
 * Only plain objects (`{}` literals, prototype `Object.prototype`) and arrays are
 * recursed into; any other object instance (Error, Date, File, etc.) is returned
 * by reference, since walking its own keys with `Object.keys` would otherwise
 * flatten it into `{}` and lose its actual data (e.g. an Error's `message`).
 */
export const transformKeys = (
  obj: unknown,
  keyMapFn: (key: string) => string,
  options?: TransformKeysOptions,
): unknown => {
  const preserveChildKeysFor = options?.preserveChildKeysFor ?? [];

  const transform = (value: unknown, preserveCurrentKeys: boolean): unknown => {
    if (value === null || typeof value !== 'object') {
      return value;
    }

    if (Array.isArray(value)) {
      // Preserve dynamic keys only on the parameter map itself; array items
      // still have regular contract keys that must be converted.
      return value.map(item => transform(item, false));
    }

    if (Object.getPrototypeOf(value) !== Object.prototype) {
      return value;
    }

    const record = value as Record<string, unknown>;
    const transformedObj: Record<string, unknown> = {};
    for (const key of Object.keys(record)) {
      if (Object.prototype.hasOwnProperty.call(record, key)) {
        const transformedKey = preserveCurrentKeys ? key : keyMapFn(key);
        transformedObj[transformedKey] = transform(record[key], preserveChildKeysFor.includes(key));
      }
    }
    return transformedObj;
  };

  return transform(obj, false);
};
