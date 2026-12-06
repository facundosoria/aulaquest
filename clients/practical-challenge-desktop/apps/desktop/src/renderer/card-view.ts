// Turns a `CardModel` into DOM nodes. Text only (`textContent`): no markup ever comes from a string.
// The one input of the guided flow (the pairing code) is a single long-lived element, so re-drawing
// the card never loses what the student typed or where the caret was.
import type { ActionId, ActionModel, ActionRow, Block, CardModel, Panel, Tone } from './card-model';
import { renderConsent } from './consent-view';
import { t } from './i18n';

export interface CardViewDeps {
  readonly onAction: (id: ActionId, value?: string) => void;
}

type Child = Node | string | undefined | false;

function h<K extends keyof HTMLElementTagNameMap>(
  tag: K,
  className: string | undefined,
  ...children: Child[]
): HTMLElementTagNameMap[K] {
  const node = document.createElement(tag);
  if (className !== undefined && className !== '') node.className = className;
  for (const child of children) {
    if (child === undefined || child === false) continue;
    node.append(typeof child === 'string' ? document.createTextNode(child) : child);
  }
  return node;
}

const GLYPH: Readonly<Record<Tone, string>> = { ok: '✓', warn: '!', bad: '×', info: 'i' };

/** The input of the pairing code: created once, moved into whichever card needs it. */
const codeInput = h('input', 'code-input');
codeInput.id = 'code-input';
codeInput.type = 'text';
codeInput.autocomplete = 'off';
codeInput.autocapitalize = 'characters';
codeInput.spellcheck = false;
codeInput.maxLength = 20;
codeInput.setAttribute('inputmode', 'text');
codeInput.setAttribute('aria-describedby', 'code-hint');

/** What the student typed. */
export function codeValue(): string {
  return codeInput.value;
}

/** Forgets the typed code: it is a one-time credential and never stays on screen once used. */
export function clearCode(): void {
  codeInput.value = '';
}

export function focusCode(): void {
  codeInput.focus();
}

/** Disclosures the student opened or closed by hand, so a redraw does not undo it. */
const disclosureState = new Map<string, boolean>();

/** Forget the manual choices (called when the step changes). */
export function resetDisclosures(): void {
  disclosureState.clear();
}

function actionButton(
  action: ActionModel,
  kind: 'primary' | 'ghost' | 'link',
  deps: CardViewDeps,
  submit = false,
): HTMLElement {
  if (action.href !== undefined) {
    const anchor = h('a', kind === 'link' ? 'link' : `btn btn--${kind}`, action.label);
    anchor.href = action.href;
    anchor.target = '_blank';
    anchor.rel = 'noopener';
    anchor.dataset['action'] = action.id;
    return anchor;
  }
  const button = h('button', kind === 'link' ? 'link' : `btn btn--${kind}`, action.label);
  button.type = submit ? 'submit' : 'button';
  button.dataset['action'] = action.id;
  if (action.disabled === true) button.disabled = true;
  if (action.hint !== undefined) {
    button.title = action.hint;
    button.setAttribute('aria-description', action.hint);
  }
  if (!submit) {
    button.addEventListener('click', () => {
      deps.onAction(action.id, action.value);
    });
  }
  return button;
}

function actionsOf(row: ActionRow, deps: CardViewDeps, inForm: boolean): HTMLElement | undefined {
  const items: HTMLElement[] = [];
  if (row.primary !== undefined) {
    items.push(
      actionButton(row.primary, 'primary', deps, inForm && row.primary.id === 'pair-submit'),
    );
  }
  for (const action of row.secondary ?? []) items.push(actionButton(action, 'ghost', deps));
  for (const action of row.links ?? []) items.push(actionButton(action, 'link', deps));
  return items.length === 0 ? undefined : h('div', 'actions', ...items);
}

