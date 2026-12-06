import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, RouterLink, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { describe, expect, it } from 'vitest';
import { GenericNavTabLink, GenericNavTabs } from './nav-tabs';

@Component({
  imports: [GenericNavTabs, GenericNavTabLink, RouterLink],
  template: `<generic-nav-tabs navLabel="Sections" activeId="shop" [items]="items">
    <ng-template genericNavTabLink let-item let-active="active">
      <a class="tpi-tab" [routerLink]="item.href" [attr.aria-current]="active ? 'page' : null">{{
        item.label
      }}</a>
    </ng-template>
  </generic-nav-tabs>`,
})
class RouterHost {
  readonly items = [{ id: 'shop', label: 'Shop', href: '/shop' }];
}

@Component({
  imports: [GenericNavTabs],
  template: `<generic-nav-tabs navLabel="Shop" [items]="items" />`,
})
class RelativeHost {
  readonly items = [
    { id: 'orders', label: 'Orders', href: '/shop/orders', link: 'orders' },
    { id: 'settings', label: 'Settings', href: '/shop/settings', link: 'settings' },
  ];
}

describe('GenericNavTabs', () => {
  it('preserves real URLs and current-page semantics without announcing in-page panels', () => {
    const fixture = TestBed.createComponent(GenericNavTabs);
    fixture.componentRef.setInput('navLabel', 'Sections');
    fixture.componentRef.setInput('activeId', 'shop');
    fixture.componentRef.setInput('items', [
      { id: 'home', label: 'Home', href: '/home' },
      { id: 'shop', label: 'Shop', href: '/shop', count: 0 },
      { id: 'soon', label: 'Soon', href: '/soon', disabled: true, icon: 'clock', count: 0 },
    ]);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('nav')?.getAttribute('aria-label')).toBe('Sections');
    const links = el.querySelectorAll('a');
    expect(links).toHaveLength(2);
    expect(links[0].getAttribute('aria-current')).toBeNull();
    expect(links[1].getAttribute('href')).toBe('/shop');
    expect(links[1].getAttribute('aria-current')).toBe('page');
    expect(links[1].querySelector('.tpi-count')?.textContent).toContain('0');
    expect(el.querySelector('[aria-disabled="true"]')?.tagName).toBe('SPAN');
    expect(el.querySelector('[aria-disabled="true"] generic-icon')).not.toBeNull();
    expect(el.querySelector('[aria-disabled="true"] .tpi-count')?.textContent).toContain('0');
    expect(el.querySelector('[role="tab"], [role="tablist"], [aria-controls]')).toBeNull();
    const click = new MouseEvent('click', { ctrlKey: true, cancelable: true, bubbles: true });
    links[1].dispatchEvent(click);
    expect(click.defaultPrevented).toBe(false);
  });

  it('renders consumer RouterLink templates with a typed current-page context', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(RouterHost);
    fixture.detectChanges();
    const link: HTMLAnchorElement = fixture.nativeElement.querySelector('a');
    expect(link.getAttribute('href')).toBe('/shop');
    expect(link.getAttribute('aria-current')).toBe('page');
    expect(link.textContent).toContain('Shop');
  });

  describe('router links', () => {
    const items = [
      { id: 'shop', label: 'Shop', href: '/shop', link: '/shop' },
      { id: 'orders', label: 'Orders', href: '/shop/orders', link: '/shop/orders' },
      {
        id: 'open',
        label: 'Open',
        href: '/shop/orders',
        link: '/shop/orders',
        queryParams: { status: 'open' },
      },
      { id: 'plain', label: 'Plain', href: '/plain' },
    ];

    async function setup(url: string, inputs: Record<string, unknown> = {}) {
      TestBed.configureTestingModule({
        providers: [provideRouter([{ path: '**', children: [] }])],
      });
      const router = TestBed.inject(Router);
      await router.navigateByUrl(url);
      const fixture = TestBed.createComponent(GenericNavTabs);
      fixture.componentRef.setInput('navLabel', 'Sections');
      fixture.componentRef.setInput('items', items);
      for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
      fixture.detectChanges();
      const links = () =>
        Array.from<HTMLAnchorElement>(fixture.nativeElement.querySelectorAll('a'));
      const current = () => links().filter(a => a.getAttribute('aria-current') === 'page');
      return { fixture, router, links, current };
    }

    it('should render link items with routerLink and query params', async () => {
      const { links } = await setup('/other');
      expect(links()[1].getAttribute('href')).toBe('/shop/orders');
      expect(links()[2].getAttribute('href')).toBe('/shop/orders?status=open');
      expect(links()[3].getAttribute('href')).toBe('/plain');
    });

    it('should merge query params into a UrlTree link', async () => {
      const { fixture, router, links } = await setup('/other');
      fixture.componentRef.setInput('items', [
        { id: 'a', label: 'A', href: '/a', link: router.parseUrl('/a'), queryParams: { x: '1' } },
      ]);
      fixture.detectChanges();
      expect(links()[0].getAttribute('href')).toBe('/a?x=1');
    });

    it('should derive the active item from the router, longest link wins', async () => {
      const { current } = await setup('/shop/orders/42');
      expect(current().map(a => a.textContent?.trim())).toEqual(['Orders']);
    });

    it('should prefer the item whose query params match', async () => {
      const { current } = await setup('/shop/orders?status=open');
      expect(current().map(a => a.textContent?.trim())).toEqual(['Open']);
    });

    it('should follow navigation', async () => {
      const { fixture, router, current } = await setup('/shop');
      expect(current().map(a => a.textContent?.trim())).toEqual(['Shop']);
      await router.navigateByUrl('/shop/orders');
      fixture.detectChanges();
      expect(current().map(a => a.textContent?.trim())).toEqual(['Orders']);
    });

    it('should mark nothing when no link matches', async () => {
      const { current } = await setup('/elsewhere');
      expect(current()).toHaveLength(0);
    });

    it('should let activeId override the router', async () => {
      const { current } = await setup('/shop/orders', { activeId: 'shop' });
      expect(current().map(a => a.textContent?.trim())).toEqual(['Shop']);
    });

    it('should resolve relative links against the current route', async () => {
      TestBed.configureTestingModule({
        providers: [
          provideRouter([
            { path: 'shop', component: RelativeHost, children: [{ path: '**', children: [] }] },
          ]),
        ],
      });
      const harness = await RouterTestingHarness.create('/shop/orders');
      const links = Array.from<HTMLAnchorElement>(
        harness.routeNativeElement!.querySelectorAll('a'),
      );
      expect(links.map(a => a.getAttribute('href'))).toEqual(['/shop/orders', '/shop/settings']);
      expect(links.map(a => a.getAttribute('aria-current'))).toEqual(['page', null]);
    });

    it('should keep relative links current when a reused route changes params', async () => {
      TestBed.configureTestingModule({
        providers: [
          provideRouter([
            { path: 'shop/:id', component: RelativeHost, children: [{ path: '**', children: [] }] },
          ]),
        ],
      });
      const harness = await RouterTestingHarness.create('/shop/1/orders');
      await harness.navigateByUrl('/shop/2/orders');
      const links = Array.from<HTMLAnchorElement>(
        harness.routeNativeElement!.querySelectorAll('a'),
      );
      expect(links.map(a => a.getAttribute('href'))).toEqual([
        '/shop/2/orders',
        '/shop/2/settings',
      ]);
      expect(links.map(a => a.getAttribute('aria-current'))).toEqual(['page', null]);
    });
  });
});

describe('GenericNavTabs level', () => {
  function setup(level?: 'primary' | 'secondary') {
    const fixture = TestBed.createComponent(GenericNavTabs);
    fixture.componentRef.setInput('navLabel', 'Secciones de Mi progreso');
    fixture.componentRef.setInput('activeId', 'summary');
    fixture.componentRef.setInput('items', [
      { id: 'summary', label: 'Resumen', href: '/progress' },
      { id: 'attempts', label: 'Mis intentos', href: '/progress/attempts' },
    ]);
    if (level) fixture.componentRef.setInput('level', level);
    fixture.detectChanges();
    return fixture.nativeElement.querySelector('nav') as HTMLElement;
  }

  it('draws the primary level by default', () => {
    expect(setup().classList.contains('tpi-tabs-sub')).toBe(false);
  });

  it('marks a secondary strip as sub-tabs and keeps its landmark name and current page', () => {
    const nav = setup('secondary');
    expect(nav.classList.contains('tpi-tabs-sub')).toBe(true);
    expect(nav.getAttribute('aria-label')).toBe('Secciones de Mi progreso');
    const links = Array.from(nav.querySelectorAll('a'));
    expect(links.map(a => a.getAttribute('aria-current'))).toEqual(['page', null]);
  });
});
