import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Component } from '@angular/core';
import { beforeEach, describe, expect, it } from 'vitest';

import { SystemSettingsService } from '../../config/system-settings';
import { createSystemSettingsStub } from '../../config/system-settings/system-settings.testing';
import { provideFakeI18n } from '../../i18n/i18n-testing';
import { OrganizationBrandComponent } from './organization-brand.component';

@Component({ standalone: true, template: '' })
class PageStub {}

describe('OrganizationBrandComponent', () => {
  let fixture: ComponentFixture<OrganizationBrandComponent>;
  let settings: ReturnType<typeof createSystemSettingsStub>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const logo = (): HTMLImageElement | null => host().querySelector('img.brand-logo');

  beforeEach(() => {
    settings = createSystemSettingsStub();
    TestBed.configureTestingModule({
      imports: [OrganizationBrandComponent],
      providers: [
        provideRouter([{ path: 'admin', component: PageStub }]),
        provideFakeI18n({
          'navbar.home': 'Ir al inicio',
          'organization.platform.navigation.brand': 'Plataforma',
        }),
        { provide: SystemSettingsService, useValue: settings },
      ],
    });
    fixture = TestBed.createComponent(OrganizationBrandComponent);
    fixture.componentRef.setInput('homePath', '/admin');
    fixture.detectChanges();
  });

  it('shows the neutral platform brand when no organization name or logo is available', () => {
    expect(logo()).toBeNull();
    expect(host().textContent).toContain('Plataforma');
  });

  it('labels the link and points it at the role home', () => {
    const link = host().querySelector('a.brand-link')!;
    expect(link.getAttribute('href')).toBe('/admin');
    expect(link.getAttribute('aria-label')).toBe('Ir al inicio');
  });

  it('draws the configured logo instead of the institutional text', () => {
    const src = 'data:image/png;base64,iVBORw0KGgo=';
    settings.settings.set({ ...settings.settings(), organizationLogo: src });
    fixture.detectChanges();

    expect(logo()?.getAttribute('src')).toBe(src);
    expect(host().textContent).not.toContain('Plataforma');
  });

  it('falls back to the neutral platform brand when the logo does not load', () => {
    settings.settings.set({
      ...settings.settings(),
      organizationLogo: 'data:image/png;base64,iVBORw0KGgo=',
    });
    fixture.detectChanges();

    logo()!.dispatchEvent(new Event('error'));
    fixture.detectChanges();

    expect(logo()).toBeNull();
    expect(host().textContent).toContain('Plataforma');
  });

  it('tries a newly configured logo after another one failed', () => {
    settings.settings.set({
      ...settings.settings(),
      organizationLogo: 'data:image/png;base64,AAAA',
    });
    fixture.detectChanges();
    logo()!.dispatchEvent(new Event('error'));
    fixture.detectChanges();
    expect(logo()).toBeNull();

    const next = 'data:image/png;base64,BBBB';
    settings.settings.set({ ...settings.settings(), organizationLogo: next });
    fixture.detectChanges();

    expect(logo()?.getAttribute('src')).toBe(next);
  });

  it('shows an organization name alongside its logo', () => {
    const systemLogo = 'data:image/png;base64,AAAA';
    const organizationLogo = 'data:image/png;base64,BBBB';
    settings.settings.set({ ...settings.settings(), organizationLogo: systemLogo });
    fixture.componentRef.setInput('customBrand', true);
    fixture.componentRef.setInput('organizationName', 'Facultad de Ingeniería');
    fixture.componentRef.setInput('organizationLogoUrl', organizationLogo);
    fixture.detectChanges();

    expect(logo()?.getAttribute('src')).toBe(organizationLogo);
    expect(host().textContent).toContain('Facultad de Ingeniería');
    expect(host().querySelector('a.brand-link')?.getAttribute('aria-label')).toBe(
      'Facultad de Ingeniería',
    );
  });

  it('shows the organization name when no organization logo is configured', () => {
    fixture.componentRef.setInput('customBrand', true);
    fixture.componentRef.setInput('organizationName', 'Facultad de Ingeniería');
    fixture.componentRef.setInput('organizationLogoUrl', null);
    fixture.detectChanges();

    expect(logo()).toBeNull();
    expect(host().textContent).toContain('Facultad de Ingeniería');
  });

  it('falls back to the system logo when the organization has none of its own', () => {
    const systemLogo = 'data:image/png;base64,AAAA';
    settings.settings.set({ ...settings.settings(), organizationLogo: systemLogo });
    fixture.componentRef.setInput('customBrand', true);
    fixture.componentRef.setInput('organizationName', 'Facultad de Ingeniería');
    fixture.componentRef.setInput('organizationLogoUrl', null);
    fixture.detectChanges();

    expect(logo()?.getAttribute('src')).toBe(systemLogo);
    expect(host().textContent).toContain('Facultad de Ingeniería');
  });

  it('uses the neutral platform brand when organization branding has no name', () => {
    fixture.componentRef.setInput('customBrand', true);
    fixture.componentRef.setInput('organizationName', '   ');
    fixture.detectChanges();

    expect(host().textContent).toContain('Plataforma');
    expect(host().querySelector('a.brand-link')?.getAttribute('aria-label')).toBe('Plataforma');
  });

  it('supports overriding logo max-height via a CSS custom property', () => {
    const systemLogo = 'data:image/png;base64,AAAA';
    settings.settings.set({ ...settings.settings(), organizationLogo: systemLogo });
    fixture.detectChanges();

    host().style.setProperty('--brand-logo-max-height', '2rem');
    fixture.detectChanges();

    const brandLink = host().querySelector<HTMLElement>('a.brand-link')!;
    const brandImg = host().querySelector<HTMLImageElement>('img.brand-logo')!;
    expect(brandLink).not.toBeNull();
    expect(brandImg).not.toBeNull();
    expect(host().style.getPropertyValue('--brand-logo-max-height')).toBe('2rem');
  });
});
