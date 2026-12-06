import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  StudentException,
  localDateTimeOf,
} from '../../../../roadmap/data-access/student-exceptions/student-exception.models';

import { StudentExceptionDrawerComponent } from './student-exception-drawer.component';

const EXISTING: StudentException = {
  studentId: 'student-1',
  availableUntil: null,
  allowedRetries: 3,
  note: 'Viaje oficial',
  createdBy: 'prof-1',
  createdAt: '2026-11-13T10:00:00Z',
  updatedBy: 'prof-1',
  updatedAt: '2026-11-13T10:00:00Z',
};

describe('StudentExceptionDrawerComponent', () => {
  let fixture: ComponentFixture<StudentExceptionDrawerComponent>;
  let component: StudentExceptionDrawerComponent;

  const create = (
    inputs: Partial<{ current: StudentException | null; saving: boolean }> = {},
  ): void => {
    fixture = TestBed.createComponent(StudentExceptionDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('studentName', 'Ana Perez');
    fixture.componentRef.setInput('current', inputs.current ?? null);
    fixture.componentRef.setInput('saving', inputs.saving ?? false);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [StudentExceptionDrawerComponent],
      providers: [provideSpanishI18n()],
    });
  });

  it('starts empty when the student has no exception yet', () => {
    create();
    expect(component.until()).toBe('');
    expect(component.retries()).toBe('');
    expect(component.note()).toBe('');
  });

  it('starts from the exception the student already has', () => {
    create({ current: EXISTING });
    expect(component.retries()).toBe('3');
    expect(component.note()).toBe('Viaje oficial');
  });

  it('asks for a value before anything else: both empty is refused without emitting', () => {
    create();
    const saved = vi.fn();
    component.saved.subscribe(saved);
    component.save();
    expect(component.shownProblem()).toBe('empty');
    expect(saved).not.toHaveBeenCalled();
  });

  it('emits extra attempts alone, without a closing time, as the request', () => {
    create();
    const saved = vi.fn();
    component.saved.subscribe(saved);
    component.retries.set('2');
    component.note.set('  Certificado médico  ');
    component.save();
    expect(saved).toHaveBeenCalledWith({
      availableUntil: null,
      allowedRetries: 2,
      note: 'Certificado médico',
    });
  });

  it('refuses a closing time in the past and shows it only after trying to save', () => {
    create();
    component.until.set('2020-01-01T10:00');
    expect(component.untilError()).toBe('');
    component.save();
    expect(component.untilError()).toBe('studentException.validation.pastDate');
  });

  it('checks the closing time against the clock at the moment of saving, not when it was typed', () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    try {
      vi.setSystemTime(new Date('2030-01-10T10:00:00Z'));
      create();
      component.until.set(localDateTimeOf('2030-01-10T10:05:00Z'));
      const saved = vi.fn();
      component.saved.subscribe(saved);
      expect(component.problem()).toBe('');
      vi.setSystemTime(new Date('2030-01-10T10:10:00Z'));
      component.save();
      expect(component.untilError()).toBe('studentException.validation.pastDate');
      expect(saved).not.toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });

  it('passes the limit of the note to the field', () => {
    create();
    const area = (fixture.nativeElement as HTMLElement).querySelector('textarea');
    expect(area?.getAttribute('maxlength')).toBe('500');
  });

  it('asks again before replacing reopenings that already exist in a batch', () => {
    fixture = TestBed.createComponent(StudentExceptionDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('batchNames', ['Ana Perez', 'Luis Gomez']);
    fixture.componentRef.setInput('overwriteCount', 1);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      '1 de los alumnos elegidos ya tienen una reapertura',
    );
    const saved = vi.fn();
    component.saved.subscribe(saved);
    component.retries.set('2');
    component.save();
    expect(saved).not.toHaveBeenCalled();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Reemplazar y guardar');
    component.save();
    expect(saved).toHaveBeenCalledTimes(1);
  });

  it('refuses negative or fractional extra attempts', () => {
    create();
    component.retries.set('-1');
    component.save();
    expect(component.retriesError()).toBe('studentException.validation.negativeRetries');
    component.retries.set('1.5');
    expect(component.problem()).toBe('negativeRetries');
  });

  it('does not emit while the page is saving', () => {
    create({ saving: true });
    const saved = vi.fn();
    component.saved.subscribe(saved);
    component.retries.set('1');
    component.save();
    expect(saved).not.toHaveBeenCalled();
  });

  it('asks the page to remove the exception only when there is one', () => {
    create({ current: EXISTING });
    const removed = vi.fn();
    component.removed.subscribe(removed);
    const host = fixture.nativeElement as HTMLElement;
    const remove = Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(button =>
      button.textContent?.includes('Quitar reapertura'),
    );
    remove?.click();
    expect(removed).toHaveBeenCalledTimes(1);
  });

  it('hides the remove action when the student has no exception', () => {
    create();
    const host = fixture.nativeElement as HTMLElement;
    const buttons = Array.from(host.querySelectorAll<HTMLButtonElement>('button'));
    expect(buttons.some(button => button.textContent?.includes('Quitar reapertura'))).toBe(false);
  });

  it('reabre para varios alumnos: nombra a todos, cuenta en el título y no ofrece quitar', () => {
    fixture = TestBed.createComponent(StudentExceptionDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('batchNames', ['Ana Perez', 'Luis Gomez']);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(component.isBatch()).toBe(true);
    expect(host.textContent).toContain('Reabrir para 2 alumnos');
    expect(host.querySelector('.exception-batch')?.textContent).toContain('Ana Perez, Luis Gomez');
    const buttons = Array.from(host.querySelectorAll<HTMLButtonElement>('button'));
    expect(buttons.some(button => button.textContent?.includes('Quitar reapertura'))).toBe(false);
  });
});
