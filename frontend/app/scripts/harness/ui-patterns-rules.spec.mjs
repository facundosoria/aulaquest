import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  RULE_NAMES,
  normalizeIssueCache,
  readKitInputs,
  scanSource,
  staleKitRefs,
} from './ui-patterns-rules.mjs';

const FEATURE = 'src/app/features/courses/pages/x/x.component.html';

function lines(rule, source, file = FEATURE, kitInputs = {}) {
  return scanSource(source, { file, kitInputs }, [rule]).map(item => item.line);
}

test('no rule runs unless it is asked for', () => {
  assert.deepEqual(scanSource('<generic-select></generic-select>', { file: FEATURE }), []);
  assert.ok(RULE_NAMES.includes('select-name'));
});

test('select-name wants a label or an ariaLabel', () => {
  assert.deepEqual(lines('select-name', '<generic-select [options]="o" />'), [1]);
  assert.deepEqual(lines('select-name', '<generic-select label="Sort" />'), []);
  assert.deepEqual(lines('select-name', '<generic-select [ariaLabel]="a" />'), []);
});

test('host-aria-label only flags kit hosts that have the input', () => {
  const kitInputs = readKitInputs(
    'static ɵcmp: i0.ɵɵComponentDeclaration<GenericSelect, "generic-select", never, { "ariaLabel": { "alias": "ariaLabel"; "required": false; }; "label": { "alias": "label"; "required": false; }; }, {}, never, [], true, never>;',
  );
  assert.deepEqual(kitInputs['generic-select'], new Set(['ariaLabel', 'label']));
  assert.deepEqual(
    lines('host-aria-label', '<generic-select aria-label="x" />', FEATURE, kitInputs),
    [1],
  );
  assert.deepEqual(
    lines('host-aria-label', '<generic-select [attr.aria-label]="x" />', FEATURE, kitInputs),
    [1],
  );
  assert.deepEqual(
    lines('host-aria-label', '<generic-other aria-label="x" />', FEATURE, kitInputs),
    [],
  );
  assert.deepEqual(lines('host-aria-label', '<div aria-label="x"></div>', FEATURE, kitInputs), []);
});

test('back-link-href flags app routes sent through href', () => {
  assert.deepEqual(lines('back-link-href', '<generic-back-link href="/courses" />'), [1]);
  assert.deepEqual(lines('back-link-href', '<generic-back-link [href]="url" />'), [1]);
  assert.deepEqual(lines('back-link-href', '<generic-back-link [link]="url" />'), []);
  assert.deepEqual(lines('back-link-href', '<generic-back-link href="https://x.dev" />'), []);
});

test('spinner-label wants a label', () => {
  assert.deepEqual(lines('spinner-label', '<generic-spinner size="sm" />'), [1]);
  assert.deepEqual(lines('spinner-label', '<generic-spinner [label]="l" />'), []);
});

test('icon-only-name wants an ariaLabel on an icon-only button', () => {
  assert.deepEqual(lines('icon-only-name', '<generic-button iconOnly><x/></generic-button>'), [1]);
  assert.deepEqual(lines('icon-only-name', '<generic-button iconOnly ariaLabel="Close" />'), []);
  assert.deepEqual(lines('icon-only-name', '<generic-button>Save</generic-button>'), []);
  assert.deepEqual(lines('icon-only-name', '<generic-button [iconOnly]="true" />'), [1]);
  assert.deepEqual(
    lines('icon-only-name', '<generic-button [iconOnly]="true" [ariaLabel]="l" />'),
    [],
  );
});

test('button-navigates flags routerLink and inline navigation on generic-button', () => {
  assert.deepEqual(lines('button-navigates', '<generic-button routerLink="/x" />'), [1]);
  assert.deepEqual(
    lines('button-navigates', '<generic-button (click)="router.navigate([\'/x\'])" />'),
    [1],
  );
  assert.deepEqual(lines('button-navigates', '<a genericButton routerLink="/x"></a>'), []);
  assert.deepEqual(lines('button-navigates', '<generic-button (click)="save()" />'), []);
});

