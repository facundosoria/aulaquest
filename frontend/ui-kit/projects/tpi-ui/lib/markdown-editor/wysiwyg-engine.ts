import {
  type CmdKey,
  defaultValueCtx,
  Editor,
  editorViewCtx,
  editorViewOptionsCtx,
  rootCtx,
} from '@milkdown/core';
import { clipboard } from '@milkdown/plugin-clipboard';
import { history } from '@milkdown/plugin-history';
import { listener, listenerCtx } from '@milkdown/plugin-listener';
import {
  commonmark,
  createCodeBlockCommand,
  toggleEmphasisCommand,
  toggleInlineCodeCommand,
  toggleLinkCommand,
  toggleStrongCommand,
  turnIntoTextCommand,
  wrapInBlockquoteCommand,
  wrapInBulletListCommand,
  wrapInHeadingCommand,
} from '@milkdown/preset-commonmark';
import { gfm } from '@milkdown/preset-gfm';
import type { Mark, MarkType, Node } from '@milkdown/prose/model';
import { keymap } from '@milkdown/prose/keymap';
import { liftListItem } from '@milkdown/prose/schema-list';
import { AllSelection, Plugin, TextSelection } from '@milkdown/prose/state';
import type { EditorState, Transaction } from '@milkdown/prose/state';
import { AddMarkStep } from '@milkdown/prose/transform';
import type { EditorView } from '@milkdown/prose/view';
import { $prose, callCommand, getMarkdown, replaceAll } from '@milkdown/utils';
import { hasBlockedScheme } from './link-url';

/** Formatting action the toolbar can run on the editor. */
export type WysiwygCommand =
  'bold' | 'italic' | 'code' | 'bulletList' | 'heading' | 'quote' | 'codeBlock';

/** What the toolbar needs to know about the document and the selection. */
export interface WysiwygState {
  /** The document is a single empty paragraph. */
  readonly empty: boolean;
  readonly bold: boolean;
  readonly italic: boolean;
  readonly code: boolean;
  /** The selection is inside, or overlaps, a link. */
  readonly link: boolean;
  /** `href` of that link, `''` when there is none. */
  readonly linkHref: string;
}

/** Everything the component hands to the engine. Reads happen lazily, so signals stay live. */
export interface WysiwygEngineOptions {
  readonly root: HTMLElement;
  readonly initial: string;
  /** Attributes of the editable element (role, aria-*). Re-read on `refresh()`. */
  readonly attributes: () => Record<string, string>;
  readonly editable: () => boolean;
  /** The user changed the document (debounced by the listener plugin). */
  readonly onMarkdown: (markdown: string) => void;
  readonly onState: (state: WysiwygState) => void;
  readonly onBlur: () => void;
}

/** Handle on a mounted editor. */
export interface WysiwygEngine {
  /** Current document as Markdown, without trailing newlines. */
  markdown(): string;
  /** Replaces the document without notifying `onMarkdown` and resets the undo history. */
  setMarkdown(markdown: string): void;
  /** Re-applies `attributes` and `editable`. */
  refresh(): void;
  run(command: WysiwygCommand): void;
  /** Links the selection (or inserts `href` as text when nothing is selected); `''` removes the link. */
  applyLink(href: string): void;
  focus(): void;
  destroy(): Promise<void>;
}

const EMPTY_STATE: WysiwygState = {
  empty: true,
  bold: false,
  italic: false,
  code: false,
  link: false,
  linkHref: '',
};

function trimEndNewlines(text: string): string {
  return text.replace(/\n+$/, '');
}

/** First mark of `type` on the selection: stored marks for a caret, any text node for a range. */
function markOnSelection(state: EditorState, type: MarkType | undefined): Mark | undefined {
  if (!type) return undefined;
  const { from, to, empty, $from } = state.selection;
  if (empty) return (state.storedMarks ?? $from.marks()).find(mark => mark.type === type);
  let found: Mark | undefined;
  state.doc.nodesBetween(from, to, node => {
    found ??= node.marks.find(mark => mark.type === type);
    return !found;
  });
  return found;
}

/**
 * Links an address change applies to. With a caret, the whole link around it; with a range, every
 * link it touches, in any number of paragraphs. Text between them is not part of any link.
 */
