import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { ManageForbiddenStateComponent } from './manage-forbidden-state.component';

describe('ManageForbiddenStateComponent', () => {
  let fixture: ComponentFixture<ManageForbiddenStateComponent>;

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ManageForbiddenStateComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(ManageForbiddenStateComponent);
    fixture.detectChanges();
  });

  it('renders a section, not a main, as its root element', () => {
    expect(element().querySelector('section')).not.toBeNull();
    expect(element().querySelector('main')).toBeNull();
  });

  it('gives the page its only h1, since it replaces the market header', () => {
    const headings = Array.from(element().querySelectorAll('h1'));
    expect(headings.map(heading => heading.textContent?.trim())).toEqual(['Gestión de la tienda']);
  });

  it('shows the forbidden title and description', () => {
    expect(element().textContent).toContain('No tenés permisos para gestionar esta vitrina');
    expect(element().textContent).toContain(
      'Solo docentes del curso, gestores y administradores pueden gestionar su catálogo.',
    );
  });

  it('navigates back to the marketplace when the action is activated', () => {
    const router = TestBed.inject(Router);
    const navigateSpy = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    const button = element().querySelector<HTMLAnchorElement>('generic-empty-state a');
    expect(button).not.toBeNull();
    button?.click();

    expect(navigateSpy).toHaveBeenCalledTimes(1);
    expect(navigateSpy.mock.calls[0]?.[0].toString()).toBe('/marketplace');
  });

  it('makes the action keyboard-reachable with an accessible name', () => {
    const button = element().querySelector<HTMLAnchorElement>('generic-empty-state a');
    expect(button?.textContent?.trim()).toBe('Volver a la tienda');
    expect(button?.tabIndex).not.toBe(-1);
  });
});
