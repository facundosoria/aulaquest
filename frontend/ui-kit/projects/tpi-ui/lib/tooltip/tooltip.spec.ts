import { By } from '@angular/platform-browser';
import { Component, signal, Type } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericDrawer } from '../drawer/drawer';
import { GenericModal } from '../modal/modal';
import { GenericTooltip } from './tooltip';

@Component({
  imports: [GenericTooltip],
  template: `
    <generic-tooltip text="Identificador técnico">
      <button type="button" aria-describedby="existing-hint">Autor</button>
    </generic-tooltip>
    <generic-tooltip text="Solo ícono" aria-describedby="host-hint"><span>i</span></generic-tooltip>
    <generic-tooltip text="Acciones">
      <button type="button">Editar</button>
      <button type="button">Borrar</button>
    </generic-tooltip>
  `,
})
class PlainHost {}

@Component({
  imports: [GenericTooltip, GenericModal],
  template: `
    <generic-modal [(open)]="open" title="Historial">
      <generic-tooltip text="Identificador técnico">
        <button type="button">Autor</button>
      </generic-tooltip>
    </generic-modal>
  `,
})
class ModalHost {
  readonly open = signal(true);
}

@Component({
  imports: [GenericTooltip, GenericDrawer],
  template: `
    <generic-drawer [(open)]="open" title="Detalle">
      <generic-tooltip text="Identificador técnico">
        <button type="button">Autor</button>
      </generic-tooltip>
    </generic-drawer>
  `,
})
class DrawerHost {
  readonly open = signal(true);
}

@Component({
  imports: [GenericTooltip],
  template: `
    <generic-tooltip text="Tienda" [describe]="false">
      <button type="button" aria-describedby="existing-hint">Tienda</button>
    </generic-tooltip>
  `,
})
class UndescribedHost {}

