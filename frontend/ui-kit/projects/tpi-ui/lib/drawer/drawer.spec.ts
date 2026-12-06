import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericConfirmModal } from '../confirm-modal/confirm-modal';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericDrawer } from './drawer';

@Component({
  selector: 'generic-drawer-guard-host',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericDrawer, GenericConfirmModal],
  template: `
    <button id="trigger" type="button">Open</button>
    <generic-drawer [(open)]="open" [confirmClose]="true" title="Edit" (closeRequested)="ask()">
      <input id="field" />
    </generic-drawer>
    <generic-confirm-modal
      [(open)]="confirming"
      title="Discard?"
      destructive
      (confirmed)="open.set(false)"
    />
  `,
})
class GuardHost {
  readonly open = signal(false);
  readonly confirming = signal(false);
  ask(): void {
    this.confirming.set(true);
  }
}

const esc = () =>
  document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

function openDrawer() {
  const fixture = TestBed.createComponent(GenericDrawer);
  const closeRequested: number[] = [];
  const closed: number[] = [];
  fixture.componentInstance.closeRequested.subscribe(() => closeRequested.push(1));
  fixture.componentInstance.closed.subscribe(() => closed.push(1));
  fixture.componentInstance.open.set(true);
  fixture.detectChanges();
  return { fixture, drawer: fixture.componentInstance, closeRequested, closed };
}

