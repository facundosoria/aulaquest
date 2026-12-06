import { Component, signal, Type } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericCourseModal } from '../course-modal/course-modal';
import { GenericDrawer } from '../drawer/drawer';
import { GenericInput } from '../input/input';
import { GenericModal } from './modal';

@Component({
  imports: [GenericModal],
  template: `
    <button type="button" id="opener" (click)="open.set(true)">Abrir</button>
    <generic-modal [(open)]="open" [title]="title" (closed)="closedCount = closedCount + 1">
      <input id="first" />
      <button type="button" id="last" [attr.autofocus]="autofocusLast() ? '' : null">
        Guardar
      </button>
    </generic-modal>
  `,
})
class ModalHost {
  readonly open = signal(false);
  readonly autofocusLast = signal(false);
  readonly title = 'Guardar como plantilla';
  closedCount = 0;
}

@Component({
  imports: [GenericDrawer],
  template: `
    <button type="button" id="opener" (click)="open.set(true)">Abrir</button>
    <generic-drawer [(open)]="open" title="Detalle" (closed)="closedCount = closedCount + 1">
      <input id="first" />
      <button type="button" id="last" [attr.autofocus]="autofocusLast() ? '' : null">
        Guardar
      </button>
    </generic-drawer>
  `,
})
class DrawerHost {
  readonly open = signal(false);
  readonly autofocusLast = signal(false);
  closedCount = 0;
}

@Component({
  imports: [GenericCourseModal],
  template: `
    <button type="button" id="opener" (click)="open.set(true)">Abrir</button>
    <generic-course-modal
      [(open)]="open"
      title="Programación IV"
      (closed)="closedCount = closedCount + 1"
    />
  `,
})
class CourseModalHost {
  readonly open = signal(false);
  closedCount = 0;
}

@Component({
  imports: [GenericModal, GenericInput],
  template: `
    <button type="button" id="opener" (click)="open.set(true)">Abrir</button>
    <generic-modal [(open)]="open" title="Guardar como plantilla">
      <button type="button">Ayuda</button>
      <generic-input label="Nombre" autofocus />
    </generic-modal>
  `,
})
class KitInputHost {
  readonly open = signal(false);
  closedCount = 0;
}

type Host = ModalHost | DrawerHost | CourseModalHost | KitInputHost;

