import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TeacherStudentPickerComponent } from './teacher-student-picker.component';

describe('TeacherStudentPickerComponent', () => {
  let fixture: ComponentFixture<TeacherStudentPickerComponent>;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [TeacherStudentPickerComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(TeacherStudentPickerComponent);
    fixture.componentRef.setInput('cohorts', [
      { id: 'c-1', name: 'Algoritmos II', status: 'ARCHIVED' },
    ]);
    fixture.componentRef.setInput('students', [{ userId: 's-1', name: 'Ana Pérez' }]);
    fixture.componentRef.setInput('selectedCohortId', 'c-1');
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  it('lists the cohort and the students', () => {
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Algoritmos II');
    expect(text).toContain('Ana Pérez');
  });

  it('emits the picked student when the teacher opens a chat', () => {
    const emitted = vi.fn();
    fixture.componentInstance.openChat.subscribe(emitted);
    const button = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ).find(candidate => candidate.textContent?.includes('Abrir chat'));

    button?.click();

    expect(emitted).toHaveBeenCalledWith({ userId: 's-1', name: 'Ana Pérez' });
  });

  it('emits the selected cohort', () => {
    const emitted = vi.fn();
    fixture.componentInstance.cohortSelected.subscribe(emitted);
    const button = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ).find(candidate => candidate.textContent?.includes('Algoritmos II'));

    button?.click();

    expect(emitted).toHaveBeenCalledWith('c-1');
  });
});