describe('GenericTooltip', () => {
  let fixture: ComponentFixture<object>;
  const setup = (host: Type<object>) => {
    fixture = TestBed.createComponent(host);
    fixture.detectChanges();
  };
  const tooltipHost = (index = 0) =>
    fixture.nativeElement.querySelectorAll('generic-tooltip')[index] as HTMLElement;
  const trigger = () => tooltipHost().querySelector('button') as HTMLElement;
  const bubble = (index = 0) =>
    document.getElementById(
      fixture.debugElement.queryAll(By.directive(GenericTooltip))[index].componentInstance
        .tooltipId,
    );
  const escape = (target: EventTarget) => {
    const event = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true });
    target.dispatchEvent(event);
    fixture.detectChanges();
  };
  const hover = (on: boolean, index = 0) => {
    tooltipHost(index).dispatchEvent(new MouseEvent(on ? 'mouseenter' : 'mouseleave'));
    fixture.detectChanges();
  };
  const focusTrigger = () => {
    trigger().focus();
    fixture.detectChanges();
  };

  afterEach(() => (document.activeElement as HTMLElement | null)?.blur());

  it('hides a focused tooltip on Escape, keeps focus, and shows it again on the next focus', () => {
    setup(PlainHost);
    focusTrigger();
    expect(bubble()).not.toBeNull();

    escape(trigger());
    expect(bubble()).toBeNull();
    expect(document.activeElement).toBe(trigger());

    trigger().blur();
    focusTrigger();
    expect(bubble()).not.toBeNull();
  });

  const press = (target: HTMLElement, pointerType: string) => {
    target.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, pointerType }));
  };
  const release = () => {
    document.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, pointerType: 'mouse' }));
  };

  it('does not keep the tooltip open for focus that came from a mouse press', () => {
    setup(PlainHost);
    // A mouse press fires pointerdown and then focuses the control, in that order.
    hover(true);
    press(trigger(), 'mouse');
    focusTrigger();
    release();
    expect(bubble()).not.toBeNull();

    // The pointer leaves while the control keeps focus: nothing should hold the bubble open.
    hover(false);
    expect(document.activeElement).toBe(trigger());
    expect(bubble()).toBeNull();
  });

  it('still opens the tooltip with the focus a touch tap gives, since touch cannot hover', () => {
    setup(PlainHost);
    tooltipHost().dispatchEvent(new PointerEvent('pointerenter', { pointerType: 'touch' }));
    press(trigger(), 'touch');
    focusTrigger();
    expect(bubble()).not.toBeNull();
  });

  it('opens with keyboard focus after a press that focused nothing', () => {
    setup(PlainHost);
    hover(true);
    press(tooltipHost().querySelector('button') as HTMLElement, 'mouse');
    release();
    hover(false);
    focusTrigger();
    expect(bubble()).not.toBeNull();
  });

  it('opens with keyboard focus when a key is pressed before the focus arrives', () => {
    setup(PlainHost);
    hover(true);
    press(trigger(), 'mouse');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', bubbles: true }));
    focusTrigger();
    expect(bubble()).not.toBeNull();
  });

  it('lets a mouse press on a second control of the same tooltip close it when the pointer leaves', () => {
    setup(PlainHost);
    const [edit, remove] = [...tooltipHost(2).querySelectorAll('button')] as HTMLElement[];
    edit.focus();
    fixture.detectChanges();
    expect(bubble(2)).not.toBeNull();

    hover(true, 2);
    press(remove, 'mouse');
    remove.focus();
    release();
    hover(false, 2);
    expect(document.activeElement).toBe(remove);
    expect(bubble(2)).toBeNull();
  });

  it('does not reopen when the browser hands the focus back after the window is activated again', () => {
    setup(PlainHost);
    hover(true);
    press(trigger(), 'mouse');
    focusTrigger();
    release();
    hover(false);
    expect(bubble()).toBeNull();

    // Leaving the window blurs the active element and coming back focuses it again, with no press.
    trigger().blur();
    focusTrigger();
    expect(document.activeElement).toBe(trigger());
    expect(bubble()).toBeNull();
  });

  it('opens with keyboard focus on the same control once a key was pressed after the press', () => {
    setup(PlainHost);
    hover(true);
    press(trigger(), 'mouse');
    focusTrigger();
    release();
    hover(false);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    trigger().blur();
    focusTrigger();
    expect(bubble()).not.toBeNull();
  });

  it('keeps ignoring the regained focus when only a modifier key (Alt+Tab) was pressed', () => {
    setup(PlainHost);
    hover(true);
    press(trigger(), 'mouse');
    focusTrigger();
    release();
    hover(false);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Alt', bubbles: true }));
    trigger().blur();
    focusTrigger();
    expect(bubble()).toBeNull();
  });

  it('forgets the pointer focus when the press was elsewhere in the page', () => {
    setup(PlainHost);
    hover(true);
    press(trigger(), 'mouse');
    focusTrigger();
    release();
    hover(false);

    document.body.dispatchEvent(
      new PointerEvent('pointerdown', { bubbles: true, pointerType: 'mouse' }),
    );
    trigger().blur();
    focusTrigger();
    expect(bubble()).not.toBeNull();
  });

  it('treats a pen like a mouse only while it hovers the tooltip', () => {
    setup(PlainHost);
    hover(true);
    press(trigger(), 'pen');
    focusTrigger();
    release();
    hover(false);
    expect(bubble()).toBeNull();
  });

  it('opens the tooltip with the focus of a pen that cannot hover', () => {
    setup(PlainHost);
    // No mouseenter before the press: the pen did not hover the host.
    press(trigger(), 'pen');
    focusTrigger();
    release();
    expect(bubble()).not.toBeNull();
  });

  it('ends the pointer focus mark when the press lands on a control that already had the focus', () => {
    setup(PlainHost);
    focusTrigger();
    hover(true);
    press(trigger(), 'mouse');
    release();
    hover(false);
    // No focusin came with the press, so the mark ended with the release and the focus stays keyboard.
    expect(bubble()).not.toBeNull();
    trigger().blur();
    focusTrigger();
    expect(bubble()).not.toBeNull();
  });

  it('removes every document listener it added for a press when destroyed in the middle of it', () => {
    setup(PlainHost);
    hover(true);
    const added = vi.spyOn(document, 'addEventListener');
    const removed = vi.spyOn(document, 'removeEventListener');
    press(trigger(), 'mouse');
    focusTrigger();
    const pairs = (spy: typeof added) =>
      spy.mock.calls
        .filter(([type]) => ['pointerup', 'pointercancel', 'keydown', 'pointerdown'].includes(type))
        .map(([type, listener]) => [type, listener] as const);
    const addedByPress = pairs(added);
    expect(addedByPress.length).toBeGreaterThan(0);

    fixture.destroy();
    const removedOnDestroy = pairs(removed);
    for (const [type, listener] of addedByPress) {
      expect(removedOnDestroy.some(([t, l]) => t === type && l === listener)).toBe(true);
    }
    added.mockRestore();
    removed.mockRestore();
  });

  it('forgets the pointer focus when the focus moves to another control of the same tooltip', () => {
    setup(PlainHost);
    const [edit, remove] = [...tooltipHost(2).querySelectorAll('button')] as HTMLElement[];
    hover(true, 2);
    press(edit, 'mouse');
    edit.focus();
    release();
    hover(false, 2);
    expect(bubble(2)).toBeNull();

    // The focus moves on by code, then the window is activated again and the browser focuses the
    // first control with no related target: that is no longer the focus the press gave.
    remove.focus();
    fixture.detectChanges();
    remove.blur();
    edit.focus();
    fixture.detectChanges();
    expect(bubble(2)).not.toBeNull();
  });

  it('describes the control a mouse press focused, not the tooltip host', () => {
    setup(PlainHost);
    hover(true);
    press(trigger(), 'mouse');
    focusTrigger();
    release();
    expect(trigger().getAttribute('aria-describedby')).toContain(
      fixture.debugElement.queryAll(By.directive(GenericTooltip))[0].componentInstance.tooltipId,
    );
  });

  it('leaves an Escape that the focused element already handled alone', () => {
    setup(PlainHost);
    trigger().addEventListener('keydown', event => event.preventDefault());
    focusTrigger();

    escape(trigger());
    expect(bubble()).not.toBeNull();
  });

  it('hides a hover-only tooltip on Escape without swallowing the key', () => {
    setup(PlainHost);
    let reachedDocument = false;
    const listener = () => (reachedDocument = true);
    document.addEventListener('keydown', listener);
    hover(true);
    expect(bubble()).not.toBeNull();

    escape(document.body);
    document.removeEventListener('keydown', listener);
    expect(bubble()).toBeNull();
    expect(reachedDocument).toBe(true);

    hover(false);
    hover(true);
    expect(bubble()).not.toBeNull();
  });

  it.each([
    ['generic-modal', ModalHost],
    ['generic-drawer', DrawerHost],
  ] as const)(
    'does not close the surrounding %s with the Escape that hides a focused tooltip',
    (_, host) => {
      setup(host);
      const open = (fixture.componentInstance as ModalHost | DrawerHost).open;
      focusTrigger();

      escape(trigger());
      expect(open()).toBe(true);

      escape(trigger());
      expect(open()).toBe(false);
    },
  );

  it('describes the focused element and keeps its own description', () => {
    setup(PlainHost);
    focusTrigger();
    const id = bubble()!.id;
    expect(trigger().getAttribute('aria-describedby')!.split(' ')).toEqual(['existing-hint', id]);
    expect(tooltipHost().hasAttribute('aria-describedby')).toBe(false);

    trigger().blur();
    fixture.detectChanges();
    expect(trigger().getAttribute('aria-describedby')).toBe('existing-hint');
  });

  it('leaves aria-describedby untouched with describe set to false', () => {
    setup(UndescribedHost);
    focusTrigger();
    expect(bubble()?.textContent?.trim()).toBe('Tienda');
    expect(trigger().getAttribute('aria-describedby')).toBe('existing-hint');
    expect(tooltipHost().hasAttribute('aria-describedby')).toBe(false);
  });

  it('describes the host when nothing inside it has focus, keeping its own description', () => {
    setup(PlainHost);
    hover(true, 1);
    expect(tooltipHost(1).getAttribute('aria-describedby')).toBe(`host-hint ${bubble(1)!.id}`);

    hover(false, 1);
    expect(tooltipHost(1).getAttribute('aria-describedby')).toBe('host-hint');
  });

  it('takes the id out of aria-describedby when Escape hides it', () => {
    setup(PlainHost);
    focusTrigger();
    escape(trigger());
    expect(trigger().getAttribute('aria-describedby')).toBe('existing-hint');
  });

  it('shows again when focus arrives after an Escape pressed while hovering', () => {
    setup(PlainHost);
    hover(true);
    escape(document.body);
    expect(bubble()).toBeNull();

    focusTrigger();
    expect(bubble()).not.toBeNull();
    expect(trigger().getAttribute('aria-describedby')).toContain(bubble()!.id);
  });

  it('stays hidden while focus moves between controls inside the same tooltip', () => {
    setup(PlainHost);
    const [edit, remove] = Array.from(tooltipHost(2).querySelectorAll('button')) as HTMLElement[];
    edit.focus();
    fixture.detectChanges();
    escape(edit);
    expect(bubble(2)).toBeNull();

    remove.focus();
    fixture.detectChanges();
    expect(bubble(2)).toBeNull();
  });

  it('lets the pointer onto the bubble only while a mouse is hovering it', () => {
    setup(PlainHost);
    const enterWith = (pointerType: string) => {
      tooltipHost().dispatchEvent(Object.assign(new Event('pointerenter'), { pointerType }));
      hover(true);
    };
    focusTrigger();
    const style = () => getComputedStyle(bubble()!);
    // Guard: the component styles are applied, so pointer-events below is the component's value.
    expect(style().position).toBe('relative');
    expect(style().pointerEvents).toBe('none');

    enterWith('touch');
    expect(style().pointerEvents).toBe('none');

    hover(false);
    enterWith('mouse');
    expect(style().pointerEvents).toBe('auto');
  });

  it('ignores emulated hover from touch pointers', () => {
    setup(PlainHost);
    tooltipHost().dispatchEvent(Object.assign(new Event('pointerenter'), { pointerType: 'touch' }));
    hover(true);
    expect(bubble()).toBeNull();
  });

  it('still shows on hover with a pen, which can hover like a mouse', () => {
    setup(PlainHost);
    tooltipHost().dispatchEvent(Object.assign(new Event('pointerenter'), { pointerType: 'pen' }));
    hover(true);
    expect(bubble()).not.toBeNull();
  });
});