describe('dialog focus', () => {
  let fixture: ComponentFixture<Host>;
  const query = <T extends HTMLElement>(selector: string) =>
    fixture.nativeElement.querySelector(selector) as T;
  const panel = () => query<HTMLElement>('[role="dialog"]');
  const focusables = () =>
    Array.from(panel().querySelectorAll<HTMLElement>('button, input')).filter(el => !el.hidden);
  const setup = (host: Type<Host>) => {
    fixture = TestBed.createComponent(host);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
  };
  const openFromOpener = async () => {
    query<HTMLButtonElement>('#opener').focus();
    query<HTMLButtonElement>('#opener').click();
    fixture.detectChanges();
    await fixture.whenStable();
  };
  const tab = (shift = false) => {
    const target = document.activeElement as HTMLElement;
    const event = new KeyboardEvent('keydown', {
      key: 'Tab',
      shiftKey: shift,
      bubbles: true,
      cancelable: true,
    });
    target.dispatchEvent(event);
    return event.defaultPrevented;
  };

  afterEach(() => fixture.nativeElement.remove());

  const hosts = [
    ['generic-modal', ModalHost],
    ['generic-drawer', DrawerHost],
    ['generic-course-modal', CourseModalHost],
  ] as const;

  it.each(hosts)('%s moves focus into the dialog when it opens', async (_, host) => {
    setup(host);
    await openFromOpener();
    expect(panel().contains(document.activeElement)).toBe(true);
  });

  it.each(hosts)('%s keeps Tab and Shift+Tab inside the dialog', async (_, host) => {
    setup(host);
    await openFromOpener();
    const first = focusables()[0];
    const last = focusables().at(-1)!;
    expect(first).not.toBe(last);

    last.focus();
    expect(tab()).toBe(true);
    expect(document.activeElement).toBe(first);

    first.focus();
    expect(tab(true)).toBe(true);
    expect(document.activeElement).toBe(last);
  });

  it.each(hosts)('%s returns focus to the opener when it closes', async (_, host) => {
    setup(host);
    await openFromOpener();
    (fixture.componentInstance as Host).open.set(false);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.activeElement).toBe(query('#opener'));
  });

  it.each(hosts)('%s ignores Escape while it is closed', (_, host) => {
    setup(host);
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    expect((fixture.componentInstance as Host).closedCount).toBe(0);
  });

  it.each([
    ['generic-modal', ModalHost],
    ['generic-drawer', DrawerHost],
  ] as const)('%s focuses the [autofocus] control when there is one', async (_, host) => {
    setup(host);
    (fixture.componentInstance as ModalHost | DrawerHost).autofocusLast.set(true);
    await openFromOpener();
    expect(document.activeElement).toBe(query('#last'));
  });

  it.each(hosts)('%s stops the page from scrolling while it is open', async (_, host) => {
    setup(host);
    document.body.style.overflow = 'auto';
    await openFromOpener();
    expect(document.body.style.overflow).toBe('hidden');

    (fixture.componentInstance as Host).open.set(false);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.body.style.overflow).toBe('auto');
    document.body.style.overflow = '';
  });

  it.each([
    ['generic-modal', GenericModal],
    ['generic-drawer', GenericDrawer],
  ] as const)('%s takes its accessible name from ariaLabel without a title', (_, component) => {
    const dialog = TestBed.createComponent<GenericModal | GenericDrawer>(component);
    dialog.componentRef.setInput('open', true);
    dialog.componentRef.setInput('ariaLabel', 'Filtros');
    dialog.detectChanges();
    const element = dialog.nativeElement.querySelector('[role="dialog"]') as HTMLElement;
    expect(element.getAttribute('aria-label')).toBe('Filtros');
    dialog.destroy();
  });

  it('focuses the field inside a kit component marked autofocus', async () => {
    setup(KitInputHost);
    await openFromOpener();
    expect(document.activeElement).toBe(query('generic-input input'));
  });

  describe('top-layer popover support', () => {
    interface PopoverProto {
      showPopover?: () => void;
      hidePopover?: () => void;
      matches: (selectors: string) => boolean;
    }

    /** JSDOM has no Popover API: stub it and track the open state `:popover-open` reports. */
    function stubPopover(show?: () => void) {
      let isOpen = false;
      const showSpy = vi.fn().mockImplementation(() => {
        show?.();
        isOpen = true;
      });
      const hideSpy = vi.fn().mockImplementation(() => {
        isOpen = false;
      });
      const proto = HTMLElement.prototype as PopoverProto;
      const original = {
        show: proto.showPopover,
        hide: proto.hidePopover,
        matches: proto.matches,
      };
      proto.showPopover = showSpy;
      proto.hidePopover = hideSpy;
      proto.matches = function (this: HTMLElement, selectors: string) {
        return selectors === ':popover-open' ? isOpen : original.matches.call(this, selectors);
      };
      const restore = () => {
        if (original.show) proto.showPopover = original.show;
        else delete proto.showPopover;
        if (original.hide) proto.hidePopover = original.hide;
        else delete proto.hidePopover;
        proto.matches = original.matches;
      };
      return { showSpy, hideSpy, restore };
    }

    it.each([
      ['generic-modal', ModalHost],
      ['generic-drawer', DrawerHost],
      ['generic-course-modal', CourseModalHost],
    ] as [string, Type<Host>][])(
      '%s declares popover="manual" in its template, not after the first render',
      async (_, host) => {
        setup(host);
        await openFromOpener();
        expect(query('.overlay')?.getAttribute('popover')).toBe('manual');
      },
    );

    it('shows the overlay in the top layer and hides it again on close', async () => {
      const { showSpy, hideSpy, restore } = stubPopover();
      try {
        setup(ModalHost);
        await openFromOpener();
        expect(showSpy).toHaveBeenCalledTimes(1);

        (fixture.componentInstance as ModalHost).open.set(false);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(hideSpy).toHaveBeenCalledTimes(1);
      } finally {
        restore();
      }
    });

    it('ignores an InvalidStateError from showPopover but not other errors', async () => {
      const { restore } = stubPopover(() => {
        throw new DOMException('already showing', 'InvalidStateError');
      });
      try {
        setup(ModalHost);
        await openFromOpener();
        expect(document.activeElement).toBe(panel());
      } finally {
        restore();
      }
    });
  });
});
