import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../i18n/i18n-testing';
import { NavItem } from '../navigation/navigation';
import { BottomNavComponent } from './bottom-nav.component';

@Component({ standalone: true, template: '' })
class PageStub {}

const ITEMS: readonly NavItem[] = [
  { path: '/dashboard', labelKey: 'navbar.items.dashboard', icon: 'home' },
  { path: '/courses', labelKey: 'navbar.items.courses', icon: 'courses' },
] as unknown as readonly NavItem[];

describe('BottomNavComponent', () => {
  let fixture: ComponentFixture<BottomNavComponent>;
  let host: HTMLElement;

  const links = (): HTMLAnchorElement[] => Array.from(host.querySelectorAll('a.item'));

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [BottomNavComponent],
      providers: [
        provideRouter([
          { path: 'dashboard', component: PageStub },
          { path: 'courses', component: PageStub },
          { path: 'marketplace', component: PageStub },
        ]),
        provideSpanishI18n(),
      ],
    });
    fixture = TestBed.createComponent(BottomNavComponent);
    fixture.componentRef.setInput('items', ITEMS);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await fixture.whenStable();
  });

  it('renders one translated link per item inside a labelled nav', () => {
    expect(host.querySelector('nav')?.getAttribute('aria-label')).toBeTruthy();
    expect(links().map(link => link.textContent?.trim())).toEqual(['Inicio', 'Mis cursos']);
    expect(links().map(link => link.getAttribute('href'))).toEqual(['/dashboard', '/courses']);
  });

  it('points each icon at its sprite symbol and hides it from assistive technology', () => {
    const icon = links()[0].querySelector('svg');
    expect(icon?.getAttribute('aria-hidden')).toBe('true');
    expect(icon?.querySelector('use')?.getAttribute('href')).toBe('#nav-home');
  });

  it('has no more button when there are no secondary items', () => {
    expect(host.querySelector('button.item')).toBeNull();
  });

  describe('with secondary items', () => {
    const SECONDARY: readonly NavItem[] = [
      { path: '/marketplace', labelKey: 'navbar.items.marketplace', icon: 'bag' },
    ];

    beforeEach(() => {
      fixture.componentRef.setInput('secondary', SECONDARY);
      fixture.detectChanges();
    });

    const moreButton = (): HTMLButtonElement | null => host.querySelector('button.item');
    const moreLinks = (): HTMLAnchorElement[] => Array.from(host.querySelectorAll('a.more-link'));

    it('keeps the secondary items out of the tab bar until the more button opens them', () => {
      expect(moreButton()?.textContent?.trim()).toBe('Más');
      expect(moreButton()?.getAttribute('aria-expanded')).toBe('false');
      expect(moreLinks()).toHaveLength(0);

      moreButton()?.click();
      fixture.detectChanges();

      expect(moreButton()?.getAttribute('aria-expanded')).toBe('true');
      expect(moreLinks().map(link => link.textContent?.trim())).toEqual(['Tienda']);
      expect(moreLinks()[0].getAttribute('href')).toBe('/marketplace');
    });

    it('closes the panel when a secondary item is followed', async () => {
      moreButton()?.click();
      fixture.detectChanges();

      moreLinks()[0].click();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(moreLinks()).toHaveLength(0);
      expect(moreButton()?.getAttribute('aria-expanded')).toBe('false');
    });

    it('closes the panel with Escape and returns the focus to the more button', async () => {
      document.body.appendChild(host);
      host.style.display = 'block';
      moreButton()?.click();
      fixture.detectChanges();
      moreLinks()[0].focus();

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();
      await fixture.whenStable();

      expect(moreLinks()).toHaveLength(0);
      expect(document.activeElement).toBe(moreButton());
      host.remove();
    });

    it('closes the panel on a click outside the bar, and not on one inside', () => {
      document.body.appendChild(host);
      moreButton()?.click();
      fixture.detectChanges();

      host.querySelector<HTMLElement>('.more-panel')!.click();
      fixture.detectChanges();
      expect(moreLinks()).toHaveLength(1);

      document.body.click();
      fixture.detectChanges();
      expect(moreLinks()).toHaveLength(0);
      host.remove();
    });
  });

  describe('with more primary items than the bar fits', () => {
    const MANY: readonly NavItem[] = [
      'dashboard',
      'courses',
      'marketplace',
      'ranking',
      'chat',
      'notifications',
      'admin',
    ].map(name => ({
      path: `/${name}`,
      labelKey: `navbar.items.${name}`,
      icon: 'home',
    })) as unknown as readonly NavItem[];

    beforeEach(() => {
      fixture.componentRef.setInput('items', MANY);
      fixture.detectChanges();
    });

    it('keeps four tabs and moves the rest behind "more", so no label is cut to fit', () => {
      expect(links().map(link => link.getAttribute('href'))).toEqual([
        '/dashboard',
        '/courses',
        '/marketplace',
        '/ranking',
      ]);

      host.querySelector<HTMLButtonElement>('button.item')?.click();
      fixture.detectChanges();

      expect(
        Array.from(host.querySelectorAll('a.more-link')).map(link => link.getAttribute('href')),
      ).toEqual(['/chat', '/notifications', '/admin']);
    });

    it('puts the moved items before the secondary ones', () => {
      fixture.componentRef.setInput('secondary', [
        { path: '/profile', labelKey: 'navbar.items.profile', icon: 'user' },
      ]);
      fixture.detectChanges();
      host.querySelector<HTMLButtonElement>('button.item')?.click();
      fixture.detectChanges();

      expect(
        Array.from(host.querySelectorAll('a.more-link')).map(link => link.getAttribute('href')),
      ).toEqual(['/chat', '/notifications', '/admin', '/profile']);
    });
  });

  it('marks only the current route with aria-current', async () => {
    await TestBed.inject(Router).navigateByUrl('/courses');
    fixture.detectChanges();

    expect(links()[0].getAttribute('aria-current')).toBeNull();
    expect(links()[1].getAttribute('aria-current')).toBe('page');
  });
});