describe('GenericDrawer', () => {
  it('closes by default on Esc, backdrop and X, emitting closeRequested then closed', () => {
    for (const trigger of ['esc', '.backdrop', '.tpi-icon-btn']) {
      const { fixture, drawer, closeRequested, closed } = openDrawer();
      if (trigger === 'esc') esc();
      else fixture.nativeElement.querySelector(trigger).click();
      expect(drawer.open()).toBe(false);
      expect(closeRequested.length).toBe(1);
      expect(closed.length).toBe(1);
      fixture.destroy();
    }
  });

  it('with confirmClose only emits closeRequested and keeps open untouched', () => {
    for (const trigger of ['esc', '.backdrop', '.tpi-icon-btn']) {
      const { fixture, drawer, closeRequested, closed } = openDrawer();
      fixture.componentRef.setInput('confirmClose', true);
      if (trigger === 'esc') esc();
      else fixture.nativeElement.querySelector(trigger).click();
      expect(drawer.open()).toBe(true);
      expect(closeRequested.length).toBe(1);
      expect(closed.length).toBe(0);
      fixture.destroy();
    }
  });

  it('beforeClose sync false vetoes and true closes', () => {
    const { fixture, drawer, closed } = openDrawer();
    fixture.componentRef.setInput('beforeClose', () => false);
    drawer.close();
    expect(drawer.open()).toBe(true);
    fixture.componentRef.setInput('beforeClose', () => true);
    drawer.close();
    expect(drawer.open()).toBe(false);
    expect(closed.length).toBe(1);
  });

  it('a late guard result never closes a reopened session', async () => {
    const { fixture, drawer, closed } = openDrawer();
    let resolve!: (value: boolean) => void;
    fixture.componentRef.setInput('beforeClose', () => new Promise<boolean>(r => (resolve = r)));
    drawer.close();
    drawer.open.set(false);
    drawer.open.set(true);
    resolve(true);
    await Promise.resolve();
    await Promise.resolve();
    expect(drawer.open()).toBe(true);
    expect(closed.length).toBe(0);
  });

  it('a newer close attempt supersedes a never-settling guard and a stale result', async () => {
    const { fixture, drawer, closeRequested, closed } = openDrawer();
    let resolveFirst!: (value: boolean) => void;
    let calls = 0;
    fixture.componentRef.setInput('beforeClose', () => {
      calls++;
      return calls === 1
        ? new Promise<boolean>(r => (resolveFirst = r))
        : Promise.resolve(calls === 3);
    });
    drawer.close();
    drawer.close();
    await Promise.resolve();
    await Promise.resolve();
    expect(drawer.open()).toBe(true);
    drawer.close();
    resolveFirst(false);
    await Promise.resolve();
    await Promise.resolve();
    expect(calls).toBe(3);
    expect(closeRequested.length).toBe(3);
    expect(drawer.open()).toBe(false);
    expect(closed.length).toBe(1);
  });

  it('Esc closes the topmost of two stacked drawers and ignores hidden modals', () => {
    const lower = openDrawer();
    const upper = openDrawer();
    document.body.append(lower.fixture.nativeElement, upper.fixture.nativeElement);
    // JSDOM has no Popover API, so a closed [popover] overlay would count as display:none here.
    document.querySelectorAll('.overlay').forEach(overlay => overlay.removeAttribute('popover'));
    const stale = document.createElement('div');
    stale.setAttribute('aria-modal', 'true');
    stale.hidden = true;
    document.body.append(stale);
    esc();
    expect(upper.drawer.open()).toBe(false);
    expect(lower.drawer.open()).toBe(true);
    upper.fixture.nativeElement.remove();
    esc();
    expect(lower.drawer.open()).toBe(false);
    stale.remove();
    lower.fixture.nativeElement.remove();
  });

  it('async beforeClose waits and discards stale results', async () => {
    const { fixture, drawer, closeRequested, closed } = openDrawer();
    let resolve!: (value: boolean) => void;
    let calls = 0;
    fixture.componentRef.setInput('beforeClose', () => {
      calls++;
      return new Promise<boolean>(r => (resolve = r));
    });
    drawer.close();
    expect(calls).toBe(1);
    expect(closeRequested.length).toBe(1);
    expect(drawer.open()).toBe(true);
    drawer.open.set(false);
    resolve(true);
    await Promise.resolve();
    await Promise.resolve();
    expect(closed.length).toBe(0);

    drawer.open.set(true);
    fixture.componentRef.setInput('beforeClose', () => Promise.resolve(false));
    drawer.close();
    await Promise.resolve();
    await Promise.resolve();
    expect(drawer.open()).toBe(true);
    fixture.componentRef.setInput('beforeClose', () => Promise.resolve(true));
    drawer.close();
    await Promise.resolve();
    await Promise.resolve();
    expect(drawer.open()).toBe(false);
    expect(closed.length).toBe(1);
  });

  describe('with a nested confirm modal', () => {
    async function setup() {
      const fixture = TestBed.createComponent(GuardHost);
      fixture.detectChanges();
      const trigger = fixture.nativeElement.querySelector('#trigger') as HTMLElement;
      trigger.focus();
      fixture.componentInstance.open.set(true);
      fixture.detectChanges();
      await fixture.whenStable();
      return { fixture, trigger, host: fixture.componentInstance };
    }
    const query = (f: { nativeElement: HTMLElement }, sel: string) =>
      f.nativeElement.querySelector(sel) as HTMLElement | null;

    it('Esc opens the confirm; a second Esc cancels only the modal and focus stays in the drawer', async () => {
      const { fixture, host } = await setup();
      esc();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(host.confirming()).toBe(true);
      expect(query(fixture, '[role="alertdialog"]')?.contains(document.activeElement)).toBe(true);

      esc();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(host.confirming()).toBe(false);
      expect(host.open()).toBe(true);
      expect(query(fixture, '[role="dialog"]')?.contains(document.activeElement)).toBe(true);
    });

    it('cancel button keeps the drawer open with focus inside it', async () => {
      const { fixture, host } = await setup();
      query(fixture, '.backdrop')!.click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(host.confirming()).toBe(true);
      const cancel = query(fixture, '[role="alertdialog"] button')!;
      cancel.click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(host.open()).toBe(true);
      expect(query(fixture, '[role="dialog"]')?.contains(document.activeElement)).toBe(true);
    });

    it('confirm closes the drawer and focus returns to the trigger', async () => {
      const { fixture, host, trigger } = await setup();
      query(fixture, '.tpi-icon-btn')!.click();
      fixture.detectChanges();
      await fixture.whenStable();
      const buttons = fixture.nativeElement.querySelectorAll('[role="alertdialog"] button');
      buttons[buttons.length - 1].click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(host.open()).toBe(false);
      expect(document.activeElement).toBe(trigger);
    });
  });

  it('applies the xl size class to the panel', () => {
    const fixture = TestBed.createComponent(GenericDrawer);
    fixture.componentRef.setInput('size', 'xl');
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.panel').classList).toContain('size-xl');
  });

  it('supports width input as preset token or custom CSS width expression on side panels', () => {
    const fixture = TestBed.createComponent(GenericDrawer);
    fixture.componentInstance.open.set(true);

    fixture.componentRef.setInput('width', 'lg');
    fixture.detectChanges();
    const panel: HTMLElement = fixture.nativeElement.querySelector('.panel');
    expect(panel.classList).toContain('size-lg');
    expect(panel.style.width).toBe('');

    fixture.componentRef.setInput('width', 'min(40vw, 720px)');
    fixture.detectChanges();
    expect(panel.style.width).toBe('min(40vw, 720px)');
    expect(panel.style.getPropertyValue('--drawer-width')).toBe('min(40vw, 720px)');

    fixture.componentRef.setInput('side', 'bottom');
    fixture.detectChanges();
    expect(panel.style.width).toBe('');
  });

  it('caps every side-panel width at the viewport, so phones get the full width', () => {
    const css = readFileSync('projects/tpi-ui/lib/drawer/drawer.css', 'utf8') as string;
    const widths = [...css.matchAll(/\.side-left\.size-(\w+) \{\s*width: (min\([^)]+\))/g)];
    expect(Object.fromEntries(widths.map(m => [m[1], m[2]]))).toEqual({
      sm: 'min(380px, 100vw)',
      lg: 'min(720px, 100vw)',
      xl: 'min(1080px, 100vw)',
    });
    expect(css).toContain('width: min(var(--drawer-width, 520px), 100vw)');
    expect(css).toContain('max-width: 100vw');
  });

  describe('non-modal (modal=false)', () => {
    @Component({
      selector: 'generic-drawer-nonmodal-host',
      changeDetection: ChangeDetectionStrategy.OnPush,
      imports: [GenericDrawer],
      template: `
        <button id="trigger" type="button">Open</button>
        <input id="page-field" />
        <generic-drawer [(open)]="open" [modal]="false" [push]="push()" title="Import">
          <input id="panel-field" />
          <button id="last" type="button">Last</button>
        </generic-drawer>
      `,
    })
    class NonModalHost {
      readonly open = signal(false);
      readonly push = signal(false);
    }

    async function setup() {
      const fixture = TestBed.createComponent(NonModalHost);
      fixture.detectChanges();
      const el: HTMLElement = fixture.nativeElement;
      const trigger = el.querySelector<HTMLElement>('#trigger')!;
      trigger.focus();
      fixture.componentInstance.open.set(true);
      fixture.detectChanges();
      await fixture.whenStable();
      return { fixture, el, trigger, host: fixture.componentInstance };
    }

    it('renders no backdrop and no aria-modal, but keeps the dialog name', async () => {
      const { el } = await setup();
      const panel = el.querySelector('.panel')!;
      expect(el.querySelector('.backdrop')).toBeNull();
      expect(panel.hasAttribute('aria-modal')).toBe(false);
      expect(panel.getAttribute('role')).toBe('dialog');
      expect(panel.getAttribute('aria-label')).toBe('Import');
      expect(el.querySelector('.overlay')!.classList).toContain('non-modal');
    });

    it('keeps the modal defaults when modal is not set', () => {
      const { fixture } = openDrawer();
      const el: HTMLElement = fixture.nativeElement;
      expect(el.querySelector('.backdrop')).not.toBeNull();
      expect(el.querySelector('.panel')!.getAttribute('aria-modal')).toBe('true');
      expect(el.querySelector('.overlay')!.classList).not.toContain('non-modal');
    });

    it('moves focus into the panel on open and back to the opener on close', async () => {
      const { fixture, el, trigger, host } = await setup();
      expect(el.querySelector('.panel')!.contains(document.activeElement)).toBe(true);
      host.open.set(false);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement).toBe(trigger);
    });

    it('does not trap Tab', async () => {
      const { el } = await setup();
      const last = el.querySelector<HTMLElement>('#last')!;
      last.focus();
      const tab = new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true });
      last.dispatchEvent(tab);
      expect(tab.defaultPrevented).toBe(false);
    });

    it('does not lock the page scroll', async () => {
      await setup();
      expect(document.body.style.overflow).not.toBe('hidden');
    });

    it('keeps the page in the tab order and not hidden from assistive tech', async () => {
      const { el } = await setup();
      const field = el.querySelector<HTMLElement>('#page-field')!;
      expect(field.tabIndex).toBe(0);
      expect(field.closest('[aria-hidden="true"], [inert]')).toBeNull();
    });

    it('closes with Escape and the close button, and ignores a handled Escape', async () => {
      const { fixture, el, host } = await setup();
      const handled = new KeyboardEvent('keydown', {
        key: 'Escape',
        bubbles: true,
        cancelable: true,
      });
      handled.preventDefault();
      document.dispatchEvent(handled);
      expect(host.open()).toBe(true);
      esc();
      expect(host.open()).toBe(false);
      // Let the host re-bind the closed state before reopening.
      fixture.detectChanges();
      await fixture.whenStable();

      host.open.set(true);
      fixture.detectChanges();
      await fixture.whenStable();
      el.querySelector<HTMLElement>('.tpi-icon-btn')!.click();
      expect(host.open()).toBe(false);
    });

    it('does not catch clicks meant for the page', () => {
      const css = readFileSync('projects/tpi-ui/lib/drawer/drawer.css', 'utf8') as string;
      expect(css).toMatch(/\.overlay\.non-modal\s*\{\s*pointer-events:\s*none/);
      expect(css).toMatch(/\.overlay\.non-modal \.panel\s*\{[^}]*pointer-events:\s*auto/);
    });

    it('turns the slide animation off with prefers-reduced-motion', () => {
      const css = readFileSync('projects/tpi-ui/lib/drawer/drawer.css', 'utf8') as string;
      expect(css).toMatch(
        /@media \(prefers-reduced-motion: reduce\)\s*\{\s*\.panel\s*\{\s*animation:\s*none/,
      );
    });

    it('publishes the panel size for the page only with push, and removes it on close', async () => {
      const { fixture, host } = await setup();
      const root = document.documentElement;
      expect(root.style.getPropertyValue('--tpi-drawer-inset-right')).toBe('');
      host.push.set(true);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(root.style.getPropertyValue('--tpi-drawer-inset-right')).toMatch(/^\d+(\.\d+)?px$/);
      host.open.set(false);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(root.style.getPropertyValue('--tpi-drawer-inset-right')).toBe('');
    });

    it('ignores push while modal', () => {
      const { fixture } = openDrawer();
      fixture.componentRef.setInput('push', true);
      fixture.detectChanges();
      expect(document.documentElement.style.getPropertyValue('--tpi-drawer-inset-right')).toBe('');
    });

    it('coordinates pushed insets across multiple drawer instances on the same side', async () => {
      @Component({
        selector: 'generic-drawer-multi-push-host',
        changeDetection: ChangeDetectionStrategy.OnPush,
        imports: [GenericDrawer],
        template: `
          <generic-drawer [(open)]="open1" [modal]="false" [push]="true" side="right" />
          <generic-drawer [(open)]="open2" [modal]="false" [push]="true" side="right" />
        `,
      })
      class MultiPushHost {
        readonly open1 = signal(false);
        readonly open2 = signal(false);
      }

      let panelWidth = 300;
      const origOffsetWidth = Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'offsetWidth');
      Object.defineProperty(HTMLElement.prototype, 'offsetWidth', {
        get() {
          return this.classList?.contains('panel')
            ? panelWidth
            : (origOffsetWidth?.get?.call(this) ?? 0);
        },
        configurable: true,
      });

      try {
        const fixture = TestBed.createComponent(MultiPushHost);
        const root = document.documentElement;

        // Open first drawer (300px)
        fixture.componentInstance.open1.set(true);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(root.style.getPropertyValue('--tpi-drawer-inset-right')).toBe('300px');

        // Open second drawer with larger width (500px)
        panelWidth = 500;
        fixture.componentInstance.open2.set(true);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(root.style.getPropertyValue('--tpi-drawer-inset-right')).toBe('500px');

        // Closing the wider drawer must fall back to the first drawer's inset (300px)
        fixture.componentInstance.open2.set(false);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(root.style.getPropertyValue('--tpi-drawer-inset-right')).toBe('300px');

        // Closing the remaining drawer removes the property
        fixture.componentInstance.open1.set(false);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(root.style.getPropertyValue('--tpi-drawer-inset-right')).toBe('');
      } finally {
        if (origOffsetWidth) {
          Object.defineProperty(HTMLElement.prototype, 'offsetWidth', origOffsetWidth);
        } else {
          Reflect.deleteProperty(HTMLElement.prototype, 'offsetWidth');
        }
      }
    });
  });

  describe('--tpi-drawer-* custom properties', () => {
    const read = (path: string) => readFileSync(`projects/tpi-ui/lib/${path}`, 'utf8') as string;
    const rule = (css: string, selector: string) =>
      css.match(new RegExp(`(?:^|\\n)${selector.replace(/[.[\]]/g, '\\$&')} \\{([^}]*)\\}`))?.[1] ??
      '';

    it('keeps the current look as the fallback of every property', () => {
      const kit = read('styles/kit.css');
      const body = rule(kit, '.tpi-drawer-body');
      expect(body).toContain('padding: var(--tpi-drawer-body-padding, 20px 22px)');
      expect(body).toContain('gap: var(--tpi-drawer-body-gap, 18px)');
      const foot = rule(kit, '.tpi-drawer-foot');
      expect(foot).toContain('min-height: var(--tpi-drawer-foot-min-height, auto)');
      expect(foot).toContain('align-items: var(--tpi-drawer-foot-align, normal)');
      expect(rule(kit, '.tpi-drawer-head h2')).toContain(
        'line-height: var(--tpi-drawer-title-line-height, inherit)',
      );
      const subtitle = rule(kit, '.tpi-drawer-head p');
      expect(subtitle).toContain('color: var(--tpi-drawer-subtitle-color, var(--text-muted))');
      expect(subtitle).toContain('line-height: var(--tpi-drawer-subtitle-line-height, inherit)');
      const css = read('drawer/drawer.css');
      const backdrop = rule(css, '.backdrop');
      expect(backdrop).toContain('background: var(--tpi-drawer-backdrop, var(--tpi-overlay))');
      expect(backdrop).toContain('backdrop-filter: var(--tpi-drawer-backdrop-filter, blur(3px))');
      expect(rule(css, '.panel')).toContain('box-shadow: var(--tpi-drawer-shadow, none)');
      expect(rule(css, '.overlay.non-modal .panel')).toContain(
        'box-shadow: var(--tpi-drawer-shadow, var(--shadow-card))',
      );
    });

    it('draws every styled part inside the drawer host, so the properties reach them', () => {
      const { fixture } = openDrawer();
      fixture.componentRef.setInput('title', 'Movimientos');
      fixture.componentRef.setInput('subtitle', 'Últimos cambios');
      fixture.detectChanges();
      const host: HTMLElement = fixture.nativeElement;
      for (const part of [
        '.backdrop',
        '.panel',
        '.tpi-drawer-head h2',
        '.tpi-drawer-head p',
        '.tpi-drawer-body',
        '.tpi-drawer-foot',
      ]) {
        expect(host.querySelector(part), part).toBeTruthy();
      }
    });
  });
});
