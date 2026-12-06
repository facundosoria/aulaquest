import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericInput, GenericRadioGroup, GenericTextarea } from '@2026-p4-fe/ui';

import { provideSpanishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AuthService } from '../../../../../core/auth/auth.service';
import { providePermissionsFromAuthRole } from '../../testing-permissions';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { AppealQueueService } from '../../data-access/appeal-queue.service';
import { PendingAppeal } from '../../data-access/appeal.models';

import { appealResponseError } from '../../data-access/appeal-response';

import { AppealQueuePageComponent } from './appeal-queue-page.component';

const pendingAppeal = (overrides: Partial<PendingAppeal> = {}): PendingAppeal => ({
  appealId: 'ap-1',
  correctionId: 'corr-1',
  contentId: 'content-1',
  statement: 'Explique la herencia',
  instructions: 'Máximo 10 líneas',
  answer: 'La herencia reutiliza comportamiento',
  points: 25,
  previousPoints: 10,
  gradeScale: 100,
  reason: 'Mencioné la reutilización',
  createdAt: '2026-10-24T12:00:00Z',
  ...overrides,
});

describe('AppealQueuePageComponent (HU122)', () => {
  const pending = signal<PendingAppeal[] | undefined>(undefined);
  const isLoading = signal(false);
  const error = signal<unknown>(undefined);
  const list = {
    value: pending,
    hasValue: () => pending() !== undefined,
    isLoading,
    error,
    reload: vi.fn(),
  };
  const service = {
    pending: vi.fn((_challengeId: () => string | undefined) => list),
    resolve: vi.fn(),
  };
  let fixture: ComponentFixture<AppealQueuePageComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent?.replace(/\s+/g, ' ') ?? '';
  const render = (items: PendingAppeal[] | undefined): void => {
    pending.set(items);
    fixture = TestBed.createComponent(AppealQueuePageComponent);
    fixture.detectChanges();
  };
  const choose = (value: string): void => {
    (
      fixture.debugElement.query(By.directive(GenericRadioGroup))
        .componentInstance as GenericRadioGroup
    ).value.set(value);
    fixture.detectChanges();
  };
  const typeResponse = (value: string): void => {
    (
      fixture.debugElement.query(By.directive(GenericTextarea)).componentInstance as GenericTextarea
    ).value.set(value);
    fixture.detectChanges();
  };
  const typePoints = (value: string): void => {
    (
      fixture.debugElement.query(By.directive(GenericInput)).componentInstance as GenericInput
    ).value.set(value);
    fixture.detectChanges();
  };
  const resolve = (): void => {
    [...host().querySelectorAll('generic-button')]
      .find(element => element.textContent?.includes('Resolver apelación'))
      ?.dispatchEvent(new Event('click'));
    fixture.detectChanges();
  };

  beforeEach(() => {
    service.resolve.mockReset();
    list.reload.mockReset();
    isLoading.set(false);
    error.set(undefined);
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: AppealQueueService, useValue: service },
        { provide: AuthService, useValue: { currentUser: signal({ role: 'PROFESSOR' }) } },
        providePermissionsFromAuthRole(),
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal(null), canWrite: signal(true) },
        },
      ],
    });
  });

  it('oculta la resolución al GESTOR', () => {
    TestBed.inject(AuthService).currentUser.set({ role: 'GESTOR' } as never);
    render([pendingAppeal()]);
    expect(host().querySelector('form.resolution')).toBeNull();
  });

  it('shows the question, the answer, the appealed grade in the scale and the reason', () => {
    render([pendingAppeal({ gradeScale: 10 })]);

    expect(text()).toContain('Explique la herencia');
    expect(text()).toContain('Máximo 10 líneas');
    expect(text()).toContain('La herencia reutiliza comportamiento');
    expect(text()).toContain('Nota apelada: 1,00 de 2,50');
    expect(text()).toContain('Mencioné la reutilización');
    expect(text()).toContain('1 apelación pendiente');
  });

  it('asks the back for every version of the challenge it is embedded with', () => {
    service.pending.mockClear();
    pending.set([pendingAppeal()]);
    fixture = TestBed.createComponent(AppealQueuePageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();

    expect(service.pending.mock.calls[0]?.[0]()).toBe('challenge-1');
    expect(text()).toContain('1 apelación pendiente');
  });

  it('never shows who appealed, even if the response carried it', () => {
    render([
      {
        ...pendingAppeal(),
        studentId: 'alumno-secreto-42',
        attemptId: 'intento-99',
      } as PendingAppeal,
    ]);

    expect(host().innerHTML).not.toContain('alumno-secreto-42');
    expect(host().innerHTML).not.toContain('intento-99');
  });

  it('shows an empty state when there are no appeals', () => {
    render([]);

    expect(text()).toContain('No tenés apelaciones pendientes');
  });

  it('offers a retry when the appeals cannot be read', () => {
    error.set(new Error('down'));
    render(undefined);

    expect(text()).toContain('No pudimos traer las apelaciones');
    [...host().querySelectorAll('generic-button')]
      .find(element => element.textContent?.includes('Reintentar'))
      ?.dispatchEvent(new Event('click'));

    expect(list.reload).toHaveBeenCalled();
  });

  it('asks for a decision and an answer before resolving', () => {
    render([pendingAppeal()]);

    resolve();

    expect(service.resolve).not.toHaveBeenCalled();
    expect(text()).toContain('Elegí si mantenés o modificás la nota.');
    expect(text()).toContain('Escribí la respuesta para el alumno.');
  });

  it('keeps the grade with an answer of at least 5 characters', () => {
    service.resolve.mockReturnValue(
      of({ appealId: 'ap-1', status: 'UPHELD', previousPoints: 10, resolvedAt: 'x' }),
    );
    render([pendingAppeal()]);

    choose('UPHELD');
    typeResponse('  La nota se mantiene  ');
    resolve();

    expect(service.resolve).toHaveBeenCalledWith('ap-1', {
      decision: 'UPHELD',
      teacherResponse: 'La nota se mantiene',
    });
    expect(list.reload).toHaveBeenCalled();
    expect(text()).toContain('Se mantuvo la nota');
  });

  it('does not send a second resolution while one is in flight', () => {
    service.resolve.mockReturnValue(new Subject());
    render([pendingAppeal()]);

    choose('UPHELD');
    typeResponse('La nota se mantiene');
    resolve();
    resolve();

    expect(service.resolve).toHaveBeenCalledTimes(1);
  });

  it('rejects an answer shorter than 5 characters', () => {
    render([pendingAppeal()]);

    choose('UPHELD');
    typeResponse('  ok  ');
    resolve();

    expect(service.resolve).not.toHaveBeenCalled();
    expect(text()).toContain('al menos 5 caracteres');
  });

  it('modifies the grade, sent out of 100 whatever the scale the professor reads', () => {
    service.resolve.mockReturnValue(
      of({
        appealId: 'ap-1',
        status: 'MODIFIED',
        previousPoints: 10,
        newPoints: 20,
        resolvedAt: 'x',
      }),
    );
    render([pendingAppeal({ gradeScale: 10 })]);

    choose('MODIFIED');
    typePoints('2');
    typeResponse('Tenías razón, sumo el punto 2');
    resolve();

    expect(service.resolve).toHaveBeenCalledWith('ap-1', {
      decision: 'MODIFIED',
      points: 20,
      teacherResponse: 'Tenías razón, sumo el punto 2',
    });
    expect(text()).toContain('La nota quedó modificada');
  });

  it('asks for a valid new grade when modifying', () => {
    render([pendingAppeal()]);

    choose('MODIFIED');
    typePoints('999');
    typeResponse('Tenías razón, sumo el punto 2');
    resolve();

    expect(service.resolve).not.toHaveBeenCalled();
    expect(text()).toContain('La nota tiene que estar entre 0 y 25,00');
  });

  it('reloads the list when another professor already resolved it', () => {
    service.resolve.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { code: 'THEORY_APPEAL_ALREADY_RESOLVED', status: 409 },
          }),
      ),
    );
    render([pendingAppeal()]);

    choose('UPHELD');
    typeResponse('La nota se mantiene');
    resolve();

    expect(list.reload).toHaveBeenCalled();
    expect(text()).toContain('Esa apelación ya no está pendiente');
  });

  it('keeps the form and says it failed on any other error', () => {
    service.resolve.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    render([pendingAppeal()]);

    choose('UPHELD');
    typeResponse('La nota se mantiene');
    resolve();

    expect(list.reload).not.toHaveBeenCalled();
    expect(text()).toContain('No se pudo resolver la apelación');
    expect(text()).toContain('Resolver apelación');
  });

  it('counts the answer in Unicode characters, like the back', () => {
    const i18n = spanishI18n();

    expect(appealResponseError(i18n, '😀'.repeat(2000))).toBeNull();
    expect(appealResponseError(i18n, '😀'.repeat(2001))).toContain('2000');
    expect(appealResponseError(i18n, '  abcd  ')).toContain('5');
  });
});
