import {
  afterNextRender,
  DestroyRef,
  Directive,
  effect,
  ElementRef,
  inject,
  Injector,
  untracked,
} from '@angular/core';

import { GenericTextarea } from '@2026-p4-fe/ui';

/**
 * Makes a `generic-textarea` grow with what is typed, with no scroll bar and no drag handle. It
 * starts at its `rows` and never grows past what its `maxLength` lets in, so that limit is the
 * cap: a full field is as tall as the longest text it accepts, and no taller.
 *
 * ```html
 * <generic-textarea appAutoGrow [rows]="3" resize="none" [maxLength]="500" [(value)]="reason" />
 * ```
 */
@Directive({ selector: 'generic-textarea[appAutoGrow]' })
export class AutoGrowTextareaDirective {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly field = inject(GenericTextarea);
  private readonly injector = inject(Injector);

  constructor() {
    // Typed or set from the outside (a form that opens empty): both go through `value`.
    effect(() => {
      this.field.value();
      untracked(() => afterNextRender(() => this.fit(), { injector: this.injector }));
    });

    // The width decides how many lines the same text takes: fit again when it changes.
    if (typeof ResizeObserver !== 'undefined') {
      const observer = new ResizeObserver(() => this.fit());
      observer.observe(this.host.nativeElement);
      inject(DestroyRef).onDestroy(() => observer.disconnect());
    }
  }

  private fit(): void {
    const area = this.host.nativeElement.querySelector('textarea');
    if (!area) {
      return;
    }
    // Collapsing the field to measure it shrinks the page for a moment, and a scrolled container
    // (the drawer body) clamps its scroll to the shorter content: the view jumps back to the top.
    const scrolled = this.scrolledAncestors(area);
    area.style.overflowY = 'hidden';
    // `auto` first, so the field can also shrink when text is deleted.
    area.style.height = 'auto';
    // Hidden (a closed drawer) it measures zero: leave the height to the stylesheet until shown.
    if (area.scrollHeight === 0) {
      area.style.height = '';
    } else {
      const borders = area.offsetHeight - area.clientHeight;
      area.style.height = `${area.scrollHeight + borders}px`;
    }
    scrolled.forEach(([element, top]) => (element.scrollTop = top));
  }

  /** The ancestors that are scrolled down, with how far, so the scroll can be put back. */
  private scrolledAncestors(area: HTMLElement): [HTMLElement, number][] {
    const found: [HTMLElement, number][] = [];
    for (let el = area.parentElement; el; el = el.parentElement) {
      if (el.scrollTop > 0) {
        found.push([el, el.scrollTop]);
      }
    }
    return found;
  }
}