function linkTargets(
  state: EditorState,
  type: MarkType | undefined,
): { from: number; to: number; title: string | null }[] {
  if (!type) return [];
  const { from, to, empty, $from } = state.selection;
  const titleOf = (mark: Mark): string | null => (mark.attrs['title'] as string | null) ?? null;
  if (empty) {
    const mark = (state.storedMarks ?? $from.marks()).find(m => m.type === type);
    const run = mark && linkRun(state, mark, from);
    return mark && run ? [{ ...run, title: titleOf(mark) }] : [];
  }
  const targets = new Map<number, { from: number; to: number; title: string | null }>();
  state.doc.nodesBetween(from, to, (node, pos) => {
    const mark = node.isText ? node.marks.find(m => m.type === type) : undefined;
    const run = mark && linkRun(state, mark, Math.max(pos, from));
    if (mark && run) targets.set(run.from, { ...run, title: titleOf(mark) });
    return true;
  });
  return [...targets.values()];
}

/**
 * Whole run of text around `pos` that carries `mark`. A link split by bold or italic
 * (`[**a**b](url)`) is several text nodes with the same mark, and still one link.
 */
function linkRun(state: EditorState, mark: Mark, pos: number): { from: number; to: number } | null {
  const $pos = state.doc.resolve(pos);
  const base = $pos.start();
  const runs: { from: number; to: number }[] = [];
  let open = false;
  $pos.parent.forEach((child, offset) => {
    const from = base + offset;
    if (!child.marks.some(m => m.eq(mark))) {
      open = false;
      return;
    }
    if (open) runs[runs.length - 1].to = from + child.nodeSize;
    else runs.push({ from, to: from + child.nodeSize });
    open = true;
  });
  return runs.find(run => run.from <= pos && pos <= run.to) ?? null;
}

/** Depth of the nearest ancestor of the selection that is one of these node types, or 0. */
function ancestorDepth(state: EditorState, names: string[]): number {
  const { $from } = state.selection;
  for (let depth = $from.depth; depth > 0; depth--) {
    if (names.includes($from.node(depth).type.name)) return depth;
  }
  return 0;
}

/**
 * Takes the nearest ancestor of this type out of the document and keeps its content in its place.
 * Unlike `lift`, which acts on the nearest liftable level whatever it is, this removes exactly the
 * block that was named: a quote around a list goes, and the list stays.
 */
function unwrapAncestor(view: EditorView, name: string): void {
  const { state } = view;
  const depth = ancestorDepth(state, [name]);
  if (!depth) return;
  const { $from } = state.selection;
  const node = $from.node(depth);
  const parent = $from.node(depth - 1);
  const index = $from.index(depth - 1);
  if (!parent.canReplace(index, index + 1, node.content)) return;
  const start = state.doc.resolve($from.start(depth));
  const range = start.blockRange(state.doc.resolve($from.end(depth)));
  // A lift, unlike replacing the range, keeps the caret where it was.
  if (range) view.dispatch(state.tr.lift(range, depth - 1));
}

/**
 * Select-all sits in the document itself, above every block, so a toggle would see no ancestor and
 * nest instead. The same content as a text selection has the blocks as ancestors.
 */
function normalizeSelectAll(view: EditorView): void {
  const { state } = view;
  if (!(state.selection instanceof AllSelection)) return;
  const { doc } = state;
  view.dispatch(
    state.tr.setSelection(TextSelection.between(doc.resolve(0), doc.resolve(doc.content.size))),
  );
}

/** First textblock the selection touches; for a select-all the selection itself sits in the doc. */
function firstTextblock(state: EditorState): Node | undefined {
  const { from, to } = state.selection;
  let found: Node | undefined;
  state.doc.nodesBetween(from, to, node => {
    if (found || !node.isTextblock) return !found;
    found = node;
    return false;
  });
  return found;
}

/**
 * A code block holds text only. Raw HTML written in a paragraph (`List<String>`) is a separate
 * inline node, so turn those into their literal text first, or converting would drop them.
 */