function banner(block: Extract<Block, { kind: 'banner' }>): HTMLElement {
  const node = h(
    'div',
    `banner banner--${block.tone}`,
    h('span', 'banner__icon', GLYPH[block.tone]),
    h(
      'div',
      'banner__body',
      block.title !== undefined && block.title !== '' && h('h2', 'banner__title', block.title),
      block.text !== undefined && block.text !== '' && h('p', 'banner__text', block.text),
      block.code !== undefined && h('p', 'banner__code', block.code),
    ),
    block.busy === true && h('span', 'spinner', ''),
  );
  node.querySelector('.banner__icon')?.setAttribute('aria-hidden', 'true');
  node.querySelector('.spinner')?.setAttribute('aria-hidden', 'true');
  if (block.live !== undefined) node.setAttribute('role', block.live);
  return node;
}

function checklist(block: Extract<Block, { kind: 'checklist' }>): HTMLElement {
  return h(
    'ul',
    'checklist',
    ...block.items.map((item) => {
      const mark = h(
        'span',
        'checklist__mark',
        item.state === 'done' ? '✓' : item.state === 'fail' ? '×' : '',
      );
      mark.setAttribute('aria-hidden', 'true');
      const li = h(
        'li',
        `checklist__item checklist__item--${item.state}`,
        mark,
        h(
          'div',
          'checklist__body',
          h('span', 'checklist__label', item.label),
          h('span', 'sr-only', ` (${item.stateLabel})`),
          item.detail !== undefined && h('span', 'checklist__detail', item.detail),
        ),
      );
      if (item.state === 'now') li.setAttribute('aria-current', 'step');
      return li;
    }),
  );
}

function fixes(block: Extract<Block, { kind: 'fixes' }>): HTMLElement {
  return h(
    'div',
    'fixes',
    ...block.items.map((fix) =>
      h(
        'article',
        'fix',
        h('h2', 'fix__title', fix.title),
        fix.problem !== '' && h('p', 'fix__problem', fix.problem),
        fix.steps.length > 0 &&
          h('ol', 'fix__steps', ...fix.steps.map((step) => h('li', undefined, step))),
        fix.detail !== undefined && h('p', 'fix__detail', fix.detail),
      ),
    ),
  );
}

function rows(block: Extract<Block, { kind: 'rows' }>): HTMLElement {
  return h(
    'ul',
    'rows',
    ...block.items.map((row) =>
      h(
        'li',
        'rows__item',
        h('span', 'rows__label', row.label),
        h('span', 'rows__status', row.status),
        row.detail !== undefined && h('span', 'rows__detail', row.detail),
      ),
    ),
  );
}

function disclosure(
  block: Extract<Block, { kind: 'disclosure' }>,
  deps: CardViewDeps,
): HTMLElement {
  const details = h('details', 'disclosure');
  details.open = disclosureState.get(block.summary) ?? block.open === true;
  details.addEventListener('toggle', () => {
    disclosureState.set(block.summary, details.open);
  });
  details.append(
    h(
      'summary',
      undefined,
      h('span', undefined, block.summary),
      block.aside !== undefined && h('span', 'disclosure__aside', block.aside),
    ),
    h('div', 'disclosure__body', ...block.body.map((inner) => blockNode(inner, deps))),
  );
  return details;
}

function codeField(block: Extract<Block, { kind: 'code-field' }>): HTMLElement {
  codeInput.placeholder = block.placeholder;
  codeInput.setAttribute('aria-describedby', 'code-hint');
  if (block.invalid) codeInput.setAttribute('aria-invalid', 'true');
  else codeInput.removeAttribute('aria-invalid');
  const label = h('label', undefined, block.label);
  label.htmlFor = 'code-input';
  const hint = h('span', 'hint', block.hint);
  hint.id = 'code-hint';
  const field = h('div', 'field', label, codeInput, hint);
  if (block.invalid) field.dataset['invalid'] = '1';
  return field;
}

function points(block: Extract<Block, { kind: 'points' }>): HTMLElement {
  return h(
    'div',
    'points-wrap',
    h(
      'ol',
      'points',
      ...block.items.map((item, index) => {
        const badge = h('span', 'points__badge', String(index + 1));
        badge.setAttribute('aria-hidden', 'true');
        return h(
          'li',
          undefined,
          badge,
          h(
            'div',
            undefined,
            h('strong', undefined, item.title),
            h('span', 'points__text', item.text),
          ),
        );
      }),
    ),
    h('p', 'points__note', block.note),
  );
}

