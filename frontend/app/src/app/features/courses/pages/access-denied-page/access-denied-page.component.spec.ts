import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AccessDeniedPageComponent } from './access-denied-page.component';

describe('AccessDeniedPageComponent', () => {
  let fixture: ComponentFixture<AccessDeniedPageComponent>;
  let root: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AccessDeniedPageComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(AccessDeniedPageComponent);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  });

  it('renders a heading announcing the denial', () => {
    const heading = root.querySelector('h1');
    expect(heading?.textContent).toContain('Acceso denegado');
  });

  it('moves keyboard focus to the heading so the redirect does not lose it', () => {
    const heading = root.querySelector('h1');
    expect(heading?.getAttribute('tabindex')).toBe('-1');
    expect(document.activeElement).toBe(heading);
  });

  it('explains the denial in plain text, not only through an icon', () => {
    expect(root.textContent).toContain('No tenés permisos para acceder a este curso');
  });

  it('offers the way out as a real link to the courses list, not a navigation on click', () => {
    const link = root.querySelector<HTMLAnchorElement>('.actions a');

    expect(link?.getAttribute('href')).toBe('/courses');
    expect(link?.textContent).toContain('Volver a mis cursos');
  });

  it('draws the way out as the primary action, not the legacy cyan variant', () => {
    const link = root.querySelector('.actions a');

    expect(link?.classList.contains('tpi-btn-primary')).toBe(true);
    expect(root.querySelector('.tpi-btn-cyan')).toBeNull();
  });
});
