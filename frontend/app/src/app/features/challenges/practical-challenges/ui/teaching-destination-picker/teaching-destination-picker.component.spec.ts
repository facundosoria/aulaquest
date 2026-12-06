import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { TeachingDestinationPickerComponent } from './teaching-destination-picker.component';

describe('TeachingDestinationPickerComponent', () => {
  let fixture: ComponentFixture<TeachingDestinationPickerComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TeachingDestinationPickerComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(TeachingDestinationPickerComponent);
    fixture.componentRef.setInput('options', {
      courses: [
        { value: 'course-a', label: 'A' },
        { value: 'course-b', label: 'B' },
      ],
      cohorts: [
        { value: 'cohort-a', courseId: 'course-a', label: 'A — 2026' },
        { value: 'cohort-b', courseId: 'course-b', label: 'B — 2026' },
      ],
    });
    fixture.detectChanges();
  });

  it('shows only one required selector with cohorts from every course', () => {
    const selects = (fixture.nativeElement as HTMLElement).querySelectorAll('select');
    expect(selects.length).toBe(1);
    expect(selects[0].required).toBe(true);
    expect(Array.from(selects[0].options).map(option => option.value)).toContain('cohort-a');
    expect(Array.from(selects[0].options).map(option => option.value)).toContain('cohort-b');
  });

  it('derives the course and replaces both identifiers when switching cohorts', () => {
    fixture.componentInstance.chooseCohort('cohort-a');
    expect(fixture.componentInstance.selection()).toEqual({
      courseId: 'course-a',
      cohortId: 'cohort-a',
    });
    fixture.componentInstance.chooseCohort('cohort-b');
    expect(fixture.componentInstance.selection()).toEqual({
      courseId: 'course-b',
      cohortId: 'cohort-b',
    });
  });

  it('shows a failed load as an alert with its retry, as the only message', () => {
    const retries: unknown[] = [];
    fixture.componentInstance.retry.subscribe(() => retries.push(true));
    fixture.componentRef.setInput('failed', true);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const alert = host.querySelector('app-error-state [role="alert"]');
    expect(alert?.textContent).toContain('No se pudieron cargar tus comisiones');
    alert?.querySelector<HTMLButtonElement>('generic-button button')?.click();
    expect(retries.length).toBe(1);
  });

  it('clears destination when the selection is empty or unknown', () => {
    fixture.componentInstance.chooseCohort('cohort-a');
    fixture.componentInstance.chooseCohort('');
    expect(fixture.componentInstance.selection()).toBeUndefined();
    fixture.componentInstance.chooseCohort('unknown');
    expect(fixture.componentInstance.selection()).toBeUndefined();
  });
});
