import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { BackLinkComponent } from './back-link.component';

describe('BackLinkComponent', () => {
  function render(inputs: Record<string, unknown>): HTMLElement {
    TestBed.configureTestingModule({
      imports: [BackLinkComponent],
      providers: [provideRouter([])],
    });
    const fixture = TestBed.createComponent(BackLinkComponent);
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('is a link of the app with the destination and the kit arrow', () => {
    const host = render({ to: '/attempts', label: 'Mis intentos' });
    const link = host.querySelector('a');

    expect(link?.getAttribute('href')).toBe('/attempts');
    expect(link?.textContent).toContain('Mis intentos');
    expect(link?.hasAttribute('aria-label')).toBe(false);
    expect(host.querySelector('generic-icon[name="arrow-left"]')).not.toBeNull();
  });

  it('preserves an explicit fragment alongside the destination path', () => {
    const host = render({
      to: '/o/tup/courses/c/general',
      fragment: 'section-1',
      label: 'Volver al curso',
    });

    expect(host.querySelector('a')?.getAttribute('href')).toBe(
      '/o/tup/courses/c/general#section-1',
    );
    expect(host.querySelector('a')?.textContent).toContain('Volver al curso');
  });

  it('names the action for screen readers, keeping the visible text in the name', () => {
    const host = render({
      to: '/attempts',
      label: 'Mis intentos',
      ariaLabel: 'Volver a Mis intentos',
    });

    expect(host.querySelector('a')?.getAttribute('aria-label')).toBe('Volver a Mis intentos');
  });

  it('keeps the query it is given, to return to a tab', () => {
    const host = render({
      to: ['/courses', 'c1', 'ai-consumption', 'calibration'],
      queryParams: { tab: 'rubric' },
      label: 'Volver',
    });

    expect(host.querySelector('a')?.getAttribute('href')).toBe(
      '/courses/c1/ai-consumption/calibration?tab=rubric',
    );
  });

  it('accepts a ready UrlTree with its own query', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const tree = TestBed.inject(Router).parseUrl('/profile?tab=security&section=sessions');
    TestBed.resetTestingModule();
    const host = render({ to: tree, label: 'Volver' });

    expect(host.querySelector('a')?.getAttribute('href')).toBe(
      '/profile?tab=security&section=sessions',
    );
  });

  it('parses a string destination containing a query string into a UrlTree', () => {
    const host = render({
      to: '/roadmap/teacher/course/c1/map?roadmap=rm-2&group=g1',
      label: 'Volver al mapa',
    });

    expect(host.querySelector('a')?.getAttribute('href')).toBe(
      '/roadmap/teacher/course/c1/map?roadmap=rm-2&group=g1',
    );
  });

  it('parses a string destination containing a fragment into a UrlTree', () => {
    const host = render({
      to: '/courses/c1/general#section-1',
      label: 'Volver',
    });

    expect(host.querySelector('a')?.getAttribute('href')).toBe('/courses/c1/general#section-1');
  });
});
