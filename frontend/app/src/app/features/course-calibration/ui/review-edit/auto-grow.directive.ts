import { afterNextRender, Directive, effect, ElementRef, inject, input } from '@angular/core';

/**
 * Makes the textarea of a `generic-textarea` grow with what is typed, so a long text is read and
 * edited whole instead of scrolling inside three lines. It follows the `value` it is given, so the
 * text that arrives from an undo or a discard resizes the field too.
 */
@Directive({ selector: 'generic-textarea[appAutoGrow]' })
export class AutoGrowDirective {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** The text of the field; the directive only reads it to know when to measure again. */
  readonly appAutoGrow = input<string>('');

  constructor() {
    afterNextRender(() => this.fit());
    effect(() => {
      this.appAutoGrow();
      queueMicrotask(() => this.fit());
    });
    this.host.nativeElement.addEventListener('input', () => this.fit());
  }

  private fit(): void {
    const area = this.host.nativeElement.querySelector('textarea');
    if (!area) return;
    area.style.overflowY = 'hidden';
    area.style.height = 'auto';
    area.style.height = `${area.scrollHeight}px`;
  }
}
