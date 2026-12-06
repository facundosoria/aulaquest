import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { Router, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { IntegrityReviewList } from '../../data-access/integrity-review.models';
import { IntegrityReviewService } from '../../data-access/integrity-review.service';
import { IntegrityReviewPageComponent } from './integrity-review-page.component';

describe('IntegrityReviewPageComponent', () => {
  let fixture: ComponentFixture<IntegrityReviewPageComponent>;
  /** The active course of the context: the last one the professor opened (null when none). */
  const activeCourse = signal<{ id: string } | null>(null);
  /** Whether the reader may open the Entregas tab; GESTOR and ADMIN readers may not. */
  let canAuthor = true;
  const result = signal<IntegrityReviewList | undefined>({
    items: [
      {
        evaluationId: 'eval-1',
        contentId: 'content-1',
        challengeId: 'challenge-1',
        contentTitle: 'Parcial 1',
        attemptLabel: 'Intento 2',
        studentName: 'Ana Pérez',
        submittedAt: '2026-10-20T12:00:00Z',
        openFlags: 2,
        flaggedQuestions: 1,
      },
    ],
    page: 0,
    size: 10,
    total: 1,
  });
  const page = signal(0);
  const size = signal(10);
  const challengeId = signal('');
  const cohortId = signal('');
  const challengeTitles = signal(
    new Map([
      ['challenge-1', 'Parcial de Java'],
      ['challenge-2', 'Arreglos'],
    ]),
  );
  const service = {
    list: { value: result, isLoading: signal(false), error: signal(undefined), reload: vi.fn() },
    page,
    size,
    challengeId,
    cohortId,
    challengeTitles,
    filterTitles: challengeTitles,
    titleOf: (id: string | null): string | undefined =>
      id ? challengeTitles().get(id) : undefined,
  };
  beforeEach(() => {
    activeCourse.set({ id: 'cohort-1' });
    canAuthor = true;
    TestBed.configureTestingModule({
      imports: [IntegrityReviewPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: IntegrityReviewService, useValue: service },
        { provide: CohortContextFacade, useValue: { cohort: activeCourse } },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean => capability !== 'authorChallenges' || canAuthor,
          },
        },
      ],
    });
    fixture = TestBed.createComponent(IntegrityReviewPageComponent);
    fixture.detectChanges();
  });
  it('has the shared page header: one level-1 title and the view toggle', () => {
    const root = fixture.nativeElement as HTMLElement;
    const titles = root.querySelectorAll('[role="heading"][aria-level="1"]');
    expect(titles.length).toBe(1);
    expect(titles[0]?.textContent).toContain('Revisión de integridad');
    expect(root.querySelector('app-page generic-view-toggle')).not.toBeNull();
  });

  it('shows the retry button inside the error state and reads the list again', () => {
    service.list.error.set(new Error('boom') as never);
    try {
      fixture.detectChanges();

      const retry = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        'generic-empty-state button',
      );
      expect(retry).not.toBeNull();
      retry!.click();

      expect(service.list.reload).toHaveBeenCalled();
    } finally {
      service.list.error.set(undefined);
    }
  });

  it('lists the attempt and navigates to its detail', () => {
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Parcial de Java');
    expect(root.textContent).not.toContain('content-1');
    expect(root.querySelector('a[href*="eval-1"]')).not.toBeNull();
    expect(root.textContent).toContain('Ana Pérez');
  });
  it('reads the course and the challenge from the URL, and goes back to that course instead of the global tabs', async () => {
    await TestBed.inject(Router).navigateByUrl('/?cohortId=cohort-9&challengeId=challenge-2');
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(cohortId()).toBe('cohort-9');
    expect(challengeId()).toBe('challenge-2');
    expect(root.querySelector('app-theory-nav')).toBeNull();
    // Back to the tracking it was opened from, as the shell back link and not as a loose link.
    const back = root.querySelector('app-back-link a');
    expect(back?.getAttribute('href')).toBe('/challenges/challenge-2/tracking?cohortId=cohort-9');
    expect(back?.textContent).toContain('Seguimiento de entregas');
    // The detail is a button, not a blue word.
    const detail = root.querySelector('.review-foot a');
    expect(detail?.className).toContain('tpi-btn');
    expect(detail?.getAttribute('href')).toContain('cohortId=cohort-9');
  });
  it('goes back to the challenge it was opened from, however the filter is changed afterwards', async () => {
    await TestBed.inject(Router).navigateByUrl('/?cohortId=cohort-9&challengeId=challenge-2');
    fixture.detectChanges();

    challengeId.set('challenge-1');
    fixture.detectChanges();

    const back = (fixture.nativeElement as HTMLElement).querySelector('app-back-link a');
    expect(back?.getAttribute('href')).toBe('/challenges/challenge-2/tracking?cohortId=cohort-9');
  });
  it('opened from a challenge, names it and offers no filter to other challenges', async () => {
    await TestBed.inject(Router).navigateByUrl('/?cohortId=cohort-9&challengeId=challenge-2');
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.toolbar generic-select')).toBeNull();
    expect(root.querySelector('.challenge-context')?.textContent).toContain('Desafío:');
    expect(challengeId()).toBe('challenge-2');
  });
  it('goes back to the Entregas tab of the course when it has no challenge of origin', async () => {
    await TestBed.inject(Router).navigateByUrl('/?cohortId=cohort-9');
    fixture.detectChanges();

    const back = (fixture.nativeElement as HTMLElement).querySelector('app-back-link a');
    expect(back?.getAttribute('href')).toBe('/courses/cohort-9/submissions');
    expect(back?.textContent).toContain('Entregas');
  });
  it('goes back to the gradebook when the reader cannot open the Entregas tab', async () => {
    canAuthor = false;
    fixture = TestBed.createComponent(IntegrityReviewPageComponent);
    await TestBed.inject(Router).navigateByUrl('/?cohortId=cohort-9');
    fixture.detectChanges();

    const back = (fixture.nativeElement as HTMLElement).querySelector('app-back-link a');
    expect(back?.getAttribute('href')).toBe('/courses/cohort-9/grades');
  });
  it('shows the global tabs and asks for no course when opened on its own', () => {
    activeCourse.set(null);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(cohortId()).toBe('');
    expect(root.querySelector('app-theory-nav')).not.toBeNull();
    expect(root.querySelector('app-back-link')).toBeNull();
  });
  it('asks for a course instead of saying there are no alerts when there is none to read', () => {
    activeCourse.set(null);
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Elegí un curso para revisar la integridad');
    expect(text).not.toContain('No hay alertas abiertas');
    expect(text).not.toContain('Ana Pérez');
    expect(cohortId()).toBe('');
    expect(service.cohortId()).toBe('');
  });
  it('lists the alerts of the active course of the context when the URL has no course', () => {
    activeCourse.set({ id: 'cohort-7' });
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(service.cohortId()).toBe('cohort-7');
    expect(root.textContent).not.toContain('Elegí un curso para revisar la integridad');
    expect(root.textContent).toContain('Ana Pérez');
  });
  it('goes back to the first page when the active course of the context changes', () => {
    activeCourse.set({ id: 'cohort-7' });
    fixture.detectChanges();
    page.set(3);

    activeCourse.set({ id: 'cohort-8' });
    fixture.detectChanges();

    expect(service.cohortId()).toBe('cohort-8');
    expect(page()).toBe(0);
  });
  it('prefers the course in the URL over the active course of the context', async () => {
    activeCourse.set({ id: 'cohort-7' });
    await TestBed.inject(Router).navigateByUrl('/?cohortId=cohort-9');
    fixture.detectChanges();

    expect(service.cohortId()).toBe('cohort-9');
  });
  it('shows the unavailable-student label when the name is null', () => {
    result.update(
      value =>
        value && { ...value, items: value.items.map(item => ({ ...item, studentName: null })) },
    );
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Nombre no disponible');
  });
  it('uses the singular for one open alert and one flagged question', () => {
    result.update(
      value => value && { ...value, items: value.items.map(item => ({ ...item, openFlags: 1 })) },
    );
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('1 alerta abierta');
    expect(text).toContain('1 pregunta señalada');
  });
  it('names an attempt whose challenge the engine does not list with a generic title', () => {
    result.update(
      value =>
        value && { ...value, items: value.items.map(item => ({ ...item, challengeId: 'other' })) },
    );
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Desafío sin nombre');
  });
  it('filters by the professor challenges by title, sorted, and resets to the first page', () => {
    const options = (
      fixture.componentInstance as unknown as { challengeOptions(): { label: string }[] }
    ).challengeOptions();
    expect(options.map(option => option.label)).toEqual([
      'Todos los desafíos',
      'Arreglos',
      'Parcial de Java',
    ]);
    page.set(3);
    (fixture.componentInstance as unknown as { setChallenge(value: string): void }).setChallenge(
      'challenge-1',
    );
    expect(challengeId()).toBe('challenge-1');
    expect(page()).toBe(0);
  });
});
