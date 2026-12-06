import {
  Directive,
  ElementRef,
  Injector,
  afterNextRender,
  effect,
  inject,
  input,
} from '@angular/core';

/** The kit's scrolling area of a drawer, which the textarea has to fit in. */
const DRAWER_BODY = '.tpi-drawer-body';

/** Never squeeze the box below this (the kit's own minimum for a textarea). */
const MIN_HEIGHT_PX = 84;

/**
 * Makes the textarea of a `generic-textarea` start as tall as the visible part of its drawer, so
 * the text has room from the first moment instead of a few rows with the empty drawer below.
 *
 * Only the starting height is set: the box keeps the kit's vertical resize, so the person can make
 * it taller or shorter after that. When `appFillDrawerHeight` changes (something above the box
 * appeared or went away) it fits again, unless the person already resized it by hand.
 */
@Directive({ selector: '[appFillDrawerHeight]', standalone: true })
export class FillDrawerHeightDirective {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** Anything that changes the room above the box; changing it fits the box again. */
  readonly appFillDrawerHeight = input<unknown>();

  /** Height this directive set, to tell it apart from one the person dragged to. */
  private fitted: number | null = null;

  constructor() {
    effect(() => {
      this.appFillDrawerHeight();
      afterNextRender(() => this.fit(), { injector: this.injector });
    });
  }

  private fit(): void {
    const host = this.host.nativeElement;
    const textarea = host.querySelector('textarea');
    const body = host.closest(DRAWER_BODY);
    if (!textarea || !body) return;
    // The person resized it: leave their size alone.
    if (this.fitted !== null && Math.round(textarea.offsetHeight) !== this.fitted) return;

    const bodyBox = body.getBoundingClientRect();
    const bottomPadding = parseFloat(getComputedStyle(body).paddingBottom) || 0;
    const hostBox = host.getBoundingClientRect();
    const boxTop = textarea.getBoundingClientRect().top;
    // What sits under the box inside the component (its message line and counter).
    const below = hostBox.bottom - textarea.getBoundingClientRect().bottom;
    const height = Math.floor(bodyBox.bottom - bottomPadding - boxTop - below);
    if (!Number.isFinite(height) || height < MIN_HEIGHT_PX) return;

    textarea.style.height = `${height}px`;
    this.fitted = Math.round(textarea.offsetHeight);
  }
}
