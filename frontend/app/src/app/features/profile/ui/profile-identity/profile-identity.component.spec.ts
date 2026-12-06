import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { MeResponse } from '../../../../core/models/auth.model';
import { ProfileIdentityComponent } from './profile-identity.component';

const BASE: MeResponse = {
  id: 'u-1',
  firstNames: 'Matías',
  lastNames: 'Peralta',
  email: 'usuario115@example.com',
  role: 'STUDENT',
  accountStatus: 'ACTIVE',
  mustChangePassword: false,
  firstLogin: false,
  guidedTourCompleted: true,
  emailVerified: true,
  legajo: '40510',
  createdAt: '2026-09-28T12:00:00Z',
};

describe('ProfileIdentityComponent', () => {
  let fixture: ComponentFixture<ProfileIdentityComponent>;

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  function render(me: Partial<MeResponse>): void {
    fixture.componentRef.setInput('me', { ...BASE, ...me });
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ProfileIdentityComponent],
      providers: [
        provideFakeI18n({
          'profile.identity.legajo': 'Legajo',
          'profile.activity.last': 'Último acceso',
          'navbar.roles.STUDENT': 'Alumno',
          'navbar.roles.PROFESSOR': 'Profesor',
          'profile.photo.remove': 'Quitar foto',
          'profile.banner.change': 'Cambiar banner',
          'profile.banner.remove': 'Quitar banner',
          'profile.photo.add': 'Agregar foto',
          'profile.photo.change': 'Cambiar foto',
          'profile.identity.verified': 'Verificado',
        }),
      ],
    });
    fixture = TestBed.createComponent(ProfileIdentityComponent);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('titles the page with the full name and shows the role', () => {
    render({});

    const heading = (fixture.nativeElement as HTMLElement).querySelector('h1');
    expect(heading?.textContent?.trim()).toBe('Matías Peralta');
    expect(text()).toContain('Alumno');
  });

  it('always shows the legajo of a student, even when missing', () => {
    render({ legajo: undefined });

    expect(text()).toContain('Legajo');
    expect(text()).toContain('—');
  });

  it('hides the legajo of a professor who has none', () => {
    render({ role: 'PROFESSOR', legajo: undefined });

    expect(text()).toContain('Profesor');
    expect(text()).not.toContain('Legajo');
  });

  it('shows how long ago the account last signed in next to the other facts', () => {
    fixture.componentRef.setInput('lastAccessAt', new Date(Date.now() - 5 * 60_000).toISOString());
    render({});

    const facts = (fixture.nativeElement as HTMLElement).querySelector('dl.facts');
    expect(facts?.textContent).toContain('Último acceso');
    expect(facts?.textContent).toMatch(/\d+ min/);
  });

  it('leaves the last access out when it is missing or not a date', () => {
    render({});
    expect(text()).not.toContain('Último acceso');

    fixture.componentRef.setInput('lastAccessAt', 'never');
    fixture.detectChanges();
    expect(text()).not.toContain('Último acceso');
  });

  /** Opens the photo menu (rendered in a CDK overlay, outside the fixture) and returns its entry. */
  function photoMenuItem(label: string): HTMLButtonElement | undefined {
    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('generic-dropdown button')
      ?.click();
    fixture.detectChanges();
    return Array.from(document.querySelectorAll<HTMLButtonElement>('[role="menuitem"]')).find(b =>
      b.textContent?.includes(label),
    );
  }

  it('does not mark a verified email', () => {
    render({ emailVerified: true });

    expect(text()).toContain('usuario115@example.com');
    expect(text()).not.toContain('Verificado');
  });

  it('lets the user remove the photo from the menu only when there is one', () => {
    render({ avatarUrl: null });
    expect(photoMenuItem('Quitar foto')?.disabled).toBe(true);
  });

  it('removes the current photo from the menu', () => {
    render({ avatarUrl: 'https://cdn.test/me.png' });
    const img = (fixture.nativeElement as HTMLElement).querySelector('generic-avatar img');
    expect(img?.getAttribute('src')).toBe('https://cdn.test/me.png');

    let removed = 0;
    fixture.componentInstance.photoRemove.subscribe(() => removed++);
    photoMenuItem('Quitar foto')?.click();
    expect(removed).toBe(1);
  });

  it('opens the file picker from "Agregar foto"', () => {
    render({});
    const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      '.photo-col [hidden] input[type="file"]',
    );
    let opened = 0;
    input?.addEventListener('click', event => {
      event.preventDefault();
      opened++;
    });

    photoMenuItem('Agregar foto')?.click();
    expect(opened).toBe(1);
  });

  it('shows, replaces and removes the banner', () => {
    render({ bannerUrl: 'https://cdn.test/banner.webp' });

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector<HTMLImageElement>('.banner img')?.src).toContain('banner.webp');

    let removed = 0;
    fixture.componentInstance.bannerRemove.subscribe(() => removed++);
    const remove = Array.from(element.querySelectorAll('button')).find(button =>
      button.textContent?.includes('Quitar banner'),
    );
    remove?.click();
    expect(removed).toBe(1);
  });

  it('uses the banner fallback and announces upload errors', () => {
    fixture.componentRef.setInput('bannerError', 'El banner no es válido.');
    render({ bannerUrl: null });

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('.banner.fallback')).not.toBeNull();
    expect(element.querySelector('.banner-status [role="alert"]')?.textContent).toContain(
      'El banner no es válido.',
    );
  });

  it('shows a replacement banner after the previous URL failed', () => {
    render({ bannerUrl: 'https://cdn.test/expired.webp' });
    const element = fixture.nativeElement as HTMLElement;
    element.querySelector<HTMLImageElement>('.banner img')?.dispatchEvent(new Event('error'));
    fixture.detectChanges();
    expect(element.querySelector('.banner.fallback')).not.toBeNull();

    render({ bannerUrl: 'https://cdn.test/replacement.webp' });

    expect(element.querySelector<HTMLImageElement>('.banner img')?.src).toContain(
      'replacement.webp',
    );
    expect(element.querySelector('.banner.fallback')).toBeNull();
  });
});
