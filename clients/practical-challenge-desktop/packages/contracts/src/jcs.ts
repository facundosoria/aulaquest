/**
 * JSON Canonicalization Scheme, RFC 8785 ([CON-002]): the one serialization of a JSON value whose
 * bytes can be hashed and compared across implementations.
 *
 * This is a small, self-contained canonicalizer written for the `stackHash` of the environment report
 * (DSK-019). It is deliberately isolated in this file: the telemetry agent branch (desktop PR #9) may
 * add its own `sha256Jcs`, and the two should be deduplicated then, by deleting one of them.
 *
 * What it does, per RFC 8785:
 * - no insignificant whitespace;
 * - object members sorted by their names compared as sequences of UTF-16 code units (the default
 *   `Array.prototype.sort` order for strings, NOT a locale order);
 * - strings serialized as `JSON.stringify` does (two-character escapes for `\b \t \n \f \r " \`, and
 *   lowercase `\u00xx` for the other control characters; `/`, DEL and non-ASCII are left as they are);
 * - numbers serialized with the ECMAScript `Number.prototype.toString` algorithm (so `-0` is `0` and
 *   `1e21` is `1e+21`), which is what RFC 8785 section 3.2.2.3 specifies.
 *
 * Limits, all of them a `JcsError` and never a silently different result:
 * - the input must be JSON data: `null`, booleans, finite numbers, strings, arrays and plain objects.
 *   `undefined`, functions, symbols, bigints, `NaN`, infinities, and objects that are not plain
 *   (a `Date`, a `Map`, a class instance) are rejected;
 * - a lone surrogate in a string or in a member name is rejected (RFC 8785 requires I-JSON text);
 * - nesting deeper than {@link MAX_JCS_DEPTH} and cycles are rejected;
 * - a number outside the range where a double is exact (about 2^53) is formatted from the double it
 *   became when the JSON text was parsed, so a value such as `9007199254740993` is already
 *   `9007199254740992` by the time it arrives here (I-JSON, RFC 7493, advises against such numbers);
 * - the result is a string: hash its UTF-8 bytes. It does not parse or validate JSON text.
 *
 * [CON-002]: https://github.com/2026-P4-BE/tpi-practical-challenge/blob/e547623f708611ee08fd26943ccc86e567adc094/openspec/changes/assessment-environment/specs/shared-contracts/spec.md#con-002-hashing-and-canonicalization
 */

/** Deepest nesting accepted. A `stack` is a handful of levels; this only stops hostile input. */
export const MAX_JCS_DEPTH = 64;

export class JcsError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'JcsError';
  }
}

function assertWellFormed(text: string, what: string): void {
  for (let i = 0; i < text.length; i += 1) {
    const unit = text.charCodeAt(i);
    if (unit >= 0xd800 && unit <= 0xdbff) {
      const next = text.charCodeAt(i + 1);
      if (next >= 0xdc00 && next <= 0xdfff) {
        i += 1;
        continue;
      }
      throw new JcsError(`${what} contains a lone surrogate`);
    }
    if (unit >= 0xdc00 && unit <= 0xdfff) {
      throw new JcsError(`${what} contains a lone surrogate`);
    }
  }
}

function canonicalString(text: string, what: string): string {
  assertWellFormed(text, what);
  return JSON.stringify(text);
}

function isPlainObject(value: object): boolean {
  const prototype: unknown = Object.getPrototypeOf(value);
  return prototype === Object.prototype || prototype === null;
}

function canonicalize(value: unknown, ancestors: readonly object[]): string {
  if (value === null) return 'null';
  switch (typeof value) {
    case 'boolean':
      return value ? 'true' : 'false';
    case 'number':
      if (!Number.isFinite(value)) throw new JcsError('NaN and Infinity are not JSON numbers');
      // `String(-0)` is `0` and the rest is the ECMAScript algorithm RFC 8785 asks for.
      return String(value);
    case 'string':
      return canonicalString(value, 'a string');
    case 'object':
      break;
    default:
      throw new JcsError(`a value of type ${typeof value} is not JSON data`);
  }

  if (ancestors.length >= MAX_JCS_DEPTH) {
    throw new JcsError(`nesting is deeper than ${String(MAX_JCS_DEPTH)} levels`);
  }
  if (ancestors.includes(value)) throw new JcsError('the value contains a cycle');
  const path = [...ancestors, value];

  if (Array.isArray(value)) {
    const items: string[] = [];
    for (let i = 0; i < value.length; i += 1) {
      items.push(canonicalize(value[i], path));
    }
    return `[${items.join(',')}]`;
  }

  if (!isPlainObject(value)) throw new JcsError('only plain objects and arrays are JSON data');
  const record = value as Record<string, unknown>;
  const members = Object.keys(record)
    .sort()
    .map((key) => `${canonicalString(key, 'a member name')}:${canonicalize(record[key], path)}`);
  return `{${members.join(',')}}`;
}

/** The RFC 8785 canonical JSON text of `value`. Throws `JcsError` for anything listed in the limits above. */
export function canonicalizeJcs(value: unknown): string {
  return canonicalize(value, []);
}
