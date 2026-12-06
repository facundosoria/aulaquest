import {
  afterNextRender,
  afterRenderEffect,
  DestroyRef,
  ElementRef,
  inject,
  Signal,
  signal,
} from '@angular/core';

/**
 * The CSS zoom an element is drawn at (its own and its ancestors'), 1 where the browser does not
 * say it.
 * @param element the element
 * @returns the zoom factor
 */
const zoomOf = (element: HTMLElement): number =>
  (element as HTMLElement & { currentCSSZoom?: number }).currentCSSZoom || 1;

/**
 * Height an element needs to fill what the window leaves below where it starts (under the
 * course header and tabs), minus the spacing the layouts keep under it. The spacing and the
 * window are taken as drawn on screen, and the result is in the element's own CSS pixels: a page
 * drawn smaller with CSS zoom still ends at the window edge.
 * @param element the element to fit
 * @returns the height in the element's CSS pixels
 */
const fitHeightOf = (element: HTMLElement): number => {
  let bottomGap = 0;
  for (let node: HTMLElement | null = element; node && node !== document.body;) {
    bottomGap += (parseFloat(getComputedStyle(node).marginBottom) || 0) * zoomOf(node);
    node = node.parentElement;
    if (node) {
      const parent = getComputedStyle(node);
      bottomGap +=
        ((parseFloat(parent.paddingBottom) || 0) + (parseFloat(parent.borderBottomWidth) || 0)) *
        zoomOf(node);
    }
  }
  const top = element.getBoundingClientRect().top + window.scrollY;
  return (window.innerHeight - top - bottomGap) / zoomOf(element);
};

/**
 * Height a page needs to fill what the window leaves below where it starts (under the course
 * header and tabs), minus the spacing the layouts keep under it: with it, the page never scrolls.
 * Null until it is measured after the first render; measured again when the window resizes.
 * The host also sets the `data-fit-viewport` attribute, so the course layout adds no height below.
 */
export function windowFitHeight(): Signal<number | null> {
  const host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
  const height = signal<number | null>(null);

  const measure = (): void => height.set(fitHeightOf(host));

  afterNextRender(() => {
    measure();
    window.addEventListener('resize', measure);
  });
  inject(DestroyRef).onDestroy(() => window.removeEventListener('resize', measure));
  return height.asReadonly();
}

/**
 * Like {@link windowFitHeight}, for an element that comes and goes inside the page (HU123: the
 * correction of one challenge). Measured each time it shows up and when the window resizes; null
 * while it is not on screen. The page sets `data-fit-viewport` while it fits, so the course
 * layout adds no height below.
 * @param element the element to fit, if it is on screen
 * @returns its height in pixels, or null
 */
export function elementFitHeight(
  element: () => ElementRef<HTMLElement> | undefined,
): Signal<number | null> {
  const height = signal<number | null>(null);
  const measure = (): void => {
    const target = element()?.nativeElement;
    height.set(target ? fitHeightOf(target) : null);
  };

  afterRenderEffect(() => {
    element();
    measure();
  });
  afterNextRender(() => window.addEventListener('resize', measure));
  inject(DestroyRef).onDestroy(() => window.removeEventListener('resize', measure));
  return height.asReadonly();
}
