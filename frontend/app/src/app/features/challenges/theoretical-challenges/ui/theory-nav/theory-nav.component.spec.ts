import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { describe, it, expect, beforeEach } from 'vitest';

import { TheoryNavComponent } from './theory-nav.component';

describe('TheoryNavComponent', () => {
  const render = (): {
    fixture: ComponentFixture<TheoryNavComponent>;
    component: TheoryNavComponent;
  } => {
    const fixture = TestBed.createComponent(TheoryNavComponent);
    fixture.detectChanges();
    return { fixture, component: fixture.componentInstance };
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideRouter([{ path: '**', children: [] }])],
    });
  });

  it('renders recalculation conflicts and integrity review, without the course queue or the generator (HU120)', () => {
    const { fixture } = render();
    const root = fixture.nativeElement as HTMLElement;
    const links = root.querySelectorAll('nav a');

    expect(links.length).toBe(2);
    expect(links[0]?.textContent?.trim()).toBe('Conflictos de recálculo');
    expect(links[0]?.getAttribute('href')).toBe('/challenges/theoretical/recalculation-conflicts');
    expect(links[1]?.textContent?.trim()).toBe('Revisión de integridad');
    expect(links[1]?.getAttribute('href')).toBe('/challenges/theoretical/integrity');
  });

  it('no longer offers the quiz list or the question bank as tabs', () => {
    const { fixture } = render();
    const hrefs = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('nav a')).map(
      link => link.getAttribute('href'),
    );

    expect(hrefs).not.toContain('/challenges/theoretical/corrections');
    expect(hrefs).not.toContain('/challenges/theoretical/quizzes');
    expect(hrefs).not.toContain('/challenges/theoretical/bank');
  });

  it('marks the entry point of the current page with aria-current', async () => {
    const { fixture } = render();
    await TestBed.inject(Router).navigateByUrl('/challenges/theoretical/integrity');
    fixture.detectChanges();
    await fixture.whenStable();

    const current = (fixture.nativeElement as HTMLElement).querySelectorAll(
      'nav a[aria-current="page"]',
    );
    expect(current.length).toBe(1);
    expect(current[0]?.textContent?.trim()).toBe('Revisión de integridad');
  });

  it('compares the URL by segment, not by substring', async () => {
    const { fixture, component } = render();
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/challenges/theoretical/integrity-report?from=/integrity#x');
    fixture.detectChanges();
    expect(component.activeId()).toBe('');
    await router.navigateByUrl('/challenges/theoretical/recalculation-conflicts?back=/integrity');
    fixture.detectChanges();
    expect(component.activeId()).toBe('recalculation');
    await router.navigateByUrl('/o/academy/challenges/theoretical/integrity?tab=1');
    fixture.detectChanges();
    expect(component.activeId()).toBe('integrity');
  });

  it('has no back link of its own: the breadcrumb goes up to the catalog', () => {
    const { fixture } = render();

    expect((fixture.nativeElement as HTMLElement).querySelector('generic-back-link')).toBeNull();
  });
});
