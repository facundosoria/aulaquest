/** Narrowest file tree, widest it can get, and the editor the layout never gives up. */
export const TREE_MIN_WIDTH = 160;
export const TREE_MAX_WIDTH = 420;
/** Narrowest comments panel, widest it can get. */
export const COMMENTS_MIN_WIDTH = 240;
export const COMMENTS_MAX_WIDTH = 520;
/** The editor keeps this much room before a side panel is allowed to grow. */
export const EDITOR_MIN_WIDTH = 340;
/** Width of the draggable separator itself. */
export const SPLITTER_WIDTH = 6;

export const DEFAULT_TREE_WIDTH = 240;
export const DEFAULT_COMMENTS_WIDTH = 320;

const TREE_KEY = 'tpi.review.tree-width';
const COMMENTS_KEY = 'tpi.review.comments-width';

export interface PanelWidths {
  readonly tree: number;
  readonly comments: number;
}

const clamp = (value: number, minimum: number, maximum: number): number =>
  Math.min(Math.max(value, minimum), maximum);

/**
 * Fits both side panels in the window. The preferred widths are clamped to their own limits and,
 * when the window is not wide enough, the panel with more slack gives the editor its minimum.
 * It never returns a width below a panel's minimum: the code window itself is not allowed to get
 * narrower than the three minimums, so that case is not reachable.
 */
export function clampPanelWidths(available: number, tree: number, comments: number): PanelWidths {
  const budget = available - 2 * SPLITTER_WIDTH;
  let nextTree = clamp(tree, TREE_MIN_WIDTH, TREE_MAX_WIDTH);
  let nextComments = clamp(comments, COMMENTS_MIN_WIDTH, COMMENTS_MAX_WIDTH);
  const overflow = nextTree + nextComments + EDITOR_MIN_WIDTH - budget;
  if (overflow > 0) {
    const treeSlack = nextTree - TREE_MIN_WIDTH;
    const commentsSlack = nextComments - COMMENTS_MIN_WIDTH;
    if (treeSlack >= commentsSlack) {
      const fromTree = Math.min(treeSlack, overflow);
      nextTree -= fromTree;
      nextComments -= Math.min(commentsSlack, overflow - fromTree);
    } else {
      const fromComments = Math.min(commentsSlack, overflow);
      nextComments -= fromComments;
      nextTree -= Math.min(treeSlack, overflow - fromComments);
    }
  }
  return { tree: Math.round(nextTree), comments: Math.round(nextComments) };
}

/** Widest the tree may get without pushing the comments panel or the editor below their minimum. */
export function maxTreeWidth(available: number, comments: number): number {
  return Math.max(
    TREE_MIN_WIDTH,
    Math.min(TREE_MAX_WIDTH, available - 2 * SPLITTER_WIDTH - comments - EDITOR_MIN_WIDTH),
  );
}

/** Widest the comments panel may get without pushing the tree or the editor below their minimum. */
export function maxCommentsWidth(available: number, tree: number): number {
  return Math.max(
    COMMENTS_MIN_WIDTH,
    Math.min(COMMENTS_MAX_WIDTH, available - 2 * SPLITTER_WIDTH - tree - EDITOR_MIN_WIDTH),
  );
}

type SplitterKind = 'tree' | 'comments';

export interface ReviewLayoutDeps {
  readonly panel: HTMLElement;
  readonly treeSplitter: HTMLElement;
  readonly commentsSplitter: HTMLElement;
  /** Where the widths survive a reload; absent means they only live for this window. */
  readonly storage?: Pick<Storage, 'getItem' | 'setItem'>;
}

export interface ReviewLayout {
  /** Applies the stored widths and wires both separators; call once the DOM exists. */
  start(): void;
  dispose(): void;
}

const readWidth = (
  storage: Pick<Storage, 'getItem'> | undefined,
  key: string,
  fallback: number,
): number => {
  try {
    const value = Number(storage?.getItem(key));
    return Number.isFinite(value) && value > 0 ? value : fallback;
  } catch {
    return fallback;
  }
};

const saveWidth = (
  storage: Pick<Storage, 'setItem'> | undefined,
  key: string,
  value: number,
): void => {
  try {
    storage?.setItem(key, String(Math.round(value)));
  } catch {
    // Storage can be unavailable or full: the next window opens with the default width.
  }
};

/**
 * Resizable file tree and comments panel of the review code window. Pointer drag, arrow keys and
 * Home/End move the separators; a double click restores the default width. Every change keeps the
 * editor usable and is stored for the next review.
 */
