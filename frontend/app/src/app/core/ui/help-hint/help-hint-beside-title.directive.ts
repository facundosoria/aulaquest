import { afterNextRender, DestroyRef, Directive, ElementRef, inject, input } from '@angular/core';

/** The title of a `generic-disclosure`: the span inside the heading of its summary. */
const DISCLOSURE_TITLE = 'summary h2 > span';

/**
 * Box of the last line of the title's text. The span stretches across the header, so its own box
 * would put the hint at the far edge: the text is measured through a range instead.
 */
function lastLineBox(title: Element): DOMRect | undefined {
  const range = title.ownerDocument.createRange();
  range.selectNodeContents(title);
  const rects = typeof range.getClientRects === 'function' ? range.getClientRects() : undefined;
  const lines = rects && rects.length > 0 ? rects : title.getClientRects();
  return lines[lines.length - 1];
}

/**
 * Puts an `app-help-hint` right after the title of the `generic-disclosure` that is its sibling.
 *
 * The kit draws the title inside the `<summary>` and has no slot beside it, and a button cannot
 * live inside a summary anyway, so the hint stays outside the disclosure (its own tab stop, and
 * clicking it never toggles the section) and is laid over the header at the end of the title. The
 * position follows the title when its text changes (language) or wraps (narrow screens).
 *
 * The parent must be `position: relative` and the host `position: absolute`; the host stays
 * hidden until it has a position, so it never flashes in a corner.
 *
 * By default it follows a disclosure's title. Give it a selector (`appHelpHintBesideTitle="label"`)
 * to follow another text inside the parent, such as the label of a field.
 *
 * TODO(ui-kit): replace by a slot next to the title of `GenericDisclosure` when it has one.
 */
@Directive({ selector: '[appHelpHintBesideTitle]', standalone: true })
export class HelpHintBesideTitleDirective {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly destroyRef = inject(DestroyRef);

  /** Selector, inside the parent, of the text the hint follows; a disclosure title when empty. */
  readonly appHelpHintBesideTitle = input('');

  constructor() {
    afterNextRender(() => this.follow());
  }

  private follow(): void {
    const hint = this.host.nativeElement;
    const parent = hint.parentElement;
    if (!parent) return;

    const selector = this.appHelpHintBesideTitle() || DISCLOSURE_TITLE;
    const place = (): void => {
      const title = parent.querySelector(selector);
      const last = title ? lastLineBox(title) : undefined;
      if (!last) return;
      const box = parent.getBoundingClientRect();
      hint.style.left = `${last.right - box.left}px`;
      hint.style.top = `${last.top - box.top + (last.height - hint.offsetHeight) / 2}px`;
      hint.style.visibility = 'visible';
    };

    place();
    if (typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(place);
    observer.observe(parent);
    const title = parent.querySelector(selector);
    if (title) observer.observe(title);
    this.destroyRef.onDestroy(() => observer.disconnect());
  }
}
