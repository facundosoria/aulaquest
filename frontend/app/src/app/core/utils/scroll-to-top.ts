/**
 * Puts the page back at its top: every ancestor of `from` that scrolls on its own (the shell
 * scrolls inside, not the window) and the document itself. A page opened from a long one would
 * otherwise start where the previous one was left.
 * @param from an element of the new page
 */
export function scrollPageToTop(from: HTMLElement): void {
  for (let node = from.parentElement; node; node = node.parentElement) {
    const { overflowY } = getComputedStyle(node);
    const scrolls = overflowY === 'auto' || overflowY === 'scroll' || overflowY === 'overlay';
    if (scrolls && node.scrollTop > 0) node.scrollTop = 0;
  }
  const root = document.scrollingElement;
  if (root && root.scrollTop > 0) root.scrollTop = 0;
}

/** What a page scrolls with: the shell panel that scrolls inside, or the window outside a shell. */
export type ScrollTarget = HTMLElement | Window;

/**
 * The nearest ancestor of `from` that scrolls on its own (the app shell panel), or the window when
 * none does. A page that reads or moves the window scroll would otherwise see it stuck at 0.
 * @param from an element of the page
 */
export function scrollContainerOf(from: Element): ScrollTarget {
  for (let node = from.parentElement; node; node = node.parentElement) {
    const { overflowY } = getComputedStyle(node);
    if (overflowY === 'auto' || overflowY === 'scroll' || overflowY === 'overlay') return node;
  }
  return window;
}

/** Scroll offset, full content height and visible height of a scroll target, in CSS pixels. */
export function scrollMetrics(target: ScrollTarget): {
  top: number;
  height: number;
  viewport: number;
} {
  return target instanceof HTMLElement
    ? { top: target.scrollTop, height: target.scrollHeight, viewport: target.clientHeight }
    : {
        top: target.scrollY,
        height: document.documentElement.scrollHeight,
        viewport: target.innerHeight,
      };
}
