import { WorkspaceFileDto } from './practical-challenges.models';
import { sampleLines } from './sample-java-scaffold';
import { SAMPLE_TYPESCRIPT_PACKAGE_LOCK } from './sample-typescript-package-lock';
import {
  SAMPLE_TYPESCRIPT_GITIGNORE,
  SAMPLE_TYPESCRIPT_PACKAGE_JSON,
  SAMPLE_TYPESCRIPT_TSCONFIG,
} from './sample-typescript-scaffold';

/** File the editor opens after the TypeScript bug-fixing sample is loaded: the one that holds the deliberate defect. */
export const TYPESCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH = 'src/shipping.ts';

/**
 * Prepared TypeScript bug-fixing sample (shipping cost in integer cents) for the "load sample" action. It is the same
 * exercise as the Java one: the starter type-checks and passes its visible tests, but its comparison at the
 * free-shipping threshold is wrong, so the private boundary tests fail on it while the private rules tests pass,
 * which is what a bug-fixing baseline needs to be valid.
 *
 * The layout is the one of the TypeScript base template: sources in `src/`, visible tests in `visible/`, private
 * tests in `tests/hidden/` (the Sandbox overlays them at `hidden/`). The reference fix is intentionally not part of
 * it. Every call returns fresh objects.
 *
 * @param readme assignment text for the student, already translated: it is user-facing copy, so it lives in the
 *        i18n dictionaries (`practicalAuthoringV2.loadSample.typescriptBugFixingReadme`) and not in this file
 */
export function buildTypeScriptBugFixingSample(readme: string): readonly WorkspaceFileDto[] {
  return [
    { path: 'README.md', content: readme },
    { path: 'package.json', content: SAMPLE_TYPESCRIPT_PACKAGE_JSON },
    { path: 'package-lock.json', content: SAMPLE_TYPESCRIPT_PACKAGE_LOCK },
    { path: 'tsconfig.json', content: SAMPLE_TYPESCRIPT_TSCONFIG },
    { path: '.gitignore', content: SAMPLE_TYPESCRIPT_GITIGNORE },
    {
      path: 'src/index.ts',
      content: sampleLines(
        '// Entry point of the project: it exposes the shipping rules.',
        "export { shippingCostCents, qualifiesForFreeShipping } from './shipping.js';",
      ),
    },
    {
      path: TYPESCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH,
      content: sampleLines(
        '// Computes the shipping cost of a cart in integer cents, so no rounding is involved.',
        '',
        '// Standard shipping fee, in cents.',
        'const STANDARD_FEE_CENTS = 799;',
        '',
        '// Surcharge of the express service, in cents. It is charged on every express order.',
        'const EXPRESS_SURCHARGE_CENTS = 1500;',
        '',
        '// Cart total from which the standard fee is waived, in cents.',
        'const FREE_SHIPPING_THRESHOLD_CENTS = 5000;',
        '',
        '// Whether the cart total waives the standard fee.',
        'export function qualifiesForFreeShipping(cartTotalCents: number): boolean {',
        '  return cartTotalCents > FREE_SHIPPING_THRESHOLD_CENTS;',
        '}',
        '',
        '// Returns what the customer pays for shipping. A negative total is rejected.',
        'export function shippingCostCents(cartTotalCents: number, express: boolean): number {',
        '  if (cartTotalCents < 0) {',
        '    throw new RangeError("The cart total cannot be negative");',
        '  }',
        '  const standard = qualifiesForFreeShipping(cartTotalCents) ? 0 : STANDARD_FEE_CENTS;',
        '  return express ? standard + EXPRESS_SURCHARGE_CENTS : standard;',
        '}',
      ),
    },
    {
      path: 'visible/shipping.test.ts',
      content: sampleLines(
        "import { describe, expect, it } from 'vitest';",
        "import { shippingCostCents } from '../src/shipping.js';",
        '',
        "describe('shipping cost', () => {",
        "  it('a small cart pays the standard fee', () => {",
        '    expect(shippingCostCents(1999, false)).toBe(799);',
        '  });',
        '',
        "  it('a large cart ships for free', () => {",
        '    expect(shippingCostCents(12000, false)).toBe(0);',
        '  });',
        '});',
      ),
    },
    {
      path: 'tests/grading.yml',
      content: sampleLines(
        'schemaVersion: 1',
        'profile: node22-vitest',
        'limits:',
        '  timeoutSec: 30',
        '  memoryMb: 512',
        'suites:',
        '  - id: boundary',
        '    name: "Free shipping threshold"',
        '    points: 40',
        '    scoring: all_or_nothing',
        '    select:',
        '      classes:',
        '        - hidden/boundary.test.ts',
        '',
        '  - id: rules',
        '    name: "Shipping rules"',
        '    points: 60',
        '    scoring: proportional',
        '    select:',
        '      classes:',
        '        - hidden/rules.test.ts',
      ),
    },
    {
      path: 'tests/hidden/boundary.test.ts',
      content: sampleLines(
        "import { describe, expect, it } from 'vitest';",
        '// Sandbox overlays this file at hidden/boundary.test.ts after stripping tests/.',
        "import { shippingCostCents } from '../src/shipping.js';",
        '',
        "describe('free shipping threshold', () => {",
        "  it('a cart exactly at the threshold ships for free', () => {",
        '    expect(shippingCostCents(5000, false)).toBe(0);',
        '  });',
        '',
        "  it('express at the threshold pays only the surcharge', () => {",
        '    expect(shippingCostCents(5000, true)).toBe(1500);',
        '  });',
        '',
        "  it('one cent below the threshold still pays the standard fee', () => {",
        '    expect(shippingCostCents(4999, false)).toBe(799);',
        '  });',
        '});',
      ),
    },
    {
      path: 'tests/hidden/rules.test.ts',
      content: sampleLines(
        "import { describe, expect, it } from 'vitest';",
        '// Sandbox overlays this file at hidden/rules.test.ts after stripping tests/.',
        "import { shippingCostCents } from '../src/shipping.js';",
        '',
        "describe('shipping rules', () => {",
        "  it('express adds the surcharge to the standard fee', () => {",
        '    expect(shippingCostCents(1000, true)).toBe(2299);',
        '  });',
        '',
        "  it('express on a large cart pays only the surcharge', () => {",
        '    expect(shippingCostCents(9000, true)).toBe(1500);',
        '  });',
        '',
        "  it('an empty cart pays the standard fee', () => {",
        '    expect(shippingCostCents(0, false)).toBe(799);',
        '  });',
        '',
        "  it('a negative total is rejected', () => {",
        '    expect(() => shippingCostCents(-1, false)).toThrow(RangeError);',
        '  });',
        '',
        "  it('a very large cart does not overflow', () => {",
        '    expect(shippingCostCents(Number.MAX_SAFE_INTEGER, false)).toBe(0);',
        '    expect(shippingCostCents(Number.MAX_SAFE_INTEGER, true)).toBe(1500);',
        '  });',
        '});',
      ),
    },
  ];
}
