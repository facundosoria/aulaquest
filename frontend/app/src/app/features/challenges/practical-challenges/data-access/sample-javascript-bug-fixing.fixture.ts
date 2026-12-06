import { WorkspaceFileDto } from './practical-challenges.models';
import { sampleLines } from './sample-java-scaffold';

/** File the editor opens after the JavaScript bug-fixing sample is loaded: the one that holds the deliberate defect. */
export const JAVASCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH = 'src/shipping.js';

/**
 * Package descriptor used only when the draft has none: the one of the JavaScript base template (Node 22, ES
 * modules, Vitest). A draft that comes from the real template keeps its own descriptor and its lock file.
 */
const FALLBACK_PACKAGE_JSON = sampleLines(
  '{',
  '  "name": "javascript-challenge",',
  '  "version": "1.0.0",',
  '  "private": true,',
  '  "type": "module",',
  '  "scripts": {',
  '    "test": "vitest run"',
  '  },',
  '  "devDependencies": {',
  '    "vitest": "5.0.3"',
  '  }',
  '}',
);

/** Sources of the exercise a draft may hold: whatever the sample replaces when it is loaded. */
const SCRIPT_SOURCE = /\.(?:js|mjs|cjs)$/i;

/**
 * Prepared JavaScript bug-fixing sample (shipping cost in integer cents) for the "load sample" action. It is the same
 * exercise as the Java, TypeScript and C# ones: the starter passes its visible tests, but its comparison at the
 * free-shipping threshold is wrong, so the private boundary tests fail on it while the private rules tests pass,
 * which is what a bug-fixing baseline needs to be valid.
 *
 * The layout is the one of the JavaScript base template: sources in `src/`, visible tests in `visible/`, private
 * tests in `tests/hidden/` (the Sandbox overlays them at `hidden/`, so they reach the sources with `../src/`). Every
 * test sits in a `describe` block, the shape a Vitest report names a case with. The reference fix is intentionally
 * not part of it. Every call returns fresh objects.
 *
 * @param readme assignment text for the student, already translated: it is user-facing copy, so it lives in the
 *        i18n dictionaries (`practicalAuthoringV2.loadSample.javascriptBugFixingReadme`) and not in this file
 */
export function buildJavaScriptBugFixingSample(readme: string): readonly WorkspaceFileDto[] {
  return [
    { path: 'README.md', content: readme },
    {
      path: 'src/index.js',
      content: sampleLines(
        '// Entry point of the project: it exposes the shipping rules.',
        "export { shippingCostCents, qualifiesForFreeShipping } from './shipping.js';",
      ),
    },
    {
      path: JAVASCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH,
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
        'export function qualifiesForFreeShipping(cartTotalCents) {',
        '  return cartTotalCents > FREE_SHIPPING_THRESHOLD_CENTS;',
        '}',
        '',
        '// Returns what the customer pays for shipping. A negative total is rejected.',
        'export function shippingCostCents(cartTotalCents, express) {',
        '  if (cartTotalCents < 0) {',
        '    throw new RangeError("The cart total cannot be negative");',
        '  }',
        '  const standard = qualifiesForFreeShipping(cartTotalCents) ? 0 : STANDARD_FEE_CENTS;',
        '  return express ? standard + EXPRESS_SURCHARGE_CENTS : standard;',
        '}',
      ),
    },
    {
      path: 'visible/shipping.test.js',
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
        '        - hidden/boundary.test.js',
        '',
        '  - id: rules',
        '    name: "Shipping rules"',
        '    points: 60',
        '    scoring: proportional',
        '    select:',
        '      classes:',
        '        - hidden/rules.test.js',
      ),
    },
    {
      path: 'tests/hidden/boundary.test.js',
      content: sampleLines(
        "import { describe, expect, it } from 'vitest';",
        '// Sandbox overlays this file at hidden/boundary.test.js after stripping tests/.',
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
      path: 'tests/hidden/rules.test.js',
      content: sampleLines(
        "import { describe, expect, it } from 'vitest';",
        '// Sandbox overlays this file at hidden/rules.test.js after stripping tests/.',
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

/** Whether a draft file belongs to the exercise the sample replaces (as opposed to the build setup of the template). */
function isExerciseFile(path: string): boolean {
  const normalized = path.replaceAll('\\', '/').toLowerCase();
  if (normalized === 'readme.md' || normalized === 'tests/grading.yml') return true;
  if (normalized.startsWith('visible/') || normalized.startsWith('tests/hidden/')) return true;
  return normalized.startsWith('src/') && SCRIPT_SOURCE.test(normalized);
}

/**
 * Replaces the exercise of a JavaScript draft with the bug-fixing sample and keeps the rest of the repository, so the
 * package descriptor, its lock file, the Vitest and Vite configuration and the preview page of the base template
 * survive the load. A draft without a package descriptor gets the one of the template, without a lock file.
 *
 * @param draft files of the draft the sample is loaded into
 * @param readme assignment text for the student, already translated
 * @returns the whole new draft
 */
export function replaceJavaScriptBugFixingExercise(
  draft: readonly WorkspaceFileDto[],
  readme: string,
): readonly WorkspaceFileDto[] {
  const kept = draft.filter(file => !isExerciseFile(file.path));
  const setup: WorkspaceFileDto[] = kept.some(file => file.path === 'package.json')
    ? []
    : [{ path: 'package.json', content: FALLBACK_PACKAGE_JSON }];
  return [...kept, ...setup, ...buildJavaScriptBugFixingSample(readme)];
}