function legal(block: Extract<Block, { kind: 'legal' }>): HTMLElement {
  const box = h('div', 'legal');
  box.tabIndex = 0;
  box.setAttribute('role', 'region');
  box.setAttribute('aria-label', t('consent.full'));
  renderConsent(box, block.text);
  return box;
}

function progress(block: Extract<Block, { kind: 'progress' }>): HTMLElement {
  const fill = h('i', undefined);
  fill.style.width = `${String(block.percent)}%`;
  const bar = h('div', 'bar', fill);
  bar.setAttribute('role', 'progressbar');
  bar.setAttribute('aria-label', block.ariaLabel);
  bar.setAttribute('aria-valuemin', '0');
  bar.setAttribute('aria-valuemax', '100');
  bar.setAttribute('aria-valuenow', String(block.percent));
  bar.setAttribute(
    'aria-valuetext',
    `${block.label}${block.valueText === '' ? '' : `, ${block.valueText}`}`,
  );
  return h(
    'div',
    'progress',
    h(
      'div',
      'progress__now',
      h('strong', undefined, block.label),
      h('span', undefined, block.valueText),
    ),
    bar,
  );
}

function blockNode(block: Block, deps: CardViewDeps): Node {
  switch (block.kind) {
    case 'banner':
      return banner(block);
    case 'text':
      return h('p', block.muted === true ? 'text text--muted' : 'text', block.text);
    case 'busy': {
      const spinner = h('span', 'spinner');
      spinner.setAttribute('aria-hidden', 'true');
      return h('p', 'busy', spinner, block.label);
    }
    case 'checklist':
      return checklist(block);
    case 'fixes':
      return fixes(block);
    case 'rows':
      return rows(block);
    case 'disclosure':
      return disclosure(block, deps);
    case 'code-field':
      return codeField(block);
    case 'points':
      return points(block);
    case 'legal':
      return legal(block);
    case 'progress':
      return progress(block);
    case 'tiles':
      return h(
        'div',
        'tiles',
        ...block.items.map((item) =>
          h('div', 'kv', h('small', undefined, item.label), h('b', undefined, item.value)),
        ),
      );
  }
}

function panelNode(panel: Panel, deps: CardViewDeps): HTMLElement {
  const withForm = panel.blocks.some((block) => block.kind === 'code-field');
  const root = withForm ? h('form', 'panel') : h('section', 'panel');
  if (panel.tone !== undefined) root.dataset['tone'] = panel.tone;
  if (panel.heading !== undefined) root.append(h('h2', 'panel__heading', panel.heading));
  for (const block of panel.blocks) root.append(blockNode(block, deps));
  const actions = actionsOf(panel.actions, deps, withForm);
  if (actions !== undefined) root.append(actions);
  if (root instanceof HTMLFormElement) {
    root.noValidate = true;
    root.addEventListener('submit', (event) => {
      event.preventDefault();
      deps.onAction('pair-submit');
    });
  }
  return root;
}

/** Replaces the content of `root` with the card. */
export function renderCard(root: HTMLElement, card: CardModel, deps: CardViewDeps): HTMLElement {
  const title = h('h1', 'step__title', card.title);
  title.id = 'step-title';
  title.tabIndex = -1;
  const wrapper = h(
    'div',
    'step',
    title,
    card.lead !== undefined && h('p', 'lead', card.lead),
    ...card.panels.map((panel) => panelNode(panel, deps)),
  );
  wrapper.dataset['step'] = String(card.step);
  wrapper.dataset['variant'] = card.variant;
  root.replaceChildren(wrapper);
  return title;
}

/** Calls `listener` whenever the student edits the pairing code. */
export function onCodeInput(listener: () => void): void {
  codeInput.addEventListener('input', listener);
}

/** The pairing code input, for focus handling. */
export function codeInputElement(): HTMLInputElement {
  return codeInput;
}