function unwrapInlineHtml(view: EditorView): void {
  const { state } = view;
  const { $from, $to } = state.selection;
  const found: { pos: number; size: number; value: string }[] = [];
  state.doc.nodesBetween($from.start(), $to.end(), (node, pos) => {
    if (node.type.name === 'html')
      found.push({ pos, size: node.nodeSize, value: String(node.attrs['value'] ?? '') });
  });
  if (!found.length) return;
  const tr = state.tr;
  for (const { pos, size, value } of found.reverse()) {
    if (value) tr.replaceWith(pos, pos + size, state.schema.text(value));
    else tr.delete(pos, pos + size);
  }
  view.dispatch(tr);
}

function readState(state: EditorState): WysiwygState {
  const { marks } = state.schema;
  const link = markOnSelection(state, marks['link']);
  const first = state.doc.firstChild;
  return {
    empty: state.doc.childCount === 1 && !!first?.isTextblock && first.content.size === 0,
    bold: !!markOnSelection(state, marks['strong']),
    italic: !!markOnSelection(state, marks['emphasis']),
    code: !!markOnSelection(state, marks['inlineCode']),
    link: !!link,
    linkHref: (link?.attrs['href'] as string | undefined) ?? '',
  };
}

function sameState(a: WysiwygState, b: WysiwygState): boolean {
  return (Object.keys(a) as (keyof WysiwygState)[]).every(key => a[key] === b[key]);
}

/** Position ranges introduced by changed steps, mapped to the final document of the transaction batch. */
/** Changed document ranges mapped to the final document, so link sanitation avoids whole-doc scans. */
export function changedRanges(
  transactions: readonly Transaction[],
): { from: number; to: number }[] {
  const ranges: { from: number; to: number }[] = [];
  transactions.forEach((transaction, transactionIndex) => {
    transaction.mapping.maps.forEach((stepMap, mapIndex) => {
      stepMap.forEach((_oldFrom, _oldTo, newFrom, newTo) => {
        let from = newFrom;
        let to = newTo;
        for (let nextMap = mapIndex + 1; nextMap < transaction.mapping.maps.length; nextMap++) {
          from = transaction.mapping.maps[nextMap].map(from, -1);
          to = transaction.mapping.maps[nextMap].map(to, 1);
        }
        for (let next = transactionIndex + 1; next < transactions.length; next++) {
          for (const map of transactions[next].mapping.maps) {
            from = map.map(from, -1);
            to = map.map(to, 1);
          }
        }
        if (to > from) ranges.push({ from, to });
      });
    });
  });
  return ranges;
}

function sanitizeBlockedLinks(targetView: EditorView): void {
  const linkType = targetView.state.schema.marks['link'];
  if (!linkType) return;
  const tr = targetView.state.tr;
  targetView.state.doc.descendants((node, pos) => {
    const mark = node.isText ? node.marks.find(m => m.type === linkType) : undefined;
    if (mark && hasBlockedScheme(String(mark.attrs['href'] ?? '')))
      tr.removeMark(pos, pos + node.nodeSize, mark);
  });
  if (tr.docChanged) targetView.dispatch(tr);
}

/**
 * Mounts a headless Milkdown editor (CommonMark, history, clipboard) on `options.root`. Loaded on
 * demand by `generic-markdown-editor`, so the `tabs` variant never pulls the engine in.
 */
