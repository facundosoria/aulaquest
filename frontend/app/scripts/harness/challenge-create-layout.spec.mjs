import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { encapsulateStyle } from '@angular/compiler';
import { JSDOM } from 'jsdom';

// The create screen has to fit one 1920x1080 screen without scroll. Jsdom has no layout, so these
// tests pin the CSS contract that makes it fit; the measured fit is a browser check (see the PR).
const read = file => readFileSync(file, 'utf8').replaceAll('\r\n', '\n');
const PAGE = 'src/app/features/challenges/pages/challenge-create-page/';
const layout = read(`${PAGE}challenge-create-page.layout.css`);
const card = read(
  'src/app/features/challenges/ui/challenge-definition-card/challenge-definition-card.component.css',
);
const overrides = read(`${PAGE}challenge-create-page.overrides.css`);
const cardHtml = read(
  'src/app/features/challenges/ui/challenge-definition-card/challenge-definition-card.component.html',
);
// The page is ViewEncapsulation.None (its sheets are global); the card is emulated, so its sheet is
// rewritten the way Angular does at build time. Selectors are then checked against a rendered DOM.
const CONTENT_ATTR = '_ngcontent-card';
const HOST_ATTR = '_nghost-card';
const compiledCard = encapsulateStyle(card, 'card');
assert.ok(overrides.includes('@container definition-card'), 'the wide block is gone');
const wide = overrides.slice(overrides.indexOf('@container definition-card'));

test('the editor keeps its clamp outside the wide layout and reads the wide-layout variables', () => {
  const rule = layout.slice(layout.indexOf('.create-page .rt-doc {'));
  // Outside the wide layout the editor keeps the clamp it always had: 300px at 1080px of height.
  assert.match(
    rule,
    /height: var\(--rt-doc-height, clamp\(120px, calc\(100dvh - 683px\), 300px\)\)/,
  );
  assert.match(rule, /min-height: var\(--rt-doc-min, 0\)/);
  assert.match(rule, /flex-grow: var\(--rt-doc-grow, 0\)/);
});

test('a narrow card keeps type and difficulty side by side, modality below', () => {
  const side = card.slice(card.indexOf('.def-side {'), card.indexOf('.card {'));
  assert.match(side, /grid-column: 1 \/ -1/);
  assert.match(side, /grid-template-columns: repeat\(2, minmax\(0, 1fr\)\)/);
});

test('a wide card puts the side column beside the editor and keeps the technologies below', () => {
  assert.match(card, /\.card \{\n {2}container: definition-card \/ inline-size;/);
  assert.match(wide, /\(min-width: 48rem\)/);
  assert.match(wide, /grid-template-columns: minmax\(0, 1\.7fr\) minmax\(0, 1fr\)/);
  assert.match(wide, /\.def-side \{\n {4}grid-column: 2;\n {4}grid-row: 1;/);
  assert.match(wide, /\.practical-only\.full \{\n {4}grid-row: 2;/);
});

test('the wide editor grows into the side column and has a floor between 120px and 300px', () => {
  assert.match(wide, /--rt-doc-height: auto/);
  assert.match(wide, /--rt-doc-grow: 1/);
  const [, floor, reserve, ceiling] =
    wide.match(/--rt-doc-min: clamp\((\d+)px, calc\(100dvh - (\d+)px\), (\d+)px\)/) ?? [];
  assert.equal(floor, '120');
  assert.equal(ceiling, '300');
  // 258px of chrome plus the 653px card measured at 1080px of height, plus the margin.
  assert.ok(Number(reserve) >= 911, `reserve ${reserve}px leaves no margin`);
});

test('nothing is clipped or hidden to make the card fit', () => {
  for (const css of [wide, card.slice(card.indexOf('.def-side {'))]) {
    assert.doesNotMatch(css, /overflow:\s*hidden|display:\s*none|visibility:\s*hidden|zoom:/);
  }
});

// Rules inside `@container definition-card { ... }` of a compiled sheet, as [selector, body] pairs.
function containerRules(css) {
  const start = css.indexOf('@container definition-card');
  if (start === -1) return [];
  const open = css.indexOf('{', start);
  let depth = 1;
  let end = open + 1;
  for (; depth > 0 && end < css.length; end++) {
    if (css[end] === '{') depth++;
    if (css[end] === '}') depth--;
  }
  const inner = css.slice(open + 1, end - 1);
  return [...inner.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(([, sel, body]) => [sel.trim(), body]);
}

// The page's own template wraps the card; the card template supplies the rest (checked below).
function renderCard() {
  const attr = ` ${CONTENT_ATTR}=""`;
  const { document } = new JSDOM(
    `<div class="create-page"><app-challenge-definition-card ${HOST_ATTR}="">` +
      `<section class="card"${attr}><div class="grid2"${attr}>` +
      `<app-challenge-rich-text-field class="field nochg full rt-field"${attr}>` +
      `<div class="rt-doc"></div></app-challenge-rich-text-field>` +
      `<div class="def-side"${attr}></div>` +
      `<div class="field practical-only full"${attr}></div>` +
      `</div></section></app-challenge-definition-card></div>`,
  ).window;
  return document;
}

test('the card template provides the hooks the wide layout targets', () => {
  assert.match(cardHtml, /<div class="grid2">/);
  assert.match(cardHtml, /<app-challenge-rich-text-field/);
  assert.match(cardHtml, /<div class="def-side">/);
  assert.match(cardHtml, /class="field practical-only full"/);
  assert.match(
    read(
      'src/app/features/challenges/ui/challenge-rich-text-field/challenge-rich-text-field.component.ts',
    ),
    /class: 'field nochg full rt-field'/,
  );
});

test('every compiled wide-layout selector matches the rendered card (no dead CSS)', () => {
  const document = renderCard();
  const rules = [
    ...containerRules(compiledCard).map(r => ['card', ...r]),
    ...containerRules(overrides).map(r => ['page', ...r]),
  ];
  assert.ok(rules.length >= 4, 'the wide block lost its rules');
  for (const [sheet, selector] of rules) {
    assert.ok(
      document.querySelectorAll(selector).length > 0,
      `${sheet} sheet: "${selector}" matches nothing once compiled`,
    );
  }
});

test('the wide layout declares the editor variables on an element that contains the editor', () => {
  const document = renderCard();
  const doc = document.querySelector('.rt-doc');
  const declared = new Set();
  for (const [selector, body] of containerRules(overrides)) {
    if (!document.querySelector(selector)?.contains(doc)) continue;
    for (const [, name] of body.matchAll(/(--rt-doc-[a-z]+):/g)) declared.add(name);
  }
  assert.deepEqual([...declared].sort(), ['--rt-doc-grow', '--rt-doc-height', '--rt-doc-min']);
});
