import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { OrganizationBrandPreviewComponent } from './organization-brand-preview.component';

describe('OrganizationBrandPreviewComponent', () => {
  let fixture: ComponentFixture<OrganizationBrandPreviewComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [OrganizationBrandPreviewComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(OrganizationBrandPreviewComponent);
    fixture.componentRef.setInput('name', 'Ingeniería UTN');
    fixture.detectChanges();
  });

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

  it('shows the name as it will read on the sign-in, with no caption above it', () => {
    expect(root().querySelector('.organization-brand')?.textContent?.trim()).toBe('Ingeniería UTN');
    expect(root().querySelector('.caption')).toBeNull();
    expect(root().textContent).not.toContain('Así se va a ver en el login');
  });

  it('is announced as the brand preview', () => {
    expect(root().querySelector('section')?.getAttribute('aria-label')).toBe(
      'Vista previa de la marca',
    );
  });

  it('shows the logo before the name when there is one', () => {
    fixture.componentRef.setInput('logoUrl', '/api/users/public/organizations/eng/logo/1');
    fixture.detectChanges();

    const image = root().querySelector('img.organization-logo');
    expect(image?.getAttribute('src')).toBe('/api/users/public/organizations/eng/logo/1');
    expect(image?.nextElementSibling?.textContent).toBe('Ingeniería UTN');
  });

  it('falls back to the name alone and warns when the image cannot be loaded', () => {
    fixture.componentRef.setInput('logoUrl', '/broken.png');
    fixture.detectChanges();

    root().querySelector('img')?.dispatchEvent(new Event('error'));
    fixture.detectChanges();

    expect(root().querySelector('img')).toBeNull();
    expect(root().querySelector('.logo-failed')?.getAttribute('role')).toBe('status');
    expect(root().querySelector('.organization-brand')?.textContent?.trim()).toBe('Ingeniería UTN');
  });
});
