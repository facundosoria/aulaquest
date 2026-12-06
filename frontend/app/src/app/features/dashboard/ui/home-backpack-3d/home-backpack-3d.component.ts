import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';

import { I18nPort } from '../../../../core/i18n';
import type { CourseBackpack } from '../../../accounting/data-access/accounting.models';
import { AccountingBackpackComponent } from '../../../accounting/ui/accounting-backpack/accounting-backpack.component';
import { buildBackpackModel } from '../../../accounting/ui/accounting-backpack/backpack-model';
import {
  ItemModelBuilder,
  ItemViewer3dComponent,
} from '../../../accounting/ui/item-viewer-3d/item-viewer-3d.component';

/**
 * The course backpack in 3D for the backpack widget of the home, the same one the inventory
 * shows. It turns while the pointer is over the widget or the widget has the focus, like the
 * kit's own backpack. Three.js comes with it, so the home loads it with `@defer`.
 */
@Component({
  selector: 'app-home-backpack-3d',
  standalone: true,
  imports: [AccountingBackpackComponent, ItemViewer3dComponent],
  template: `
    <app-item-viewer-3d [label]="label()" [model]="model()" [spin]="spin()">
      <app-accounting-backpack [backpack]="backpack()" [label]="label()" />
    </app-item-viewer-3d>
  `,
  styles: `
    :host {
      display: block;
      inline-size: 100%;
      block-size: 100%;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HomeBackpack3dComponent {
  private readonly i18n = inject(I18nPort);

  readonly courseName = input.required<string>();

  protected readonly spin = signal(false);

  /** Same emblem the economy draws for a course: the first two letters of its name. */
  protected readonly backpack = computed<CourseBackpack>(() => ({
    emblemText: this.courseName().slice(0, 2).toUpperCase(),
  }));
  protected readonly model = computed((): ItemModelBuilder => {
    const backpack = this.backpack();
    return theme => buildBackpackModel(backpack, theme);
  });
  protected readonly label = computed(() => {
    this.i18n.lang();
    return this.i18n.t('accounting.inventory.backpackOf', { course: this.courseName() });
  });

  constructor() {
    const host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    const destroyRef = inject(DestroyRef);
    afterNextRender(() => {
      // The whole widget is the shortcut: hovering or focusing any part of it turns the backpack.
      const card = host.closest<HTMLElement>('generic-backpack-widget') ?? host;
      const on = (): void => this.spin.set(true);
      const off = (): void => this.spin.set(card.matches(':hover, :focus-within'));
      const events = ['pointerenter', 'pointerleave', 'focusin', 'focusout'] as const;
      // Focus moving inside the card goes out and in again: decide once it has settled.
      const offLater = (): void => void setTimeout(off);
      const handlers = [on, off, on, offLater];
      events.forEach((event, index) => card.addEventListener(event, handlers[index]));
      destroyRef.onDestroy(() =>
        events.forEach((event, index) => card.removeEventListener(event, handlers[index])),
      );
    });
  }
}
