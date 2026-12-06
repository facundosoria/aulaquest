// "Preparar mi equipo" screen (tutorial). It draws `tutorialScreenModel(view)` and sends the buttons to the
// main process. The main process owns the state: the screen only asks, and draws what it is told.
import type { TutorialView } from '../shared/tutorial';
import { required } from './dom';
import {
  leaveTutorial,
  tutorialScreenModel,
  type TutorialActionId,
  type TutorialBlock,
  type TutorialScreenModel,
} from './tutorial-view';

export interface TutorialScreenHooks {
  /** Shows the screen (main switches to it). */
  readonly show: () => void;
  /** Goes back to the screen the student came from. */
  readonly leave: () => void;
}

export interface TutorialScreen {
  /** Shows the screen and asks the main process to open the review. */
  readonly open: () => void;
  /** The language changed: words the last state again. */
  readonly relabel: () => void;
}

const ignore = (): void => undefined;

function element<K extends keyof HTMLElementTagNameMap>(
  tag: K,
  className?: string,
  text?: string,
): HTMLElementTagNameMap[K] {
  const node = document.createElement(tag);
  if (className !== undefined) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

function blockNode(block: TutorialBlock, onCheck: (checked: boolean) => void): HTMLElement {
  switch (block.kind) {
    case 'text':
      return element('p', 'field__hint', block.text);
    case 'list': {
      const wrap = element('div');
      if (block.title !== undefined) wrap.append(element('h2', undefined, block.title));
      // An ordered list keeps its numbers: `plain-list` removes them, so only bullets lose them.
      const list = block.ordered === true ? element('ol') : element('ul', 'plain-list');
      list.replaceChildren(...block.items.map((item) => element('li', undefined, item)));
      wrap.append(list);
      return wrap;
    }
    case 'checklist': {
      const list = element('ul', 'plain-list');
      list.replaceChildren(
        ...block.items.map((item) => {
          const row = element('li', undefined, `${item.done ? '✓' : '○'} ${item.label}`);
          row.dataset['done'] = String(item.done);
          return row;
        }),
      );
      return list;
    }
    case 'progress': {
      const fill = element('i');
      fill.style.width = `${String(block.percent)}%`;
      const bar = element('div', 'bar', undefined);
      bar.append(fill);
      bar.setAttribute('role', 'progressbar');
      bar.setAttribute('aria-label', block.label);
      bar.setAttribute('aria-valuemin', '0');
      bar.setAttribute('aria-valuemax', String(block.total));
      bar.setAttribute('aria-valuenow', String(block.done));
      bar.setAttribute('aria-valuetext', `${block.label}, ${block.valueText}`);
      const now = element('div', 'progress__now');
      now.append(
        element('strong', undefined, block.label),
        element('span', undefined, block.valueText),
      );
      const wrap = element('div', 'progress');
      wrap.append(now, bar);
      return wrap;
    }
    case 'check': {
      const label = element('label', 'tutorial-check');
      const box = element('input');
      box.type = 'checkbox';
      box.checked = block.checked;
      box.addEventListener('change', () => {
        onCheck(box.checked);
      });
      label.append(box, ` ${block.label}`);
      return label;
    }
  }
}

export function initTutorialScreen(hooks: TutorialScreenHooks): TutorialScreen {
  const screen = required('screen-tutorial');
  const title = required('tutorial-title');
  const lead = required('tutorial-lead');
  const banner = required('tutorial-banner');
  const body = required('tutorial-body');
  const actions = required('tutorial-actions');
  title.tabIndex = -1;
  // The state is announced politely; the body is the region that changes.
  body.setAttribute('aria-live', 'polite');

  /** The last state from the main process, kept so a change of language can word it again. */
  let last: TutorialView | undefined;
  /** The kind on screen: a change of kind moves the focus to the heading when it was in the screen. */
  let shownKind: string | undefined;
  /** Counts openings: a late answer to an earlier opening is dropped. */
  let visit = 0;

  const run = (id: TutorialActionId): void => {
    switch (id) {
      case 'accept':
        void window.tpi.tutorial.accept().catch(ignore);
        return;
      case 'cancel':
        void window.tpi.tutorial.cancel().catch(ignore);
        return;
      case 'retry':
        request();
        return;
      case 'finish-editor':
        void window.tpi.tutorial.finishEditor().catch(ignore);
        return;
      case 'retry-cleanup':
        void window.tpi.tutorial.retryCleanup().catch(ignore);
        return;
      case 'quit':
        void window.tpi.tutorial.quit().catch(ignore);
        return;
      case 'leave':
        leave();
        return;
    }
  };

  const draw = (model: TutorialScreenModel): void => {
    const focusWasInside = screen.contains(document.activeElement);
    const changed = model.kind !== shownKind;
    shownKind = model.kind;

    title.textContent = model.title;
    lead.textContent = model.lead;
    body.setAttribute('aria-busy', String(model.busy));

    if (model.banner === undefined) {
      banner.hidden = true;
      banner.replaceChildren();
      banner.removeAttribute('role');
    } else {
      const tone = model.banner.tone;
      banner.className = `banner banner--${tone}`;
      banner.setAttribute('role', model.banner.role);
      const icon = element('span', 'banner__icon', tone === 'warn' ? '!' : 'i');
      icon.setAttribute('aria-hidden', 'true');
      const content = element('div', 'banner__body');
      content.append(element('p', 'banner__text', model.banner.text));
      banner.replaceChildren(icon, content);
      banner.hidden = false;
    }

    body.replaceChildren(
      ...model.blocks.map((block) =>
        blockNode(block, (checked) => {
          void window.tpi.tutorial.setIncludeNodeAndCsharp(checked).catch(ignore);
        }),
      ),
    );

    actions.replaceChildren(
      ...model.actions.map((item) => {
        const button = element(
          'button',
          `button ${item.primary ? 'button--primary' : 'button--secondary'}`,
          item.label,
        );
        button.type = 'button';
        button.disabled = item.disabled;
        button.dataset['action'] = item.id;
        button.addEventListener('click', () => {
          run(item.id);
        });
        return button;
      }),
    );
    actions.hidden = model.actions.length === 0;

    // The button that had focus may be gone: the heading of the new state takes it.
    if (changed && focusWasInside) title.focus();
  };

  const apply = (view: TutorialView): void => {
    last = view;
    draw(tutorialScreenModel(view));
  };

  /**
   * Asks to leave, then goes back only when the main process really went idle. A cleanup that cannot
   * close the tutorial IDE keeps the retry screen: the student stays on it instead of walking away.
   */
  function leave(): void {
    const current = ++visit;
    void leaveTutorial(window.tpi.tutorial, {
      isCurrent: () => current === visit,
      show: apply,
      back: hooks.leave,
    });
  }

  /** Asks the main process to open the review, then reads the state it has now. */
  function request(): void {
    const current = ++visit;
    void window.tpi.tutorial
      .open()
      .catch(ignore)
      .then(() => window.tpi.tutorial.state())
      .then((view) => {
        if (current === visit) apply(view);
      }, ignore);
  }

  // Every change the main process makes reaches the screen, whether or not it was asked for.
  window.tpi.tutorial.onChange(apply);

  return {
    open: () => {
      hooks.show();
      request();
    },
    relabel: () => {
      if (last !== undefined) draw(tutorialScreenModel(last));
    },
  };
}