export async function createWysiwygEngine(options: WysiwygEngineOptions): Promise<WysiwygEngine> {
  let last = EMPTY_STATE;
  const stateReporter = $prose(
    () =>
      new Plugin({
        view: view => {
          const report = (): void => {
            const next = readState(view.state);
            if (sameState(last, next)) return;
            last = next;
            options.onState(next);
          };
          report();
          return { update: report };
        },
      }),
  );

  // Toolbar-created links are allow-listed, but pasted and loaded content can carry dangerous
  // schemes. Scan only inserted/replaced ranges (plus explicit link-mark steps), not the whole doc.
  const linkGuard = $prose(
    () =>
      new Plugin({
        appendTransaction: (transactions, _before, state) => {
          const type = state.schema.marks['link'];
          if (!type || !transactions.some(tr => tr.docChanged)) return null;
          const tr = state.tr;
          for (const { from, to } of changedRanges(transactions)) {
            state.doc.nodesBetween(from, to, (node, pos) => {
              const mark = node.isText ? node.marks.find(m => m.type === type) : undefined;
              if (mark && hasBlockedScheme(String(mark.attrs['href'] ?? '')))
                tr.removeMark(pos, pos + node.nodeSize, mark);
            });
          }
          transactions.forEach((transaction, transactionIndex) => {
            transaction.steps.forEach((step, stepIndex) => {
              if (!(step instanceof AddMarkStep) || step.mark.type !== type) return;
              if (!hasBlockedScheme(String(step.mark.attrs['href'] ?? ''))) return;
              let from = step.from;
              let to = step.to;
              for (
                let nextMap = stepIndex + 1;
                nextMap < transaction.mapping.maps.length;
                nextMap++
              ) {
                from = transaction.mapping.maps[nextMap].map(from, -1);
                to = transaction.mapping.maps[nextMap].map(to, 1);
              }
              for (let next = transactionIndex + 1; next < transactions.length; next++) {
                for (const map of transactions[next].mapping.maps) {
                  from = map.map(from, -1);
                  to = map.map(to, 1);
                }
              }
              tr.removeMark(from, to, step.mark);
            });
          });
          return tr.docChanged ? tr : null;
        },
      }),
  );

  // An image stays in the document, so the Markdown keeps `![alt](url)`, but it is drawn as text:
  // loading it would tell its server who opens the document and when. `generic-markup-view` makes
  // the same call. No `<img>` is ever created inside the editor, whether the image was typed, pasted
  // as HTML or loaded with `value`.
  const inertImages = $prose(
    () =>
      new Plugin({
        props: {
          nodeViews: {
            image: node => {
              const dom = options.root.ownerDocument.createElement('span');
              const src = String(node.attrs['src'] ?? '');
              dom.dataset['type'] = 'image';
              dom.textContent = String(node.attrs['alt'] ?? '') || src;
              dom.title = src;
              return { dom };
            },
          },
        },
      }),
  );

  // GFM task items (`- [ ] a`) carry their state in `data-checked`, and the styles draw the box.
  // Without these two the box would be a picture: it is toggled by a click on it, or by
  // Ctrl/Cmd+Shift+X with the caret in the task, so the keyboard is not left out.
  const flipTask = (view: EditorView, liPos: number): void => {
    const item = view.state.doc.nodeAt(liPos);
    // A read-only editor shows the box but does not flip it.
    if (!view.editable || item?.attrs['checked'] == null) return;
    view.dispatch(view.state.tr.setNodeAttribute(liPos, 'checked', !item.attrs['checked']));
  };
  const taskClick = $prose(
    () =>
      new Plugin({
        props: {
          handleDOMEvents: {
            click: (view, event) => {
              const li = event.target;
              if (!(li instanceof HTMLElement) || !li.matches('li[data-item-type="task"]'))
                return false;
              // Only the box, in the item's own padding: a click in its text just places the caret.
              const box = parseFloat(getComputedStyle(li).paddingLeft) || Infinity;
              if ((event as MouseEvent).offsetX > box) return false;
              event.preventDefault();
              flipTask(view, view.posAtDOM(li, 0) - 1);
              return true;
            },
          },
        },
      }),
  );
  const taskKeys = $prose(() =>
    keymap({
      'Mod-Shift-x': (state, dispatch, view) => {
        const depth = ancestorDepth(state, ['list_item']);
        if (!depth || state.selection.$from.node(depth).attrs['checked'] == null) return false;
        if (dispatch && view) flipTask(view, state.selection.$from.before(depth));
        return true;
      },
    }),
  );

  const editor = await Editor.make()
    .config(ctx => {
      ctx.set(rootCtx, options.root);
      ctx.set(defaultValueCtx, options.initial);
      ctx.update(editorViewOptionsCtx, current => ({
        ...current,
        editable: () => options.editable(),
        attributes: () => options.attributes(),
      }));
      ctx
        .get(listenerCtx)
        .markdownUpdated((_ctx, markdown) => options.onMarkdown(trimEndNewlines(markdown)))
        .blur(() => options.onBlur());
    })
    .use(commonmark)
    // `generic-markup-view` renders GFM, so a CommonMark-only editor would rewrite `~~strike~~` and
    // `- [ ] task` as escaped text on the first edit.
    .use(gfm)
    .use(history)
    .use(clipboard)
    .use(listener)
    .use(stateReporter)
    .use(linkGuard)
    .use(inertImages)
    .use(taskClick)
    .use(taskKeys)
    .create();

  const view = () => editor.action(ctx => ctx.get(editorViewCtx));
  // `defaultValueCtx` is not a transaction, so sanitize already-loaded marks once after mount too.
  sanitizeBlockedLinks(view());
  const call = <T = undefined>(command: { key: CmdKey<T> }, payload?: T): void => {
    editor.action(callCommand(command.key, payload));
  };

  return {
    markdown: () => trimEndNewlines(editor.action(getMarkdown())),
    setMarkdown: markdown => {
      editor.action(replaceAll(markdown, true));
      sanitizeBlockedLinks(view());
    },
    refresh: () =>
      view().setProps({
        attributes: () => options.attributes(),
        editable: () => options.editable(),
      }),
    run: command => {
      const parent = firstTextblock(view().state);
      switch (command) {
        case 'bold':
          return call(toggleStrongCommand);
        case 'italic':
          return call(toggleEmphasisCommand);
        case 'code':
          return call(toggleInlineCodeCommand);
        case 'bulletList': {
          normalizeSelectAll(view());
          const { state, dispatch } = view();
          const depth = ancestorDepth(state, ['bullet_list', 'ordered_list']);
          const list = depth ? state.selection.$from.node(depth) : null;
          // Pressing it again inside a bullet list takes the item back out.
          if (list?.type.name === 'bullet_list')
            return void liftListItem(state.schema.nodes['list_item'])(state, dispatch);
          // Inside a numbered list it turns that list into a bullet list: lifting would act on a
          // list the button does not name. Each item keeps its own `listType` and `label`, which
          // the serializer reads, so the items change along with their container. The sizes do
          // not change, so the positions hold and the caret stays.
          if (list) {
            const listPos = state.selection.$from.before(depth);
            const tr = state.tr.setNodeMarkup(listPos, state.schema.nodes['bullet_list'], {
              spread: list.attrs['spread'],
            });
            list.forEach((item, offset) =>
              tr.setNodeMarkup(listPos + 1 + offset, null, {
                ...item.attrs,
                listType: 'bullet',
                label: '•',
              }),
            );
            return void dispatch(tr);
          }
          return call(wrapInBulletListCommand);
        }
        case 'quote':
          // Each press would otherwise nest another quote.
          normalizeSelectAll(view());
          if (ancestorDepth(view().state, ['blockquote']))
            return unwrapAncestor(view(), 'blockquote');
          return call(wrapInBlockquoteCommand);
        case 'heading':
          // Pressing it again on a level 2 heading turns the block back into a paragraph.
          return call(
            wrapInHeadingCommand,
            parent?.type.name === 'heading' && parent.attrs['level'] === 2 ? 0 : 2,
          );
        case 'codeBlock':
          if (parent?.type.name === 'code_block') return call(turnIntoTextCommand);
          unwrapInlineHtml(view());
          return call(createCodeBlockCommand);
      }
    },
    applyLink: href => {
      const { state } = view();
      const type = state.schema.marks['link'];
      const targets = linkTargets(state, type);
      if (targets.length) {
        // Works on every link the selection touches, wherever the caret is and however formatting
        // splits a link. An empty address unlinks them.
        const tr = state.tr;
        for (const { from, to, title } of targets) {
          tr.removeMark(from, to, type);
          if (href) tr.addMark(from, to, type.create({ href, title }));
        }
        view().dispatch(tr);
        return;
      }
      if (!href) return;
      if (state.selection.empty) {
        const text = state.schema.text(href, [type.create({ href })]);
        view().dispatch(state.tr.replaceSelectionWith(text, false));
      } else {
        call(toggleLinkCommand, { href });
      }
    },
    focus: () => view().focus(),
    destroy: async () => void (await editor.destroy()),
  };
}
