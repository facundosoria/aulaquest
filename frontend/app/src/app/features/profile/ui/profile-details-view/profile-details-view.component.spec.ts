import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ProfileDetails } from '../../data-access/profile-details.models';
import { ProfileDetailsViewComponent } from './profile-details-view.component';

const details: ProfileDetails = {
  country: 'AR',
  city: 'Córdoba',
  timeZone: 'America/Argentina/Cordoba',
  description: null,
  emailVisibleToCourse: true,
  firstAccessAt: null,
  lastAccessAt: null,
  workplace: 'UTN FRC',
  socialLinks: ['https://www.linkedin.com/in/alguien'],
};

describe('ProfileDetailsViewComponent', () => {
  let fixture: ComponentFixture<ProfileDetailsViewComponent>;
  let host: HTMLElement;

  function render(value: ProfileDetails, label?: string): void {
    TestBed.configureTestingModule({
      imports: [ProfileDetailsViewComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ProfileDetailsViewComponent);
    fixture.componentRef.setInput('details', value);
    if (label) fixture.componentRef.setInput('emailVisibleLabel', label);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;
  }

  it('shows the country, city, time zone, workplace and the e-mail flag', () => {
    render(details);

    const text = host.textContent ?? '';
    expect(text).toContain('Argentina');
    expect(text).toContain('Córdoba');
    expect(text).toContain('UTN FRC');
    expect(text).toContain('Mostrar mi email');
  });

  it('names the place a province for Argentina and a city for any other country', () => {
    render(details);
    const labels = (): string[] =>
      Array.from(host.querySelectorAll('.detail-item dt')).map(dt => dt.textContent?.trim() ?? '');
    expect(labels()).toContain('Provincia');
    expect(labels()).not.toContain('Ciudad');

    fixture.destroy();
    TestBed.resetTestingModule();
    render({ ...details, country: 'UY', city: 'Montevideo' });
    expect(labels()).toContain('Ciudad');
    expect(labels()).not.toContain('Provincia');
  });

  it('keeps calling a city saved before the province list a city', () => {
    render({ ...details, country: 'AR', city: 'Rosario' });
    const labels = Array.from(host.querySelectorAll('.detail-item dt')).map(
      dt => dt.textContent?.trim() ?? '',
    );
    expect(labels).toContain('Ciudad');
    expect(labels).not.toContain('Provincia');
  });

  it('shows "not set" for what the account never filled in', () => {
    render({ ...details, country: null, city: '  ', workplace: null, socialLinks: [] });

    const values = Array.from(host.querySelectorAll('.detail-item dd')).map(dd =>
      dd.textContent?.trim(),
    );
    expect(values.filter(value => value === 'Sin especificar').length).toBeGreaterThanOrEqual(3);
    expect(host.querySelectorAll('a.social-link').length).toBe(0);
  });

  it('links to the profiles the account filled in', () => {
    render(details);

    const links = host.querySelectorAll<HTMLAnchorElement>('a.social-link');
    expect(links.length).toBe(1);
    expect(links[0].href).toBe('https://www.linkedin.com/in/alguien');
  });

  it('words the e-mail row for another account when asked to', () => {
    render(details, 'profile.details.emailVisibleToCourse');

    expect(host.textContent).toContain('Email visible para el curso');
    expect(host.textContent).not.toContain('Mostrar mi email');
  });

  it('has no control to edit anything', () => {
    render(details);

    expect(host.querySelector('button, input, select, textarea, form')).toBeNull();
  });
});
