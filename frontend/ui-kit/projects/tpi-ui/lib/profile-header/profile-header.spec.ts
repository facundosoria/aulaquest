import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericNavTabItem } from '../nav-tabs/nav-tabs';
import { GenericProfileHeader } from './profile-header';

const TABS: GenericNavTabItem[] = [
  { id: 'account', label: 'Mi cuenta', href: '/profile' },
  { id: 'appearance', label: 'Apariencia y color', href: '/profile/appearance' },
  { id: 'security', label: 'Seguridad y sesión', href: '/profile/security' },
  { id: 'connections', label: 'Conexiones', href: '/profile/connections' },
];

describe('GenericProfileHeader', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
  });

  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericProfileHeader);
    fixture.componentRef.setInput('name', 'Alumno2 Tpi');
    for (const [key, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const buttons = () =>
      Array.from(root.querySelectorAll('button')).map(button => ({
        text: button.textContent?.trim(),
        label: button.getAttribute('aria-label'),
        element: button,
      }));
    return { fixture, root, buttons };
  }

  it('renders the name as the single level-1 heading that names the section', () => {
    const { root } = setup();
    const headings = root.querySelectorAll('[role="heading"][aria-level="1"]');
    expect(headings.length).toBe(1);
    expect(headings[0].textContent?.trim()).toBe('Alumno2 Tpi');
    const section = root.querySelector('section') as HTMLElement;
    const title = root.querySelector('generic-title') as HTMLElement;
    expect(section.getAttribute('aria-labelledby')).toBe(title.id);
  });

  it('hides the photo from screen readers, since the heading already reads the name', () => {
    const { root } = setup();
    expect(root.querySelector('.photo generic-avatar')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('falls back to the initials when the photo fails to load', () => {
    const { fixture, root } = setup({ avatarUrl: 'https://example.com/me.png' });
    (root.querySelector('.photo img') as HTMLImageElement).dispatchEvent(new Event('error'));
    fixture.detectChanges();
    expect(root.querySelector('.photo img')).toBeNull();
    expect(root.querySelector('.photo .tpi-initials')?.textContent?.trim()).toBe('AT');
  });

  it('renders no heading and leaves the section unnamed when the name is empty', () => {
    const { root } = setup({ name: '  ' });
    expect(root.querySelector('[role="heading"]')).toBeNull();
    expect(root.querySelector('section')?.hasAttribute('aria-labelledby')).toBe(false);
  });

  it('lets the consumer lower the name to a level-2 heading', () => {
    const { root } = setup({ level: 2 });
    expect(root.querySelector('[role="heading"]')?.getAttribute('aria-level')).toBe('2');
    expect(root.querySelector('[aria-level="1"]')).toBeNull();
  });

  it('styles the description placeholder apart from a real description', () => {
    const { root } = setup({ editable: true });
    const placeholder = root.querySelector('.description.empty') as HTMLElement;
    expect(getComputedStyle(placeholder).fontStyle).toBe('italic');
  });

  it('keeps the line breaks of the description', () => {
    const { root } = setup({ description: 'Primera línea.\nSegunda línea.' });
    const description = root.querySelector('.description') as HTMLElement;
    expect(description.textContent).toContain('Primera línea.\nSegunda línea.');
    expect(getComputedStyle(description).whiteSpace).toBe('pre-line');
  });

  it('shows the role, the email and the member-since line', () => {
    const { root } = setup({
      roleLabel: 'Alumno',
      email: 'alumno2@example.com',
      memberSinceLabel: 'Miembro desde 29/10/26',
    });
    expect(root.querySelector('generic-badge')?.textContent?.trim()).toBe('Alumno');
    expect(root.querySelector('.email')?.textContent?.trim()).toBe('alumno2@example.com');
    expect(root.querySelector('.member-since')?.textContent?.trim()).toBe('Miembro desde 29/10/26');
  });

  it('hides the role, the email and the member-since line when they are empty', () => {
    const { root } = setup();
    expect(root.querySelector('generic-badge')).toBeNull();
    expect(root.querySelector('.email')).toBeNull();
    expect(root.querySelector('.member-since')).toBeNull();
  });

  it('shows no action on a read-only profile', () => {
    const { buttons } = setup({ description: '' });
    expect(buttons()).toEqual([]);
  });

  it('hides an empty description on a read-only profile', () => {
    const { root } = setup();
    expect(root.querySelector('.description')).toBeNull();
  });

  it('shows the description on a read-only profile', () => {
    const { root } = setup({ description: '  Me gusta programar.  ' });
    expect(root.querySelector('.description')?.textContent?.trim()).toBe('Me gusta programar.');
    expect(root.querySelector('.description')?.classList).not.toContain('empty');
  });

  it('offers to add a description on the own profile when it is empty', () => {
    const { root, buttons } = setup({ editable: true });
    const empty = root.querySelector('.description.empty');
    expect(empty?.textContent?.trim()).toBe('Todavía no escribiste una descripción.');
    expect(buttons().map(b => b.text)).toContain('Agregar descripción');
  });

  it('offers to edit an existing description on the own profile', () => {
    const { buttons } = setup({ editable: true, description: 'Me gusta programar.' });
    expect(buttons().map(b => b.text)).toContain('Editar descripción');
    expect(buttons().map(b => b.text)).not.toContain('Agregar descripción');
  });

  it('names the banner and photo actions explicitly', () => {
    const { buttons } = setup({ editable: true });
    const banner = buttons().find(b => b.text === 'Cambiar banner');
    const photo = buttons().find(b => b.text === 'Cambiar foto');
    expect(banner?.label).toBe('Cambiar banner del perfil');
    expect(photo?.label).toBe('Cambiar foto de perfil');
  });

  it('keeps the visible text inside every accessible name (WCAG 2.5.3)', () => {
    const { buttons } = setup({ editable: true });
    for (const button of buttons()) {
      if (button.label === null) continue;
      expect(button.label.toLowerCase()).toContain(button.text?.toLowerCase());
    }
  });

  it('turns the actions on with the bare editable attribute', () => {
    @Component({
      imports: [GenericProfileHeader],
      template: '<generic-profile-header name="Alumno2 Tpi" editable />',
    })
    class Host {}
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const texts = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).map(
      button => button.textContent?.trim(),
    );
    expect(texts).toEqual(['Cambiar banner', 'Cambiar foto', 'Agregar descripción']);
  });

  it('draws every action as a small bordered secondary button', () => {
    const { buttons } = setup({ editable: true });
    for (const button of buttons()) {
      expect(button.element.classList).toContain('tpi-btn-secondary');
      expect(button.element.classList).toContain('tpi-btn-sm');
    }
  });

  it('emits each edit action', () => {
    const { fixture, buttons } = setup({ editable: true });
    const header = fixture.componentInstance;
    const banner = vi.fn();
    const photo = vi.fn();
    const description = vi.fn();
    header.changeBanner.subscribe(banner);
    header.changePhoto.subscribe(photo);
    header.editDescription.subscribe(description);
    for (const button of buttons()) button.element.click();
    expect(banner).toHaveBeenCalledTimes(1);
    expect(photo).toHaveBeenCalledTimes(1);
    expect(description).toHaveBeenCalledTimes(1);
  });

  it('paints the accent colour under the banner, with or without an image', () => {
    const { fixture, root } = setup();
    const banner = root.querySelector('.banner') as HTMLElement;
    const accent = getComputedStyle(banner).backgroundColor;
    expect(root.querySelector('.banner-image')).toBeNull();
    fixture.componentRef.setInput('bannerUrl', 'https://example.com/banner.png');
    fixture.detectChanges();
    expect(getComputedStyle(banner).backgroundColor).toBe(accent);
  });

  it('draws the banner image as decoration and falls back when it fails to load', () => {
    const { fixture, root } = setup({ bannerUrl: 'https://example.com/banner.png' });
    const image = root.querySelector('.banner-image') as HTMLImageElement;
    expect(image.getAttribute('alt')).toBe('');

    image.dispatchEvent(new Event('error'));
    fixture.detectChanges();
    expect(root.querySelector('.banner-image')).toBeNull();

    fixture.componentRef.setInput('bannerUrl', 'https://example.com/other.png');
    fixture.detectChanges();
    expect(root.querySelector('.banner-image')).not.toBeNull();
  });

  it('tries a banner URL again when it comes back after another one', () => {
    const { fixture, root } = setup({ bannerUrl: 'https://example.com/a.png' });
    (root.querySelector('.banner-image') as HTMLImageElement).dispatchEvent(new Event('error'));
    fixture.detectChanges();
    expect(root.querySelector('.banner-image')).toBeNull();

    fixture.componentRef.setInput('bannerUrl', 'https://example.com/b.png');
    fixture.detectChanges();
    fixture.componentRef.setInput('bannerUrl', 'https://example.com/a.png');
    fixture.detectChanges();
    expect(root.querySelector('.banner-image')?.getAttribute('src')).toBe(
      'https://example.com/a.png',
    );
  });

  it('tries again after the URL is cleared and set back', () => {
    const banner = signal<string | null>('https://example.com/a.png');
    @Component({
      imports: [GenericProfileHeader],
      template: '<generic-profile-header name="Alumno2 Tpi" [bannerUrl]="banner()" />',
    })
    class Host {
      readonly banner = banner;
    }
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    (root.querySelector('.banner-image') as HTMLImageElement).dispatchEvent(new Event('error'));
    fixture.detectChanges();
    expect(root.querySelector('.banner-image')).toBeNull();

    banner.set(null);
    fixture.detectChanges();
    banner.set('https://example.com/a.png');
    fixture.detectChanges();
    expect(root.querySelector('.banner-image')).not.toBeNull();
  });

  it('renders the tabs as page links and marks the current one', () => {
    const { root } = setup({ tabs: TABS, activeTab: 'security' });
    const nav = root.querySelector('nav') as HTMLElement;
    expect(nav.getAttribute('aria-label')).toBe('Secciones del perfil');
    const links = Array.from(nav.querySelectorAll('a'));
    expect(links.map(a => a.textContent?.trim())).toEqual([
      'Mi cuenta',
      'Apariencia y color',
      'Seguridad y sesión',
      'Conexiones',
    ]);
    expect(
      links.filter(a => a.getAttribute('aria-current') === 'page').map(a => a.textContent?.trim()),
    ).toEqual(['Seguridad y sesión']);
  });

  it('hides the tab row when there are no tabs', () => {
    const { root } = setup();
    expect(root.querySelector('nav')).toBeNull();
  });

  it('lets the consumer override every text', () => {
    const { root, buttons } = setup({
      editable: true,
      tabs: TABS,
      labels: {
        changeBanner: 'Change banner',
        changeBannerAria: 'Change the profile banner',
        changePhoto: 'Change photo',
        changePhotoAria: 'Change the profile photo',
        emptyDescription: 'No description yet.',
        addDescription: 'Add description',
        tabsNav: 'Profile sections',
        editDescription: undefined,
      },
    });
    expect(buttons().map(b => b.text)).toEqual([
      'Change banner',
      'Change photo',
      'Add description',
    ]);
    expect(buttons().map(b => b.label)).toContain('Change the profile photo');
    expect(root.querySelector('.description.empty')?.textContent?.trim()).toBe(
      'No description yet.',
    );
    expect(root.querySelector('nav')?.getAttribute('aria-label')).toBe('Profile sections');
  });
});