test('table-caption and pagination-labels want their inputs', () => {
  assert.deepEqual(lines('table-caption', '<generic-table [rows]="r" />'), [1]);
  assert.deepEqual(lines('table-caption', '<generic-table [caption]="c" />'), []);
  assert.deepEqual(lines('pagination-labels', '<generic-pagination [total]="t" />'), [1]);
  assert.deepEqual(lines('pagination-labels', '<generic-pagination [navLabel]="n" />'), []);
});

test('native-title flags title on native tags but not on kit components or iframes', () => {
  assert.deepEqual(lines('native-title', '<span title="Help">?</span>'), [1]);
  assert.deepEqual(lines('native-title', '<span [attr.title]="t">?</span>'), [1]);
  assert.deepEqual(lines('native-title', '<button [title]="t">?</button>'), [1]);
  assert.deepEqual(lines('native-title', '<generic-modal title="Edit" />'), []);
  assert.deepEqual(lines('native-title', '<iframe title="Preview"></iframe>'), []);
});

test('legacy-tone flags old tones and the solid appearance on kit components', () => {
  assert.deepEqual(lines('legacy-tone', '<generic-button variant="cyan" />'), [1]);
  assert.deepEqual(lines('legacy-tone', '<generic-badge tone="red" />'), [1]);
  assert.deepEqual(lines('legacy-tone', '<generic-badge appearance="solid" />'), [1]);
  assert.deepEqual(lines('legacy-tone', '<generic-badge tone="danger" appearance="soft" />'), []);
});

test('modal-open-without-close flags a modal that cannot be closed', () => {
  assert.deepEqual(lines('modal-open-without-close', '<generic-modal [open]="true" />'), [1]);
  assert.deepEqual(
    lines('modal-open-without-close', '<generic-modal [open]="true" (closed)="x()" />'),
    [],
  );
  assert.deepEqual(lines('modal-open-without-close', '<generic-modal [(open)]="o" />'), []);
});

test('nested-main flags <main> in a feature, except in auth', () => {
  assert.deepEqual(lines('nested-main', '<main class="page"></main>'), [1]);
  assert.deepEqual(
    lines(
      'nested-main',
      '<main class="stage"></main>',
      'src/app/features/auth/ui/auth-shell/a.html',
    ),
    [],
  );
  assert.deepEqual(lines('nested-main', '<main></main>', 'src/app/core/layout/x.html'), []);
});

test('locale-literal flags a hard-coded es-AR in a feature', () => {
  assert.deepEqual(lines('locale-literal', "const d = date.toLocaleDateString('es-AR');"), [1]);
  assert.deepEqual(lines('locale-literal', "x('es-AR')", 'src/app/core/x.ts'), []);
});

test('comments and the ui-kit#N tag are not deviations', () => {
  assert.deepEqual(lines('spinner-label', '<!-- <generic-spinner /> -->'), []);
  assert.deepEqual(
    lines('spinner-label', '<!-- ui-kit#12: label missing in the kit -->\n<generic-spinner />'),
    [],
  );
});

test('a tag that spans lines is reported on the line where it starts', () => {
  assert.deepEqual(lines('select-name', '<div></div>\n<generic-select\n  [options]="o"\n/>'), [2]);
});

test('stale-kit-ref reads only the cache it is given', () => {
  const cache = { 102: { state: 'closed', pullRequest: true }, 7: { state: 'open' } };
  const source = '// TODO(ui-kit#102): old\n// TODO(ui-kit#7): open\n// ui-kit#999 unknown';
  assert.deepEqual(
    staleKitRefs(source, cache).map(item => item.line),
    [1],
  );
});

test('stale-kit-ref accepts the raw output of `gh issue list --json number,state`', () => {
  const cache = normalizeIssueCache([
    { number: 102, state: 'CLOSED' },
    { number: 7, state: 'OPEN' },
  ]);
  const source = '// TODO(ui-kit#102): old\n// TODO(ui-kit#7): open';
  assert.deepEqual(
    staleKitRefs(source, cache).map(item => item.line),
    [1],
  );
  assert.deepEqual(normalizeIssueCache({ 5: { state: 'closed' } }), { 5: { state: 'closed' } });
});
