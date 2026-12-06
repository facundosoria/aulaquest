import { ChangeDetectorRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericBreadcrumb } from './breadcrumb';
import { GenericBreadcrumbItem } from './breadcrumb.models';

const TRAIL: GenericBreadcrumbItem[] = [
  { id: 'courses', label: 'Cursos', href: '/courses' },
  { id: 'ng', label: 'Angular' },
  { id: 'signals', label: 'Signals' },
];

describe('GenericBreadcrumb', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericBreadcrumb);
    fixture.componentRef.setInput('items', TRAIL);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    return { fixture, host };
  }

  it('should separate the crumbs with hidden chevron icons', () => {
    const { host } = setup({ showHome: true });
    const separators = Array.from(host.querySelectorAll('generic-icon.tpi-sep'));
    expect(separators).toHaveLength(3);
    for (const separator of separators) {
      expect(separator.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
    }
    expect(host.textContent).not.toContain('/');
  });

  it('should give the home shortcut and the links the same crumb class', () => {
    const { host } = setup({ showHome: true });
    const crumbs = Array.from(host.querySelectorAll('.crumb'));
    expect(crumbs.map(crumb => crumb.tagName)).toEqual(['BUTTON', 'A', 'BUTTON']);
    expect(host.querySelector('[aria-current="page"]')?.classList.contains('crumb')).toBe(false);
  });

  it('should expose all interactive crumbs for the minimum touch target size', () => {
    const { host } = setup({ showHome: true });
    expect(host.querySelectorAll('.crumb')).toHaveLength(3);
    const css = readFileSync('projects/tpi-ui/lib/breadcrumb/breadcrumb.css', 'utf8') as string;
    expect(css).toContain('min-block-size: 24px');
  });

  it('should mark the last item as the current page and not make it clickable', () => {
    const { host } = setup();
    const current = host.querySelector('[aria-current="page"]');
    expect(current?.textContent).toContain('Signals');
    expect(current?.tagName).toBe('SPAN');
  });

  it('should emit itemClick for intermediate items only', () => {
    const { fixture, host } = setup();
    const picked: string[] = [];
    fixture.componentInstance.itemClick.subscribe(i => picked.push(i.id));

    host.querySelector<HTMLAnchorElement>('a')?.click();
    expect(picked).toEqual(['courses']);

    fixture.componentInstance.select(TRAIL[2], 2);
    expect(picked).toEqual(['courses']);
  });

  it('should render a link when the item has href and a button otherwise', () => {
    const { host } = setup();
    expect(host.querySelector('a')?.getAttribute('href')).toBe('/courses');
    expect(host.querySelector('button.crumb')?.textContent).toContain('Angular');
  });

  it('should show the home shortcut only when asked and emit homeClick', () => {
    expect(setup().host.textContent).not.toContain('Inicio');

    const { fixture, host } = setup({ showHome: true });
    expect(host.textContent).toContain('Inicio');
    let home = 0;
    fixture.componentInstance.homeClick.subscribe(() => home++);
    host.querySelector<HTMLButtonElement>('button.crumb')?.click();
    expect(home).toBe(1);
  });

  it('should expose overridable texts', () => {
    expect(setup().host.querySelector('nav')?.getAttribute('aria-label')).toBe('Miga de pan');
    const custom = setup({ navLabel: 'Breadcrumb', showHome: true, homeLabel: 'Home' });
    expect(custom.host.querySelector('nav')?.getAttribute('aria-label')).toBe('Breadcrumb');
    expect(custom.host.textContent).toContain('Home');
  });

  describe('item menu', () => {
    const MENU_TRAIL: GenericBreadcrumbItem[] = [
      { id: 'home', label: 'Inicio', href: '/' },
      {
        id: 'courses',
        label: 'Mis cursos',
        menuLabel: 'Cambiar de curso',
        menu: [
          { id: 'db', label: 'Base de Datos I', dotColor: '#f00', current: true },
          { id: 'web', label: 'Web' },
          { id: 'all', label: 'Ver todos mis cursos', footer: true },
        ],
      },
      { id: 'db', label: 'Base de Datos I' },
    ];
    const trigger = (host: HTMLElement) =>
      host.querySelector<HTMLButtonElement>('button.menu-trigger');
    const entries = () =>
      Array.from(document.querySelectorAll<HTMLButtonElement>('[role="menuitem"]'));

    async function open() {
      const ctx = setup({ items: MENU_TRAIL });
      trigger(ctx.host)!.click();
      ctx.fixture.detectChanges();
      await ctx.fixture.whenStable();
      return ctx;
    }

    it('adds a chevron button only to items with a menu, named by menuLabel', () => {
      const { host } = setup({ items: MENU_TRAIL });
      expect(host.querySelectorAll('button.menu-trigger')).toHaveLength(1);
      const button = trigger(host)!;
      expect(button.getAttribute('aria-label')).toBe('Cambiar de curso');
      expect(button.getAttribute('aria-haspopup')).toBe('menu');
      expect(button.getAttribute('aria-expanded')).toBe('false');
      expect(host.querySelector('.crumb')?.textContent).toContain('Inicio');
    });

    it('opens on click, focuses the first entry and marks the current one', async () => {
      const { host } = await open();
      expect(trigger(host)!.getAttribute('aria-expanded')).toBe('true');
      expect(entries().map(e => e.textContent?.trim())).toEqual([
        'Base de Datos I',
        'Web',
        'Ver todos mis cursos',
      ]);
      expect(document.activeElement).toBe(entries()[0]);
      expect(entries()[0].getAttribute('aria-current')).toBe('page');
      expect(entries()[1].hasAttribute('aria-current')).toBe(false);
      expect(entries()[0].querySelector('.dot')?.getAttribute('aria-hidden')).toBe('true');
    });

    it('moves with arrows, Home and End, and closes with Escape returning focus', async () => {
      const { fixture, host } = await open();
      const key = (name: string) => {
        document.activeElement!.dispatchEvent(
          new KeyboardEvent('keydown', { key: name, bubbles: true, cancelable: true }),
        );
      };
      key('ArrowDown');
      expect(document.activeElement).toBe(entries()[1]);
      key('End');
      expect(document.activeElement).toBe(entries()[2]);
      key('ArrowDown');
      expect(document.activeElement).toBe(entries()[0]);
      key('ArrowUp');
      expect(document.activeElement).toBe(entries()[2]);
      key('Home');
      expect(document.activeElement).toBe(entries()[0]);

      key('Escape');
      fixture.detectChanges();
      await fixture.whenStable();
      expect(entries()).toHaveLength(0);
      expect(trigger(host)!.getAttribute('aria-expanded')).toBe('false');
      expect(document.activeElement).toBe(trigger(host));
    });

    it('closes when the chevron is clicked again, without reopening', async () => {
      const { fixture, host } = await open();
      trigger(host)!.click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(entries()).toHaveLength(0);
      expect(trigger(host)!.getAttribute('aria-expanded')).toBe('false');
    });

    it('closes on a click outside', async () => {
      const { fixture, host } = await open();
      document.body.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      fixture.detectChanges();
      await fixture.whenStable();
      expect(entries()).toHaveLength(0);
      expect(trigger(host)!.getAttribute('aria-expanded')).toBe('false');
    });

    it('closes with Tab and returns focus to the chevron', async () => {
      const { fixture, host } = await open();
      document.activeElement!.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'Tab', bubbles: true }),
      );
      fixture.detectChanges();
      await fixture.whenStable();
      expect(entries()).toHaveLength(0);
      expect(document.activeElement).toBe(trigger(host));
    });

    it('opens from the closed chevron with ArrowDown on the first entry, ArrowUp on the last', async () => {
      for (const [key, index] of [
        ['ArrowDown', 0],
        ['ArrowUp', 2],
      ] as const) {
        const { fixture, host } = setup({ items: MENU_TRAIL });
        trigger(host)!.dispatchEvent(
          new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }),
        );
        fixture.detectChanges();
        await fixture.whenStable();
        expect(document.activeElement).toBe(entries()[index]);
        fixture.destroy();
      }
    });

    it('sets the footer entry apart with a divider only after regular entries', async () => {
      await open();
      const items = Array.from(document.querySelectorAll('.menu li'));
      expect(items.map(li => li.classList.contains('has-divider'))).toEqual([false, false, true]);
    });

    it('keeps the menu open when the trail is replaced by an equal array', async () => {
      const { fixture, host } = await open();
      fixture.componentRef.setInput(
        'items',
        MENU_TRAIL.map(item => ({ ...item })),
      );
      fixture.detectChanges();
      await fixture.whenStable();
      expect(entries()).toHaveLength(3);
      expect(trigger(host)!.getAttribute('aria-expanded')).toBe('true');
    });

    it('follows its item when the trail shifts, and closes when the item is gone', async () => {
      const { fixture, host } = await open();
      fixture.componentRef.setInput('items', [{ id: 'extra', label: 'Extra' }, ...MENU_TRAIL]);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(entries()).toHaveLength(3);
      expect(trigger(host)!.getAttribute('aria-expanded')).toBe('true');

      fixture.componentRef.setInput('items', [MENU_TRAIL[0], MENU_TRAIL[2]]);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(entries()).toHaveLength(0);
    });

    it('opens the menus of several items one after the other', async () => {
      const second: GenericBreadcrumbItem = {
        id: 'ai',
        label: 'IA',
        menuLabel: 'Otras secciones de IA',
        menu: [{ id: 'use', label: 'Consumo' }],
      };
      const { fixture, host } = setup({ items: [MENU_TRAIL[1], second, MENU_TRAIL[2]] });
      const triggers = host.querySelectorAll<HTMLButtonElement>('button.menu-trigger');
      expect(triggers).toHaveLength(2);
      for (const button of [triggers[0], triggers[1], triggers[0]]) {
        // A single scroll strategy cannot be attached to two overlays: this would throw.
        button.click();
        fixture.detectChanges();
        await fixture.whenStable();
        expect(button.getAttribute('aria-expanded')).toBe('true');
      }
    });

    it('names the chevron and the panel apart from the crumb when menuLabel is missing', async () => {
      const items = [
        { id: 'a', label: 'Cursos', menu: [{ id: 'x', label: 'Uno' }] },
        MENU_TRAIL[2],
      ];
      const { fixture, host } = setup({ items });
      expect(trigger(host)!.getAttribute('aria-label')).toBe('Destinos de Cursos');
      trigger(host)!.click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.querySelector('.menu')?.getAttribute('aria-label')).toBe(
        'Destinos de Cursos',
      );

      fixture.componentRef.setInput('menuLabelPrefix', 'Destinations of');
      fixture.detectChanges();
      expect(trigger(host)!.getAttribute('aria-label')).toBe('Destinations of Cursos');
    });

    it('closes from the chevron when the pointer goes down first, as in a real click', async () => {
      const { fixture, host } = await open();
      const button = trigger(host)!;
      button.dispatchEvent(new MouseEvent('pointerdown', { bubbles: true }));
      button.click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(entries()).toHaveLength(0);
      expect(button.getAttribute('aria-expanded')).toBe('false');
      expect(document.activeElement).toBe(button);
    });

    it('does not reopen from the outside-click report of the chevron itself', async () => {
      const { fixture, host } = await open();
      const button = trigger(host)!;
      fixture.componentInstance.onMenuOutsideClick(1, { target: button } as unknown as MouseEvent);
      expect(fixture.componentInstance.openMenuIndex()).toBe(1);
      fixture.componentInstance.onMenuOutsideClick(1, {
        target: document.body,
      } as unknown as MouseEvent);
      expect(fixture.componentInstance.openMenuIndex()).toBeNull();
    });

    it('returns focus to the chevron when Escape closes the menu', async () => {
      const { fixture, host } = await open();
      expect(document.activeElement).toBe(entries()[0]);
      document.activeElement!.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
      );
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement).toBe(trigger(host));
    });

    it('aligns entries to the inline start and keeps the panel inside the viewport', () => {
      const css = readFileSync('projects/tpi-ui/lib/breadcrumb/breadcrumb.css', 'utf8') as string;
      expect(css).toContain('text-align: start');
      expect(css).not.toMatch(/text-align:\s*left/);
      expect(css).toContain('max-block-size');
      const { fixture } = setup({ items: MENU_TRAIL });
      const { positions } = fixture.componentInstance;
      expect(positions.some(p => p.originX === 'end' && p.overlayX === 'end')).toBe(true);
      expect(positions.some(p => p.originY === 'top' && p.overlayY === 'bottom')).toBe(true);
    });

    it('keeps menus working when item and entry ids repeat or have spaces', async () => {
      const items: GenericBreadcrumbItem[] = [
        { id: 'a b', label: 'A', menuLabel: 'Menu A', menu: [{ id: 'x', label: 'One' }] },
        { id: 'a b', label: 'B', menuLabel: 'Menu B', menu: [{ id: 'x', label: 'Two' }] },
      ];
      const { fixture, host } = setup({ items });
      const triggers = host.querySelectorAll<HTMLButtonElement>('button.menu-trigger');
      triggers[1].click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(entries().map(e => e.textContent?.trim())).toEqual(['Two']);
      expect(document.getElementById(triggers[1].getAttribute('aria-controls')!)).not.toBeNull();
    });

    it('keeps the menu of the second item when two items share an id and the trail is replaced', async () => {
      const dup = (label: string): GenericBreadcrumbItem => ({
        id: 'same',
        label,
        menuLabel: `Menu ${label}`,
        menu: [{ id: 'x', label: `Entry ${label}` }],
      });
      const items = [dup('A'), dup('B'), { id: 'end', label: 'End' }];
      const { fixture, host } = setup({ items });
      const triggers = () => host.querySelectorAll<HTMLButtonElement>('button.menu-trigger');
      triggers()[1].click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(entries().map(e => e.textContent?.trim())).toEqual(['Entry B']);

      fixture.componentRef.setInput('items', [
        { id: 'extra', label: 'Extra' },
        ...items.map(i => ({ ...i })),
      ]);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(fixture.componentInstance.openMenuIndex()).toBe(2);
      expect(entries().map(e => e.textContent?.trim())).toEqual(['Entry B']);

      fixture.componentRef.setInput('items', [items[0], items[2]]);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(entries()).toHaveLength(0);
    });

    it('emits menuItemClick with the item and the entry, and closes', async () => {
      const { fixture, host } = await open();
      const picked: unknown[] = [];
      fixture.componentInstance.menuItemClick.subscribe(event => picked.push(event));
      entries()[1].click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(picked).toEqual([{ item: MENU_TRAIL[1], entry: MENU_TRAIL[1].menu![1] }]);
      expect(entries()).toHaveLength(0);
      expect(document.activeElement).toBe(trigger(host));
    });

    it('keeps itemClick for the crumb itself', () => {
      const { fixture, host } = setup({ items: [{ ...MENU_TRAIL[1] }, MENU_TRAIL[2]] });
      const clicked: string[] = [];
      fixture.componentInstance.itemClick.subscribe(item => clicked.push(item.id));
      host.querySelector<HTMLButtonElement>('button.crumb')!.click();
      expect(clicked).toEqual(['courses']);
    });
  });

  describe('router links', () => {
    function setupRouter(inputs: Record<string, unknown> = {}) {
      TestBed.configureTestingModule({
        providers: [provideRouter([{ path: '**', children: [] }])],
      });
      const router = TestBed.inject(Router);
      const fixture = TestBed.createComponent(GenericBreadcrumb);
      fixture.componentRef.setInput('items', TRAIL);
      for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
      fixture.detectChanges();
      const host: HTMLElement = fixture.nativeElement;
      return { fixture, host, router };
    }

    it('renders crumb with routerLink when link is provided and wins over href', () => {
      const { fixture, host } = setupRouter({
        items: [
          { id: 'home', label: 'Home', href: '/legacy-home', link: '/home' },
          { id: 'courses', label: 'Courses', link: '/courses', queryParams: { sort: 'name' } },
          { id: 'curr', label: 'Current' },
        ],
      });
      const links = host.querySelectorAll<HTMLAnchorElement>('a.crumb');
      expect(links).toHaveLength(2);
      expect(links[0].getAttribute('href')).toBe('/home');
      expect(links[1].getAttribute('href')).toBe('/courses?sort=name');

      const clicked: string[] = [];
      fixture.componentInstance.itemClick.subscribe(item => clicked.push(item.id));
      links[0].click();
      expect(clicked).toEqual(['home']);
    });

    it('renders home shortcut as a link with routerLink when homeLink is provided', () => {
      const { fixture, host } = setupRouter({
        showHome: true,
        homeLink: '/dashboard',
        homeQueryParams: { ref: 'crumbs' },
      });
      const homeAnchor = host.querySelector<HTMLAnchorElement>('a.crumb');
      expect(homeAnchor).not.toBeNull();
      expect(homeAnchor?.tagName).toBe('A');
      expect(homeAnchor?.getAttribute('href')).toBe('/dashboard?ref=crumbs');
      expect(homeAnchor?.textContent).toContain('Inicio');

      let homeClicked = 0;
      fixture.componentInstance.homeClick.subscribe(() => homeClicked++);
      homeAnchor?.click();
      expect(homeClicked).toBe(1);
    });

    it('merges query params into a UrlTree link for items and home', () => {
      const { fixture, host, router } = setupRouter();
      fixture.componentRef.setInput('showHome', true);
      fixture.componentRef.setInput('homeLink', router.parseUrl('/home?tab=1'));
      fixture.componentRef.setInput('homeQueryParams', { extra: 'true' });
      fixture.componentRef.setInput('items', [
        {
          id: 'item1',
          label: 'Item 1',
          link: router.parseUrl('/item?page=2'),
          queryParams: { filter: 'active' },
        },
        { id: 'last', label: 'Last' },
      ]);
      fixture.detectChanges();
      const crumbs = host.querySelectorAll<HTMLAnchorElement>('a.crumb');
      expect(crumbs[0].getAttribute('href')).toBe('/home?tab=1&extra=true');
      expect(crumbs[1].getAttribute('href')).toBe('/item?page=2&filter=active');
    });

    it('resolves UrlTree targets once per items change, not on every change detection', () => {
      const { fixture, router } = setupRouter();
      fixture.componentRef.setInput('items', [
        {
          id: 'item1',
          label: 'Item 1',
          link: router.parseUrl('/item?page=2'),
          queryParams: { filter: 'active' },
        },
        { id: 'last', label: 'Last' },
      ]);
      fixture.detectChanges();
      const parse = vi.spyOn(router, 'parseUrl');
      fixture.componentRef.injector.get(ChangeDetectorRef).markForCheck();
      fixture.detectChanges();
      fixture.detectChanges();
      expect(parse).not.toHaveBeenCalled();
    });

    it('renders menu entries as routerLink anchors and maintains menu keyboard navigation', async () => {
      const ROUTER_MENU_TRAIL: GenericBreadcrumbItem[] = [
        {
          id: 'courses',
          label: 'Cursos',
          menuLabel: 'Cambiar de curso',
          menu: [
            {
              id: 'db',
              label: 'Base de Datos I',
              link: '/courses/db',
              queryParams: { sem: '1' },
              current: true,
            },
            { id: 'web', label: 'Web', link: '/courses/web' },
            { id: 'plain', label: 'Plain button' },
          ],
        },
        { id: 'current', label: 'Actual' },
      ];

      const { fixture, host } = setupRouter({ items: ROUTER_MENU_TRAIL });
      const trigger = host.querySelector<HTMLButtonElement>('button.menu-trigger')!;
      trigger.click();
      fixture.detectChanges();
      await fixture.whenStable();

      const menuEntries = Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]'));
      expect(menuEntries).toHaveLength(3);
      expect(menuEntries[0].tagName).toBe('A');
      expect(menuEntries[0].getAttribute('href')).toBe('/courses/db?sem=1');
      expect(menuEntries[0].getAttribute('aria-current')).toBe('page');
      expect(menuEntries[0].querySelector('.entry-mark')).not.toBeNull();

      expect(menuEntries[1].tagName).toBe('A');
      expect(menuEntries[1].getAttribute('href')).toBe('/courses/web');

      expect(menuEntries[2].tagName).toBe('BUTTON');

      // Focus starts on the first entry
      expect(document.activeElement).toBe(menuEntries[0]);

      // Keyboard navigation between anchors and buttons in the menu
      document.activeElement!.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true, cancelable: true }),
      );
      expect(document.activeElement).toBe(menuEntries[1]);

      document.activeElement!.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true, cancelable: true }),
      );
      expect(document.activeElement).toBe(menuEntries[2]);

      // Native link allows non-primary/ctrl clicks without preventDefault
      const ctrlClick = new MouseEvent('click', { ctrlKey: true, cancelable: true, bubbles: true });
      menuEntries[0].dispatchEvent(ctrlClick);
      expect(ctrlClick.defaultPrevented).toBe(false);

      // Re-open menu to test pick and menu close
      trigger.click();
      fixture.detectChanges();
      await fixture.whenStable();

      const freshEntries = Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]'));
      const picked: unknown[] = [];
      fixture.componentInstance.menuItemClick.subscribe(e => picked.push(e));
      freshEntries[0].click();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(picked).toEqual([
        { item: ROUTER_MENU_TRAIL[0], entry: ROUTER_MENU_TRAIL[0].menu![0] },
      ]);
      expect(document.querySelectorAll('[role="menuitem"]')).toHaveLength(0);
    });
  });
});
