import { Directive, computed, contentChildren, effect } from '@angular/core';
import { GenericListItem } from './list-item';

const ARROW_STEPS: Record<string, number> = {
  ArrowDown: 1,
  ArrowRight: 1,
  ArrowUp: -1,
  ArrowLeft: -1,
};

/**
 * Turns a container of `generic-list-item` rows with `[selected]` into a WAI-ARIA radio group:
 * the container gets `role="radiogroup"`, the rows share one tab stop (the chosen row, else the
 * first one), arrow keys move to the next row (wrapping) and choose it, and Home/End jump to the
 * ends. A row is chosen by activating it, so each row must be `clickable`; the group does not hold
 * the value, the host updates `[selected]` from `(itemClick)`.
 *
 * Give the container an `aria-label` or `aria-labelledby`.
 */
@Directive({
  selector: '[genericRadioList]',
  host: {
    role: 'radiogroup',
    '(keydown)': 'onKeydown($event)',
  },
})
export class GenericRadioList {
  private readonly items = contentChildren(GenericListItem, { descendants: true });
  private readonly radios = computed(() => this.items().filter(item => item.selectable()));

  constructor() {
    effect(() => {
      const radios = this.radios();
      const stop = radios.find(item => item.selected()) ?? radios[0];
      for (const item of radios) item.tabStop.set(item === stop ? 0 : -1);
    });
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return;
    const radios = this.radios();
    const focused = (event.target as Element).closest('[role="radio"]');
    const current = radios.findIndex(item => this.radioOf(item) === focused);
    if (current < 0) return;

    const step = ARROW_STEPS[event.key];
    let next: number;
    if (step) next = (current + step + radios.length) % radios.length;
    else if (event.key === 'Home') next = 0;
    else if (event.key === 'End') next = radios.length - 1;
    else return;

    event.preventDefault();
    const target = radios[next];
    const radio = this.radioOf(target);
    radio?.focus();
    if (!target.selected()) radio?.click();
  }

  private radioOf(item: GenericListItem): HTMLElement | null {
    return item.element.nativeElement.querySelector<HTMLElement>('[role="radio"]');
  }
}
