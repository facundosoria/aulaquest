import { ChangeDetectionStrategy, Component, ElementRef, inject } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { afterEach, describe, expect, it, vi } from 'vitest';

import { arrowPaging } from './arrow-paging';

const step = vi.fn();

/** A list with a field, a menu and a drawer, paged with the arrows from anywhere in the page. */
@Component({
  selector: 'app-page-host',
  template: `
    <button type="button" class="plain">Fila</button>
    <input class="field" />
    <div role="menu"><button type="button" class="menu-item">Editar</button></div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class PageHostComponent {
  constructor() {
    arrowPaging({ step });
  }
}

/** A list living in a drawer: only the keys pressed inside the drawer page it. */
@Component({
  selector: 'app-drawer-host',
  template: `
    <div role="dialog" aria-modal="true" class="drawer">
      <button type="button" class="inside">Renombrar</button>
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class DrawerHostComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  constructor() {
    arrowPaging({ step, within: () => this.host.nativeElement.querySelector('.drawer') });
  }
}

describe('arrowPaging', () => {
  afterEach(() => {
    step.mockReset();
    document.body.querySelectorAll('.outside').forEach(element => element.remove());
  });

  const render = <T>(component: new () => T): ComponentFixture<T> => {
    const fixture = TestBed.createComponent(component);
    fixture.detectChanges();
    return fixture;
  };

  const press = (target: Element, key: string, init: KeyboardEventInit = {}): KeyboardEvent => {
    const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init });
    target.dispatchEvent(event);
    return event;
  };

  it('moves one page back with ← and forward with →, taking the key', () => {
    const host = render(PageHostComponent).nativeElement as HTMLElement;

    const back = press(host.querySelector('.plain')!, 'ArrowLeft');
    press(host.querySelector('.plain')!, 'ArrowRight');

    expect(step.mock.calls).toEqual([[-1], [1]]);
    expect(back.defaultPrevented).toBe(true);
  });

  it('leaves the arrows to a field, a menu and the keys with a modifier', () => {
    const host = render(PageHostComponent).nativeElement as HTMLElement;

    press(host.querySelector('.field')!, 'ArrowRight');
    press(host.querySelector('.menu-item')!, 'ArrowRight');
    press(host.querySelector('.plain')!, 'ArrowRight', { shiftKey: true });
    press(host.querySelector('.plain')!, 'ArrowDown');

    expect(step).not.toHaveBeenCalled();
  });

  it('does not page behind an open modal or confirmation', () => {
    const host = render(PageHostComponent).nativeElement as HTMLElement;
    const modal = document.createElement('div');
    modal.className = 'outside';
    modal.setAttribute('aria-modal', 'true');
    document.body.append(modal);

    press(host.querySelector('.plain')!, 'ArrowRight');
    modal.removeAttribute('aria-modal');
    modal.setAttribute('role', 'alertdialog');
    press(host.querySelector('.plain')!, 'ArrowRight');

    expect(step).not.toHaveBeenCalled();
  });

  it('inside a drawer, pages only with the keys pressed in it', () => {
    const host = render(DrawerHostComponent).nativeElement as HTMLElement;
    const outside = document.createElement('button');
    outside.className = 'outside';
    document.body.append(outside);

    press(outside, 'ArrowRight');
    press(host.querySelector('.inside')!, 'ArrowRight');

    expect(step.mock.calls).toEqual([[1]]);
  });

  it('stops listening once the list is gone', () => {
    const fixture = render(PageHostComponent);
    fixture.destroy();

    press(document.body, 'ArrowRight');

    expect(step).not.toHaveBeenCalled();
  });
});