export function mountReviewLayout(deps: ReviewLayoutDeps): ReviewLayout {
  const { panel, treeSplitter, commentsSplitter, storage } = deps;
  let tree = readWidth(storage, TREE_KEY, DEFAULT_TREE_WIDTH);
  let comments = readWidth(storage, COMMENTS_KEY, DEFAULT_COMMENTS_WIDTH);
  let drag:
    | {
        readonly kind: SplitterKind;
        readonly startX: number;
        readonly startTree: number;
        readonly startComments: number;
        readonly pointerId: number;
      }
    | undefined;

  const available = (): number => panel.clientWidth;

  const apply = (): void => {
    const width = available();
    // The code tab can be hidden (the window may open on API): keep the preferred widths until
    // it has a real width, instead of shrinking them to the minimums.
    if (width <= 0) return;
    const widths = clampPanelWidths(width, tree, comments);
    tree = widths.tree;
    comments = widths.comments;
    panel.style.setProperty('--review-tree-width', `${String(tree)}px`);
    panel.style.setProperty('--review-comments-width', `${String(comments)}px`);
    treeSplitter.setAttribute('aria-valuenow', String(tree));
    treeSplitter.setAttribute('aria-valuemax', String(maxTreeWidth(available(), comments)));
    treeSplitter.setAttribute('aria-valuetext', `${String(tree)} px`);
    commentsSplitter.setAttribute('aria-valuenow', String(comments));
    commentsSplitter.setAttribute('aria-valuemax', String(maxCommentsWidth(available(), tree)));
    commentsSplitter.setAttribute('aria-valuetext', `${String(comments)} px`);
  };

  const reset = (kind: SplitterKind): void => {
    if (kind === 'tree') tree = DEFAULT_TREE_WIDTH;
    else comments = DEFAULT_COMMENTS_WIDTH;
    apply();
    saveWidth(
      storage,
      kind === 'tree' ? TREE_KEY : COMMENTS_KEY,
      kind === 'tree' ? tree : comments,
    );
  };

  const onPointerDown = (kind: SplitterKind, event: PointerEvent): void => {
    if (event.button !== 0) return;
    event.preventDefault();
    drag = {
      kind,
      startX: event.clientX,
      startTree: tree,
      startComments: comments,
      pointerId: event.pointerId,
    };
    const splitter = kind === 'tree' ? treeSplitter : commentsSplitter;
    splitter.setPointerCapture(event.pointerId);
    document.body.classList.add('review-resizing');
  };

  const onPointerMove = (event: PointerEvent): void => {
    if (drag === undefined || event.pointerId !== drag.pointerId) return;
    const delta = event.clientX - drag.startX;
    if (drag.kind === 'tree') tree = drag.startTree + delta;
    else comments = drag.startComments - delta;
    apply();
  };

  const onPointerUp = (event: PointerEvent): void => {
    if (drag === undefined || event.pointerId !== drag.pointerId) return;
    const kind = drag.kind;
    const splitter = kind === 'tree' ? treeSplitter : commentsSplitter;
    splitter.releasePointerCapture(event.pointerId);
    drag = undefined;
    document.body.classList.remove('review-resizing');
    saveWidth(
      storage,
      kind === 'tree' ? TREE_KEY : COMMENTS_KEY,
      kind === 'tree' ? tree : comments,
    );
  };

  const onKeyDown = (kind: SplitterKind, event: KeyboardEvent): void => {
    const step = event.shiftKey ? 48 : 16;
    const key = event.key;
    if (kind === 'tree') {
      if (key === 'ArrowLeft') tree -= step;
      else if (key === 'ArrowRight') tree += step;
      else if (key === 'Home') tree = TREE_MIN_WIDTH;
      else if (key === 'End') tree = TREE_MAX_WIDTH;
      else return;
    } else if (key === 'ArrowLeft') {
      comments += step;
    } else if (key === 'ArrowRight') {
      comments -= step;
    } else if (key === 'Home') {
      comments = COMMENTS_MIN_WIDTH;
    } else if (key === 'End') {
      comments = COMMENTS_MAX_WIDTH;
    } else {
      return;
    }
    event.preventDefault();
    apply();
    saveWidth(
      storage,
      kind === 'tree' ? TREE_KEY : COMMENTS_KEY,
      kind === 'tree' ? tree : comments,
    );
  };

  const treeDown = (event: PointerEvent): void => {
    onPointerDown('tree', event);
  };
  const commentsDown = (event: PointerEvent): void => {
    onPointerDown('comments', event);
  };
  const treeKey = (event: KeyboardEvent): void => {
    onKeyDown('tree', event);
  };
  const commentsKey = (event: KeyboardEvent): void => {
    onKeyDown('comments', event);
  };
  const treeReset = (): void => {
    reset('tree');
  };
  const commentsReset = (): void => {
    reset('comments');
  };
  let observer: ResizeObserver | undefined;

  return {
    start(): void {
      apply();
      treeSplitter.addEventListener('pointerdown', treeDown);
      commentsSplitter.addEventListener('pointerdown', commentsDown);
      treeSplitter.addEventListener('keydown', treeKey);
      commentsSplitter.addEventListener('keydown', commentsKey);
      treeSplitter.addEventListener('dblclick', treeReset);
      commentsSplitter.addEventListener('dblclick', commentsReset);
      window.addEventListener('pointermove', onPointerMove);
      window.addEventListener('pointerup', onPointerUp);
      window.addEventListener('pointercancel', onPointerUp);
      if (typeof ResizeObserver === 'function') {
        observer = new ResizeObserver(() => {
          apply();
        });
        observer.observe(panel);
      }
    },
    dispose(): void {
      treeSplitter.removeEventListener('pointerdown', treeDown);
      commentsSplitter.removeEventListener('pointerdown', commentsDown);
      treeSplitter.removeEventListener('keydown', treeKey);
      commentsSplitter.removeEventListener('keydown', commentsKey);
      treeSplitter.removeEventListener('dblclick', treeReset);
      commentsSplitter.removeEventListener('dblclick', commentsReset);
      window.removeEventListener('pointermove', onPointerMove);
      window.removeEventListener('pointerup', onPointerUp);
      window.removeEventListener('pointercancel', onPointerUp);
      observer?.disconnect();
      observer = undefined;
      document.body.classList.remove('review-resizing');
    },
  };
}
