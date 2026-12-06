import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericAccountMenu } from '../account-menu/account-menu';
import { GenericAppShell, GenericShellItemIcon } from './app-shell';
import { GenericShellItem } from './app-shell.models';

const ITEMS: GenericShellItem[] = [
  { id: 'courses', label: 'Mis cursos', icon: 'book', href: '/cursos' },
  { id: 'store', label: 'Tienda', icon: 'store' },
];
const SECONDARY: GenericShellItem[] = [
  { id: 'help', label: 'Ayuda', icon: 'chat', href: '/ayuda' },
];

function setup(inputs: Record<string, unknown> = {}) {
  const fixture = TestBed.createComponent(GenericAppShell);
  fixture.componentRef.setInput('items', ITEMS);
  fixture.componentRef.setInput('secondaryItems', SECONDARY);
  for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
  fixture.detectChanges();
  const el = fixture.nativeElement as HTMLElement;
  return { fixture, el, shell: fixture.componentInstance };
}

const fold = (el: HTMLElement) => el.querySelector('.shell-fold') as HTMLButtonElement;
const rail = (el: HTMLElement) => el.querySelector('.shell-rail') as HTMLElement;

describe('GenericAppShell', () => {
  it('renders a labelled nav with primary and secondary items and marks the active one', () => {
    const { el, fixture } = setup({ activeId: 'courses' });
    const nav = el.querySelector('nav') as HTMLElement;
    expect(nav.getAttribute('aria-label')).toBe('Navegación principal');
    const entries = [...nav.querySelectorAll('.shell-item')] as HTMLElement[];
    expect(entries.map(e => e.textContent?.trim())).toEqual(['Mis cursos', 'Tienda', 'Ayuda']);
    expect(entries[0].getAttribute('aria-current')).toBe('page');
    expect(entries[1].getAttribute('aria-current')).toBeNull();
    expect(el.querySelectorAll('.shell-secondary .shell-item')).toHaveLength(1);
    fixture.componentRef.setInput('navLabel', 'Main');
    fixture.detectChanges();
    expect(nav.getAttribute('aria-label')).toBe('Main');
  });

  it('keeps each label as the accessible name while collapsed and shows a tooltip only then', () => {
    const { el, fixture, shell } = setup();
    const labels = () => [...el.querySelectorAll('.shell-label')] as HTMLElement[];
    const tips = () => [...el.querySelectorAll('generic-tooltip')] as HTMLElement[];
    expect(shell.expanded()).toBe(false);
    expect(
      ([...el.querySelectorAll('.shell-item')] as HTMLElement[]).map(e => e.textContent?.trim()),
    ).toEqual(['Mis cursos', 'Tienda', 'Ayuda']);
    expect(labels().every(l => l.classList.contains('tpi-sr-only'))).toBe(true);
    tips()[1].dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();
    expect(document.querySelector('[role="tooltip"]')?.textContent?.trim()).toBe('Tienda');
    // The tooltip repeats the accessible name, so it is not added as a description.
    expect(el.querySelectorAll('.shell-item')[1].hasAttribute('aria-describedby')).toBe(false);
    tips()[1].dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    shell.expanded.set(true);
    fixture.detectChanges();
    expect(labels().some(l => l.classList.contains('tpi-sr-only'))).toBe(false);
    tips()[1].dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();
    expect(document.querySelector('[role="tooltip"]')).toBeNull();
  });

  it('renders links for items with an href and buttons for the rest', () => {
    const { el } = setup();
    const entries = [...el.querySelectorAll('.shell-item')] as HTMLElement[];
    expect(entries[0].tagName).toBe('A');
    expect(entries[0].getAttribute('href')).toBe('/cursos');
    expect(entries[1].tagName).toBe('BUTTON');
  });

  it('is collapsed by default and the fold button toggles the expanded model', () => {
    const { el, fixture, shell } = setup();
    expect(shell.expanded()).toBe(false);
    expect(fold(el).getAttribute('aria-expanded')).toBe('false');
    expect(rail(el).classList.contains('is-expanded')).toBe(false);
    fold(el).click();
    fixture.detectChanges();
    expect(shell.expanded()).toBe(true);
    expect(rail(el).classList.contains('is-expanded')).toBe(true);
    expect(fold(el).getAttribute('aria-expanded')).toBe('true');
    fold(el).click();
    fixture.detectChanges();
    expect(shell.expanded()).toBe(false);
  });

  it('collapses on Escape and ignores Escape while collapsed', () => {
    const { el, fixture, shell } = setup({ expanded: true });
    expect(rail(el).classList.contains('is-expanded')).toBe(true);
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(shell.expanded()).toBe(false);
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    expect(shell.expanded()).toBe(false);
  });

  it('collapses on a click outside the rail but not inside it', () => {
    const { el, fixture, shell } = setup({ expanded: true });
    document.body.appendChild(el);
    rail(el)
      .querySelector('nav')
      ?.dispatchEvent(new MouseEvent('pointerdown', { bubbles: true }));
    expect(shell.expanded()).toBe(true);
    (el.querySelector('.shell-panel') as HTMLElement).dispatchEvent(
      new MouseEvent('pointerdown', { bubbles: true }),
    );
    fixture.detectChanges();
    expect(shell.expanded()).toBe(false);
    el.remove();
  });

  it('keeps a single fold button, whose label and glyph follow the state', () => {
    const { el, fixture } = setup();
    expect(el.querySelectorAll('.shell-fold')).toHaveLength(1);
    expect(fold(el).getAttribute('aria-label')).toBe('Expandir navegación');
    expect(fold(el).textContent?.trim()).toBe('»');
    fixture.componentRef.setInput('expanded', true);
    fixture.detectChanges();
    expect(el.querySelectorAll('.shell-fold')).toHaveLength(1);
    expect(fold(el).getAttribute('aria-label')).toBe('Plegar navegación');
    expect(fold(el).textContent?.trim()).toBe('«');
  });

  describe('focus', () => {
    it('keeps focus on the same fold element across keyboard toggles', () => {
      const { el, fixture, shell } = setup();
      document.body.appendChild(el);
      const button = fold(el);
      button.focus();
      button.click();
      fixture.detectChanges();
      expect(shell.expanded()).toBe(true);
      expect(fold(el)).toBe(button);
      expect(document.activeElement).toBe(button);
      button.click();
      fixture.detectChanges();
      expect(shell.expanded()).toBe(false);
      expect(fold(el)).toBe(button);
      expect(document.activeElement).toBe(button);
      el.remove();
    });

    it('returns focus to the fold button on Escape only when it was inside the rail', () => {
      const { el, fixture, shell } = setup({ expanded: true });
      document.body.appendChild(el);
      const outside = document.createElement('button');
      document.body.appendChild(outside);
      (el.querySelector('.shell-item') as HTMLElement).focus();
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      fixture.detectChanges();
      expect(shell.expanded()).toBe(false);
      expect(document.activeElement).toBe(fold(el));
      shell.expanded.set(true);
      fixture.detectChanges();
      outside.focus();
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      fixture.detectChanges();
      expect(shell.expanded()).toBe(false);
      expect(document.activeElement).toBe(outside);
      el.remove();
      outside.remove();
    });

    it('leaves focus alone on an outside click', () => {
      const { el, fixture, shell } = setup({ expanded: true });
      document.body.appendChild(el);
      const outside = document.createElement('button');
      document.body.appendChild(outside);
      fold(el).focus();
      outside.focus();
      outside.dispatchEvent(new MouseEvent('pointerdown', { bubbles: true }));
      fixture.detectChanges();
      expect(shell.expanded()).toBe(false);
      expect(document.activeElement).toBe(outside);
      el.remove();
      outside.remove();
    });
  });

  it('stays open after the real fold click and closes on a later outside click', () => {
    // The click is judged by its composed path at dispatch time. With `contains(event.target)` a
    // target detached by the re-render before the event reaches `document` counts as outside.
    const { el, fixture, shell } = setup();
    document.body.appendChild(el);
    fold(el).click();
    fixture.detectChanges();
    expect(shell.expanded()).toBe(true);
    (el.querySelector('.shell-panel') as HTMLElement).dispatchEvent(
      new MouseEvent('pointerdown', { bubbles: true }),
    );
    fixture.detectChanges();
    expect(shell.expanded()).toBe(false);
    el.remove();
  });

  it('can be opened by an external control without collapsing in the same click', () => {
    const { el, fixture, shell } = setup();
    document.body.appendChild(el);
    const opener = document.createElement('button');
    opener.addEventListener('click', () => shell.expanded.set(true));
    document.body.appendChild(opener);
    opener.dispatchEvent(new MouseEvent('pointerdown', { bubbles: true }));
    opener.click();
    fixture.detectChanges();
    expect(shell.expanded()).toBe(true);
    el.remove();
    opener.remove();
  });

  it('ignores Escape that targets the header or was already handled', () => {
    const { el, fixture, shell } = setup({ expanded: true });
    document.body.appendChild(el);
    const inHeader = el.querySelector('.shell-header button') as HTMLElement;
    inHeader.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(shell.expanded()).toBe(true);
    const handled = new KeyboardEvent('keydown', {
      key: 'Escape',
      bubbles: true,
      cancelable: true,
    });
    handled.preventDefault();
    document.body.dispatchEvent(handled);
    fixture.detectChanges();
    expect(shell.expanded()).toBe(true);
    el.remove();
  });

  it('still emits itemSelected for button items on a modifier click', () => {
    const { el, shell } = setup();
    const selected = vi.fn();
    shell.itemSelected.subscribe(selected);
    const button = el.querySelector('button.shell-item') as HTMLElement;
    button.dispatchEvent(new MouseEvent('click', { bubbles: true, ctrlKey: true }));
    expect(selected).toHaveBeenCalledWith(ITEMS[1]);
  });

  it('does not nest landmarks: the consumer owns main, the rail is only a nav', () => {
    const { el } = setup();
    expect(el.querySelector('main, aside')).toBeNull();
    expect(el.querySelectorAll('nav')).toHaveLength(1);
  });

  it('emits the selected item and collapses the floating panel', () => {
    const { el, fixture, shell } = setup({ expanded: true });
    const selected = vi.fn();
    shell.itemSelected.subscribe(selected);
    (el.querySelectorAll('.shell-item')[1] as HTMLElement).click();
    fixture.detectChanges();
    expect(selected).toHaveBeenCalledWith(ITEMS[1]);
    expect(shell.expanded()).toBe(false);
  });

  it('lets the consumer take over navigation and respects modifier clicks', () => {
    const { el, fixture, shell } = setup({ nativeNavigation: false });
    const selected = vi.fn();
    shell.itemSelected.subscribe(selected);
    const link = el.querySelector('a.shell-item') as HTMLAnchorElement;
    const plain = new MouseEvent('click', { bubbles: true, cancelable: true });
    link.dispatchEvent(plain);
    expect(plain.defaultPrevented).toBe(true);
    const ctrl = new MouseEvent('click', { bubbles: true, cancelable: true, ctrlKey: true });
    link.dispatchEvent(ctrl);
    expect(ctrl.defaultPrevented).toBe(false);
    expect(selected).toHaveBeenCalledTimes(1);
    fixture.componentRef.setInput('nativeNavigation', true);
    fixture.detectChanges();
    const native = new MouseEvent('click', { bubbles: true, cancelable: true });
    link.dispatchEvent(native);
    expect(native.defaultPrevented).toBe(false);
  });

  it('renders the default bell and account buttons and emits their outputs', () => {
    const { el, fixture, shell } = setup({ accountInitials: 'NA' });
    const bell = vi.fn();
    const account = vi.fn();
    shell.notificationsClick.subscribe(bell);
    shell.accountClick.subscribe(account);
    const buttons = [...el.querySelectorAll('.shell-header button')] as HTMLButtonElement[];
    expect(buttons[0].getAttribute('aria-label')).toBe('Notificaciones');
    expect(buttons[1].getAttribute('aria-label')).toBe('Cuenta');
    expect(buttons[1].textContent?.trim()).toBe('NA');
    buttons[0].click();
    buttons[1].click();
    fixture.detectChanges();
    expect(bell).toHaveBeenCalledTimes(1);
    expect(account).toHaveBeenCalledTimes(1);
  });

  describe('header counters', () => {
    const headerButtons = (el: HTMLElement) =>
      [...el.querySelectorAll('.shell-actions > button')] as HTMLButtonElement[];
    const badge = (button: HTMLElement) => button.querySelector('.shell-count');

    it('keeps the bell visible without a counter and hides the messages button by default', () => {
      const { el } = setup();
      const [bell] = headerButtons(el);
      expect(bell.getAttribute('aria-label')).toBe('Notificaciones');
      expect(badge(bell)).toBeNull();
      expect(el.querySelector('.shell-messages')).toBeNull();
    });

    it('shows the unread count on the bell, in its name, and caps it at 99+', () => {
      const { el, fixture } = setup({ notifications: 6 });
      const bell = headerButtons(el)[0];
      expect(badge(bell)?.textContent?.trim()).toBe('6');
      expect(bell.getAttribute('aria-label')).toBe('Notificaciones, 6 sin leer');
      fixture.componentRef.setInput('notifications', 120);
      fixture.detectChanges();
      expect(badge(bell)?.textContent?.trim()).toBe('99+');
      expect(bell.getAttribute('aria-label')).toBe('Notificaciones, 99+ sin leer');
      fixture.componentRef.setInput('notifications', 0);
      fixture.detectChanges();
      expect(badge(bell)).toBeNull();
      expect(bell.getAttribute('aria-label')).toBe('Notificaciones');
    });

    it('renders the messages button before the bell when messages is not null', () => {
      const { el, fixture, shell } = setup({ messages: 0 });
      const clicked = vi.fn();
      shell.messagesClick.subscribe(clicked);
      const [messages, bell] = headerButtons(el);
      expect(messages.classList.contains('shell-messages')).toBe(true);
      expect(messages.getAttribute('aria-label')).toBe('Mensajes');
      expect(badge(messages)).toBeNull();
      expect(bell.getAttribute('aria-label')).toBe('Notificaciones');
      messages.click();
      expect(clicked).toHaveBeenCalledTimes(1);
      fixture.componentRef.setInput('messages', 3);
      fixture.detectChanges();
      expect(badge(messages)?.textContent?.trim()).toBe('3');
      expect(messages.getAttribute('aria-label')).toBe('Mensajes, 3 sin leer');
    });

    it('takes the labels from inputs', () => {
      const { el } = setup({
        notifications: 2,
        messages: 1,
        notificationsLabel: 'Alerts',
        messagesLabel: 'Chat',
        unreadLabel: 'unread',
      });
      const [messages, bell] = headerButtons(el);
      expect(messages.getAttribute('aria-label')).toBe('Chat, 1 unread');
      expect(bell.getAttribute('aria-label')).toBe('Alerts, 2 unread');
    });

    it('lets a projected account menu replace the default account button', () => {
      @Component({
        imports: [GenericAppShell, GenericAccountMenu],
        template: `
          <generic-app-shell>
            <generic-account-menu shellAccount [user]="user"
              ><a href="#">Perfil</a></generic-account-menu
            >
          </generic-app-shell>
        `,
      })
      class Host {
        user = { name: 'Ada Lovelace', role: 'Profesor', initials: 'AL' };
      }
      const fixture = TestBed.createComponent(Host);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;
      expect(el.querySelector('.shell-header generic-account-menu')).not.toBeNull();
      expect(el.querySelector('.shell-avatar')).toBeNull();
    });
  });

  it('keeps the fold button first in the rail tab order in both states', () => {
    const { el, fixture } = setup();
    const firstFocusable = () => rail(el).querySelector('button, a');
    expect(firstFocusable()).toBe(fold(el));
    fixture.componentRef.setInput('expanded', true);
    fixture.detectChanges();
    expect(firstFocusable()).toBe(fold(el));
  });

  it('separates secondary items by position only, without a divider line or separator node', () => {
    const { el, fixture } = setup();
    expect(el.querySelector('.shell-secondary')).not.toBeNull();
    expect(el.querySelectorAll('[role="separator"], hr')).toHaveLength(0);
    const css = readFileSync('projects/tpi-ui/lib/app-shell/app-shell.css', 'utf8') as string;
    expect(css).not.toMatch(/\.shell-secondary\s*\{[^}]*border-top:/s);
    fixture.componentRef.setInput('secondaryItems', []);
    fixture.detectChanges();
    expect(el.querySelector('.shell-secondary')).toBeNull();
  });

  it('keeps the expanded fold button below the logo on the right and tints active items via --accent-primary-text', () => {
    const css = readFileSync('projects/tpi-ui/lib/app-shell/app-shell.css', 'utf8') as string;
    const expandedFold = css.match(/\.is-expanded\s+\.shell-fold\s*\{([^}]*)\}/s)?.[1] ?? '';
    expect(expandedFold).toMatch(/right:\s*16px;/);
    expect(expandedFold).not.toMatch(/\btop:/);
    expect(css).toMatch(
      /\.shell-item\[aria-current='page'\]\s*\{[^}]*color:\s*var\(--accent-primary-text\);/s,
    );
    expect(css).toMatch(
      /\.is-expanded\s+\.shell-item\[aria-current='page'\]\s*\{[^}]*color:\s*var\(--accent-primary-text\);/s,
    );
  });

  describe('item icons', () => {
    it('renders the kit icon in a decorative indicator by default', () => {
      const { el } = setup();
      const indicators = [...el.querySelectorAll('.shell-indicator')];
      expect(indicators).toHaveLength(3);
      for (const indicator of indicators) {
        expect(indicator.getAttribute('aria-hidden')).toBe('true');
        expect(indicator.querySelector('generic-icon')).not.toBeNull();
      }
    });

    it('replaces the kit icon with a projected genericShellItemIcon template', () => {
      @Component({
        imports: [GenericAppShell, GenericShellItemIcon],
        template: `
          <generic-app-shell [items]="items" [secondaryItems]="secondary" [expanded]="expanded">
            <ng-template genericShellItemIcon let-item>
              <svg class="custom" [attr.data-icon]="item.icon"></svg>
            </ng-template>
          </generic-app-shell>
        `,
      })
      class Host {
        items: GenericShellItem[] = [
          ...ITEMS,
          { id: 'wallet', label: 'Billetera', icon: 'wallet' },
        ];
        secondary = SECONDARY;
        expanded = false;
      }
      const fixture = TestBed.createComponent(Host);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;
      const icons = () =>
        [...el.querySelectorAll('.shell-indicator')].map(i => {
          expect(i.getAttribute('aria-hidden')).toBe('true');
          expect(i.querySelector('generic-icon')).toBeNull();
          return i.querySelector('svg.custom')?.getAttribute('data-icon');
        });
      expect(icons()).toEqual(['book', 'store', 'wallet', 'chat']);
      fixture.componentInstance.expanded = true;
      fixture.changeDetectorRef.markForCheck();
      fixture.detectChanges();
      expect(icons()).toEqual(['book', 'store', 'wallet', 'chat']);
      // The label still names the item.
      expect(el.querySelectorAll('.shell-item')[2].textContent?.trim()).toBe('Billetera');
    });
  });

  it('projects brand, header, actions, account and page content in reading order', () => {
    @Component({
      imports: [GenericAppShell],
      template: `
        <generic-app-shell [items]="items">
          <span shellBrand id="brand">logo</span>
          <nav shellHeader id="header-ctx">trail</nav>
          <button shellActions id="actions">act</button>
          <button shellAccount id="account">acc</button>
          <p id="page">page</p>
        </generic-app-shell>
      `,
    })
    class Host {
      items = ITEMS;
    }
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.shell-brand #brand')).not.toBeNull();
    expect(el.querySelector('.shell-header .shell-context #header-ctx')).not.toBeNull();
    expect(el.querySelector('.shell-header #actions')).not.toBeNull();
    expect(el.querySelector('.shell-header #account')).not.toBeNull();
    expect(el.querySelector('.shell-panel #page')).not.toBeNull();
    // Slots replace the defaults.
    expect(el.querySelectorAll('.shell-header button')).toHaveLength(2);
    const headerChildren = [...(el.querySelector('.shell-header')?.children ?? [])];
    const ctxIndex = headerChildren.findIndex(c => c.classList.contains('shell-context'));
    const actionsIndex = headerChildren.findIndex(c => c.classList.contains('shell-actions'));
    expect(ctxIndex).toBe(0);
    expect(actionsIndex).toBe(1);
    const actionChildren = [...(headerChildren[actionsIndex]?.children ?? [])];
    expect(actionChildren.map(c => c.id)).toEqual(['actions', 'account']);
  });

  it('leaves .shell-context empty when [shellHeader] is not projected', () => {
    const { el } = setup();
    const context = el.querySelector('.shell-header .shell-context') as HTMLElement;
    expect(context).not.toBeNull();
    expect(context.children).toHaveLength(0);
    expect(context.textContent?.trim()).toBe('');
  });

  it('clips overflowing header context so long labels never cover the actions', () => {
    const css = readFileSync('projects/tpi-ui/lib/app-shell/app-shell.css', 'utf8') as string;
    expect(css).toMatch(/\.shell-context\s*\{[^}]*min-width:\s*0\s*;[^}]*overflow:\s*hidden\s*;/s);
  });

  it('hides the default account button when account is false while keeping other header actions', () => {
    const { el, fixture } = setup({ account: false });
    expect(el.querySelector('.shell-avatar')).toBeNull();
    expect(el.querySelector('.shell-bell')).not.toBeNull();
    fixture.componentRef.setInput('account', true);
    fixture.detectChanges();
    expect(el.querySelector('.shell-avatar')).not.toBeNull();
  });

  it('still renders projected [shellAccount] even when account is false', () => {
    @Component({
      imports: [GenericAppShell],
      template: `
        <generic-app-shell [items]="items" [account]="false">
          <button shellAccount id="custom-account">acc</button>
        </generic-app-shell>
      `,
    })
    class Host {
      items = ITEMS;
    }
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.shell-header #custom-account')).not.toBeNull();
    expect(el.querySelector('.shell-avatar')).toBeNull();
  });

  it('exposes --shell-header-height on :host and uses it for .shell-header height', () => {
    const css = readFileSync('projects/tpi-ui/lib/app-shell/app-shell.css', 'utf8') as string;
    expect(css).toMatch(/:host\s*\{[^}]*--shell-header-height:\s*56px\s*;/s);
    expect(css).toMatch(/\.shell-header\s*\{[^}]*height:\s*var\(--shell-header-height\)\s*;/s);
  });

  describe('header inset', () => {
    const original = globalThis.ResizeObserver;
    let resize: (() => void) | undefined;
    let observed: Element | undefined;
    let disconnected = false;

    beforeEach(() => {
      disconnected = false;
      globalThis.ResizeObserver = class {
        constructor(callback: () => void) {
          resize = callback;
        }
        observe(target: Element) {
          observed = target;
        }
        disconnect() {
          disconnected = true;
        }
      } as unknown as typeof ResizeObserver;
    });
    afterEach(() => {
      globalThis.ResizeObserver = original;
      resize = undefined;
      observed = undefined;
    });

    it('publishes the measured width of the actions cluster and stops observing on destroy', () => {
      const { el, fixture } = setup();
      const actions = el.querySelector('.shell-actions') as HTMLElement;
      expect(observed).toBe(actions);
      Object.defineProperty(actions, 'offsetWidth', { configurable: true, value: 172 });
      resize?.();
      expect(el.style.getPropertyValue('--shell-header-inset')).toBe('172px');
      Object.defineProperty(actions, 'offsetWidth', { configurable: true, value: 96 });
      resize?.();
      expect(el.style.getPropertyValue('--shell-header-inset')).toBe('96px');
      fixture.destroy();
      expect(disconnected).toBe(true);
    });

    it('keeps --shell-header-inset scoped to .shell-actions even when [shellHeader] is projected', () => {
      @Component({
        imports: [GenericAppShell],
        template: `
          <generic-app-shell [items]="items">
            <span shellHeader>Looooooooooong breadcrumb trail</span>
          </generic-app-shell>
        `,
      })
      class Host {
        items = ITEMS;
      }
      const fixture = TestBed.createComponent(Host);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;
      const shell = el.querySelector('generic-app-shell') as HTMLElement;
      const header = el.querySelector('.shell-header') as HTMLElement;
      const actions = el.querySelector('.shell-actions') as HTMLElement;
      Object.defineProperty(header, 'offsetWidth', { configurable: true, value: 900 });
      Object.defineProperty(actions, 'offsetWidth', { configurable: true, value: 152 });
      resize?.();
      expect(shell.style.getPropertyValue('--shell-header-inset')).toBe('152px');
    });
  });
});
