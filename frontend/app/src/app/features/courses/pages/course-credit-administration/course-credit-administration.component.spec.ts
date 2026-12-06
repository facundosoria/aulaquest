import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';

import { of, Subject, throwError, TimeoutError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import {
  type CourseCreditCommand,
  CourseCreditCommandsService,
} from '../../data-access/course-credit-commands.service';
import { CourseCreditAdministrationComponent } from './course-credit-administration.component';

describe('CourseCreditAdministrationComponent', () => {
  let fixture: ComponentFixture<CourseCreditAdministrationComponent>;
  /** What the service answers to a top-up of 50 000 credits to Ana. */
  const topUpResult = {
    id: 'top-up',
    source: 'PROFESSOR_TOP_UP',
    courseCohortId: 'course',
    studentId: 'a',
    unit: 'CREDITS',
    policyVersion: 'CREDITS_V1',
    delta: { credits: '50000', exactCredits: '50000.000' },
    allocated: { credits: '130000', exactCredits: '130000.000' },
    reason: 'Authorized top-up',
    createdAt: '2026-11-07T12:00:00Z',
  } as const;
  const commands = {
    pending: vi.fn(() => undefined as CourseCreditCommand | undefined),
    execute: vi.fn(
      (_command: CourseCreditCommand): ReturnType<CourseCreditCommandsService['execute']> =>
        of(topUpResult),
    ),
  };
  const toast = { success: vi.fn() };
  async function create(): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [CourseCreditAdministrationComponent],
      providers: [
        provideSpanishI18n(),
        { provide: CourseCreditCommandsService, useValue: commands },
        { provide: ToastService, useValue: toast },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(CourseCreditAdministrationComponent);
    fixture.componentRef.setInput('scope', {
      subjectId: 'teacher',
      cohortId: 'course',
      granularity: 'day',
    });
    fixture.componentRef.setInput('students', [
      { id: 'a', name: 'Ana' },
      { id: 'b', name: 'Bruno' },
    ]);
    fixture.componentRef.setInput('canWrite', true);
    fixture.componentRef.setInput('rosterComplete', true);
    fixture.componentRef.setInput('poolReady', true);
    fixture.detectChanges();
  }
  function draft(): CourseCreditAdministrationComponent {
    const page = fixture.componentInstance;
    page.selected.set(['a']);
    page.credits.set('50000');
    page.reason.set('Authorized top-up');
    fixture.detectChanges();
    return page;
  }
  beforeEach(() => {
    vi.clearAllMocks();
    commands.pending.mockReturnValue(undefined);
    commands.execute.mockReturnValue(of(topUpResult));
  });
  it('takes only active recipients, can choose all of them and says when none is chosen', async () => {
    await create();
    const page = draft();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Envío pendiente');
    page.selected.set(['a', 'gone']);
    fixture.detectChanges();
    expect(page.recipients()).toEqual(['a']);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      '1 alumno(s) seleccionado(s)',
    );
    page.query.set('an');
    page.toggleAll(true);
    expect(page.recipients()).toEqual(['a', 'b']);
    expect(page.allSelected()).toBe(true);
    expect(page.query()).toBe('');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Quitá la selección para buscar.',
    );
    page.clearSelection();
    page.review();
    expect(page.recipientError()).toContain('al menos un alumno');
    expect(page.confirming()).toBe(false);
  });
  it('chooses one student alone from outside and leaves the amount ready to type', async () => {
    await create();
    const page = fixture.componentInstance;
    page.selected.set(['b']);
    page.query.set('br');
    expect(page.choose('a')).toBe(true);
    expect(page.recipients()).toEqual(['a']);
    expect(page.query()).toBe('');
    // Bruno was chosen before: dropping him is said, not done silently.
    expect(page.replacedNote()).toBe('Se eligió solo a Ana; la selección anterior se quitó.');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.chosen')?.textContent).toContain(
      'la selección anterior se quitó',
    );
    await fixture.whenStable();
    const amount = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-credit-amount] input',
    );
    expect(amount).not.toBeNull();
    expect(document.activeElement).toBe(amount);
  });

  it('says nothing about a previous selection when there was none, and forgets it once changed', async () => {
    await create();
    const page = fixture.componentInstance;
    page.choose('a');
    expect(page.replacedNote()).toBe('');
    page.selected.set(['b']);
    page.choose('a');
    expect(page.replacedNote()).not.toBe('');
    page.toggle('b', true);
    expect(page.replacedNote()).toBe('');
  });

  it('never chooses from outside a student who cannot receive credits, nor while locked', async () => {
    await create();
    const page = fixture.componentInstance;
    expect(page.choose('gone')).toBe(false);
    expect(page.recipients()).toEqual([]);
    fixture.componentRef.setInput('canWrite', false);
    fixture.detectChanges();
    expect(page.choose('a')).toBe(false);
    expect(page.recipients()).toEqual([]);
  });

  it('chooses everyone once even when the roster repeats a student', async () => {
    await create();
    fixture.componentRef.setInput('students', [
      { id: 'a', name: 'Ana' },
      { id: 'b', name: 'Bruno' },
      { id: 'a', name: 'Ana' },
    ]);
    fixture.detectChanges();
    const page = fixture.componentInstance;
    page.toggleAll(true);
    expect(page.recipients()).toEqual(['a', 'b']);
    expect(page.allSelected()).toBe(true);
  });
  it('finds students by name, accents and case aside, and picks several of them', async () => {
    await create();
    fixture.componentRef.setInput(
      'students',
      Array.from({ length: 12 }, (_, i) => ({ id: `s${i}`, name: `Alumna Pérez ${i}` })),
    );
    fixture.detectChanges();
    const page = fixture.componentInstance;
    page.query.set('PEREZ');
    fixture.detectChanges();
    expect(page.shownMatches()).toHaveLength(10);
    expect(page.matchCount()).toBe(12);
    page.toggle('s3', true);
    page.toggle('s7', true);
    page.toggle('s1', true);
    fixture.detectChanges();
    expect(page.recipients()).toEqual(['s1', 's3', 's7']);
    expect(page.chips().map(chip => chip.name)).toEqual([
      'Alumna Pérez 1',
      'Alumna Pérez 3',
      'Alumna Pérez 7',
    ]);
    page.toggle('s3', false);
    expect(page.recipients()).toEqual(['s1', 's7']);
    page.query.set('nadie');
    fixture.detectChanges();
    expect(page.shownMatches()).toEqual([]);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Ningún alumno activo');
  });
  it('asks for comments, which a top-up requires', async () => {
    await create();
    const page = draft();
    page.reason.set('');
    fixture.detectChanges();
    expect(page.valid()).toBe(false);
    page.review();
    expect(page.reasonError()).toContain('comentario');
    expect(page.confirming()).toBe(false);
  });
  it('requires confirmation, emits a refresh after success and never calculates a balance', async () => {
    await create();
    const page = draft();
    const saved = vi.fn();
    page.saved.subscribe(saved);
    page.review();
    expect(page.confirming()).toBe(true);
    expect(commands.execute).not.toHaveBeenCalled();
    page.save();
    expect(commands.execute).toHaveBeenCalledWith({
      subjectId: 'teacher',
      cohortId: 'course',
      studentIds: ['a'],
      credits: '50000',
      reason: 'Authorized top-up',
    });
    expect(saved).toHaveBeenCalledOnce();
  });
  it('confirms a top-up with what the service answered and clears the form, so it is not sent twice', async () => {
    await create();
    const page = draft();
    page.review();
    page.save();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(commands.execute).toHaveBeenCalledOnce();
    expect([page.selected(), page.credits(), page.reason()]).toEqual([[], '', '']);
    expect(page.amountError()).toBe('');
    // The amounts come from the answer, never computed here.
    expect(toast.success).toHaveBeenCalledWith(
      'Créditos cargados',
      'Ana recibió +50.000 créditos. Ahora tiene 130.000 asignados.',
    );
    // The cleared form cannot repeat the operation.
    page.review();
    page.save();
    expect(commands.execute).toHaveBeenCalledOnce();
  });
  it('confirms a bulk top-up with the students reached and the total the service answered', async () => {
    await create();
    const page = draft();
    page.toggleAll(true);
    commands.execute.mockReturnValue(
      of({
        operationId: 'operation',
        courseCohortId: 'course',
        unit: 'CREDITS',
        policyVersion: 'CREDITS_V1',
        totalDelta: { credits: '100000', exactCredits: '100000.000' },
        items: [
          { ...topUpResult, studentId: 'a' },
          { ...topUpResult, studentId: 'b' },
        ],
        coursePool: {} as never,
      }),
    );
    page.review();
    page.save();
    expect(toast.success).toHaveBeenCalledWith(
      'Créditos cargados',
      'Cada uno de los 2 alumnos recibió +50.000 créditos (100.000 en total).',
    );
  });
  it('asks for the figures again when the top-up goes over the budget, times out or fails', async () => {
    await create();
    const page = draft();
    const failed = vi.fn();
    page.failed.subscribe(failed);
    commands.execute.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { code: 'LLM_ALLOCATION_EXCEEDS_BUDGET' },
          }),
      ),
    );
    page.review();
    page.save();
    expect(failed).toHaveBeenCalledTimes(1);

    commands.execute.mockReturnValue(throwError(() => new TimeoutError()));
    page.review();
    page.save();
    expect(failed).toHaveBeenCalledTimes(2);
  });
  it('says nothing went through when the top-up fails, and keeps what was typed', async () => {
    await create();
    const page = draft();
    commands.execute.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 403, error: { detail: 'PRIVATE' } })),
    );
    page.review();
    page.save();
    fixture.detectChanges();
    expect(toast.success).not.toHaveBeenCalled();
    expect(page.error()).toContain('No tenés permiso');
    expect(page.error()).not.toContain('PRIVATE');
    expect([page.recipients(), page.credits()]).toEqual([['a'], '50000']);
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-callout')).not.toBeNull();
  });
  it('confirms an incremental bulk with an exact total and reason', async () => {
    await create();
    const page = draft();
    page.toggleAll(true);
    page.review();
    expect(page.confirmation()).toContain('Todos los alumnos activos (2)');
    expect(page.confirmation()).toContain('100.000');
    expect(page.confirmation()).toContain('Authorized top-up');
    page.save();
    expect(commands.execute.mock.calls[0]?.[0]).toMatchObject({
      studentIds: ['a', 'b'],
    });
  });
  it('separates the shown names with commas when the confirmation counts additional students', async () => {
    await create();
    const students = Array.from({ length: 16 }, (_, index) => ({
      id: String(index),
      name: 'Alumno ' + (index + 1),
    }));
    fixture.componentRef.setInput('students', students);
    const page = draft();
    page.selected.set(students.slice(0, 15).map(student => student.id));
    page.review();
    expect(page.confirmation()).toContain('Alumno 11, Alumno 12 y 3 más');
    expect(page.confirmation()).not.toContain('Alumno 13');
  });

  it('names only the count when the pending operation has no visible recipient names', async () => {
    commands.pending.mockReturnValue({
      subjectId: 'teacher',
      cohortId: 'course',
      studentIds: ['old-1', 'old-2'],
      credits: '20000',
      reason: 'Ajuste',
    });
    await create();
    const confirmation = fixture.componentInstance.confirmation();
    expect(confirmation).toContain('2 alumno(s) seleccionado(s)');
    expect(confirmation).not.toContain('old-');
  });

  it('offers only top-ups: no operation replaces what a student already has', async () => {
    await create();
    draft();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-option-cards')).toBeNull();
    expect(host.textContent).not.toContain('Fijar total asignado');
    expect(host.textContent).toContain('Créditos por alumno');
    expect(host.textContent).toContain('Revisar');
  });
  it('keeps a pending top-up and offers to retry the same one', async () => {
    commands.pending.mockReturnValue({
      subjectId: 'teacher',
      cohortId: 'course',
      studentIds: ['a'],
      credits: '20000',
      reason: 'Ajuste',
    });
    await create();
    const page = fixture.componentInstance;
    expect(page.confirmation()).toContain('Ana');
    expect(page.confirmation()).toContain('Ajuste');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Revisar y reintentar la misma recarga',
    );
    expect(page.editable()).toBe(false);
  });
  it('pages through every search match', async () => {
    await create();
    fixture.componentRef.setInput(
      'students',
      Array.from({ length: 23 }, (_, i) => ({ id: String(i), name: 'Ana ' + i })),
    );
    fixture.detectChanges();
    const page = fixture.componentInstance;
    page.query.set('Ana');
    fixture.detectChanges();
    const nav = (fixture.nativeElement as HTMLElement).querySelector('generic-pagination nav');
    expect(nav?.getAttribute('aria-label')).toMatch(/^Paginación de /);
    page.matchPage.set(2);
    expect(page.shownMatches()).toHaveLength(3);
    page.toggle('22', true);
    expect(page.recipients()).toEqual(['22']);
  });
  it('locks editing and retries the immutable pending payload after navigation', async () => {
    const pending: CourseCreditCommand = {
      subjectId: 'teacher',
      cohortId: 'course',
      studentIds: ['b'],
      credits: '10',
      reason: 'Original',
    };
    commands.pending.mockReturnValue(pending);
    await create();
    const page = fixture.componentInstance;
    page.credits.set('9990');
    page.reason.set('Changed');
    page.toggle('a', true);
    expect(page.editable()).toBe(false);
    expect(page.recipients()).toEqual([]);
    const notice = (fixture.nativeElement as HTMLElement).querySelector('generic-callout');
    expect(notice?.hasAttribute('role')).toBe(false);
    expect(notice?.querySelectorAll('[role="status"]')).toHaveLength(1);
    page.review();
    expect(page.confirming()).toBe(false);
    page.retry();
    page.save();
    expect(commands.execute).toHaveBeenCalledWith(pending);
  });
  it('blocks new writes without an authoritative configured pool', async () => {
    await create();
    const page = draft();
    fixture.componentRef.setInput('poolReady', false);
    fixture.detectChanges();
    page.review();
    page.save();
    expect(commands.execute).not.toHaveBeenCalled();
  });
  it('shows only a short notice instead of the form in a course without budget', async () => {
    await create();
    const host = fixture.nativeElement as HTMLElement;
    const text = (): string => host.textContent ?? '';
    expect(text()).not.toContain('Todavía no podés dar créditos');
    expect(host.querySelector('form')).not.toBeNull();
    fixture.componentRef.setInput('poolReady', false);
    fixture.componentRef.setInput('poolUnconfigured', true);
    fixture.detectChanges();
    expect(text()).toContain('Todavía no podés dar créditos');
    expect(text()).toContain('El curso todavía no tiene créditos.');
    expect(host.querySelector('form')).toBeNull();
    expect(text()).not.toContain('Destinatarios');
    expect(fixture.componentInstance.editable()).toBe(false);
    // A pending operation keeps its form and retry: retrying it is what the professor must do.
    commands.pending.mockReturnValue({
      subjectId: 'teacher',
      cohortId: 'course',
      studentIds: ['a'],
      credits: '50000',
      reason: 'Authorized top-up',
    });
    fixture.componentRef.setInput('scope', {
      subjectId: 'teacher',
      cohortId: 'course',
      granularity: 'week',
    });
    fixture.detectChanges();
    expect(text()).not.toContain('Todavía no podés dar créditos');
    expect(host.querySelector('form')).not.toBeNull();
  });
  it('tells an empty cohort apart from a search without matches', async () => {
    await create();
    fixture.componentRef.setInput('students', []);
    fixture.detectChanges();
    const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text()).toContain('Todavía no hay alumnos activos en el curso');
    expect(text()).not.toContain('Ningún alumno activo coincide');
    fixture.componentRef.setInput('students', [{ id: 'a', name: 'Ana' }]);
    fixture.componentInstance.query.set('nadie');
    fixture.detectChanges();
    expect(text()).toContain('Ningún alumno activo coincide');
    expect(text()).not.toContain('Todavía no hay alumnos activos');
  });
  it('blocks writes after a permission loss or incomplete roster', async () => {
    await create();
    const page = draft();
    page.review();
    fixture.componentRef.setInput('canWrite', false);
    fixture.detectChanges();
    page.save();
    expect(commands.execute).not.toHaveBeenCalled();
    expect(page.confirming()).toBe(false);
    fixture.componentRef.setInput('canWrite', true);
    fixture.componentRef.setInput('rosterComplete', false);
    fixture.detectChanges();
    page.review();
    page.save();
    expect(commands.execute).not.toHaveBeenCalled();
  });
  it('blocks duplicate clicks and ignores a stale result after a course change', async () => {
    await create();
    const pending = new Subject<typeof topUpResult>();
    commands.execute.mockReturnValue(pending);
    const page = draft();
    const saved = vi.fn();
    page.saved.subscribe(saved);
    page.review();
    page.save();
    page.save();
    expect(commands.execute).toHaveBeenCalledOnce();
    fixture.componentRef.setInput('scope', {
      subjectId: 'teacher',
      cohortId: 'next',
      granularity: 'day',
    });
    fixture.detectChanges();
    pending.next(topUpResult);
    pending.complete();
    expect(saved).not.toHaveBeenCalled();
    expect(toast.success).not.toHaveBeenCalled();
  });
  it('rejects invalid input and preserves a retryable failure', async () => {
    await create();
    const page = draft();
    page.credits.set('050000');
    page.review();
    page.save();
    expect(commands.execute).not.toHaveBeenCalled();
    page.credits.set('50000');
    commands.execute.mockReturnValue(throwError(() => new Error('Network')));
    page.review();
    page.save();
    expect(page.error()).toBeTruthy();
    expect(page.error()).not.toContain('Network');
    expect(page.saving()).toBe(false);
  });
  it('announces a failure once, through the live region of the kit callout', async () => {
    await create();
    const page = draft();
    commands.execute.mockReturnValue(throwError(() => new Error('Network')));
    page.review();
    page.save();
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    // A role on the callout host would add a second live region around the kit's own.
    expect(host.querySelector('generic-callout[role]')).toBeNull();
    expect(host.querySelectorAll('generic-callout [role="alert"]')).toHaveLength(1);
  });
  it.each(['reason', 'student_ids', 'credits'])(
    'marks only the server-reported field on 422: %s',
    async field => {
      await create();
      const page = draft();
      commands.execute.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 422,
              error: { errors: [{ field, code: 'invalid', detail: 'PRIVATE' }] },
            }),
        ),
      );
      page.review();
      page.save();
      fixture.detectChanges();
      expect(!!page.amountError()).toBe(field === 'credits');
      expect(!!page.reasonError()).toBe(field === 'reason');
      expect(!!page.recipientError()).toBe(field === 'student_ids');
      expect(page.error()).not.toContain('PRIVATE');
      page.reason.set('Updated reason');
      fixture.detectChanges();
      expect(page.invalidFields().size).toBe(0);
    },
  );
  it('blocks credits over 13 digits and a reason over 500 characters before review', async () => {
    await create();
    const page = draft();
    page.credits.set('99999999999990');
    page.review();
    expect(page.amountError()).toContain('13 dígitos');
    expect(page.confirming()).toBe(false);
    page.credits.set('9999999999990');
    page.reason.set('x'.repeat(501));
    fixture.detectChanges();
    expect(page.reasonError()).toContain('500');
    expect(page.valid()).toBe(false);
    page.reason.set('x'.repeat(500));
    fixture.detectChanges();
    expect(page.reasonError()).toBe('');
    expect(page.valid()).toBe(true);
  });
  it('says an invalid amount as soon as it is typed, and an empty one only on review', async () => {
    await create();
    const page = draft();
    page.credits.set('12.5');
    fixture.detectChanges();
    expect(page.amountError()).toContain('13 dígitos');
    expect(page.valid()).toBe(false);
    page.credits.set('');
    fixture.detectChanges();
    expect(page.amountError()).toBe('');
    page.review();
    expect(page.amountError()).toContain('13 dígitos');
    page.credits.set('50000');
    fixture.detectChanges();
    expect(page.amountError()).toBe('');
  });
  it('blocks "all" over 500 students and says why, instead of splitting the operation', async () => {
    await create();
    fixture.componentRef.setInput(
      'students',
      Array.from({ length: 501 }, (_, i) => ({ id: `s${i}`, name: `Alumno ${i}` })),
    );
    const page = draft();
    page.toggleAll(true);
    fixture.detectChanges();
    expect(page.recipientError()).toContain('501');
    expect(page.valid()).toBe(false);
    page.review();
    page.save();
    expect(commands.execute).not.toHaveBeenCalled();
  });
  it('says how many credits the course still admits when the pool is exceeded', async () => {
    await create();
    const page = draft();
    // The body of the llm-service for a credit write over the pool (AiConsumptionExceptionHandler).
    commands.execute.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: {
              status: 409,
              code: 'LLM_ALLOCATION_EXCEEDS_BUDGET',
              error: 'budget_exceeded',
              availableCredits: '12340',
              params: { availableCredits: '12340' },
              detail: 'PRIVATE',
            },
          }),
      ),
    );
    page.review();
    page.save();
    fixture.detectChanges();
    expect(page.error()).toContain('12.340');
    expect(page.error()).not.toContain('PRIVATE');
    expect(page.saving()).toBe(false);
  });
  /** Sends the draft and answers it with the given failure. */
  async function fail(failure: unknown): Promise<CourseCreditAdministrationComponent> {
    await create();
    const page = draft();
    commands.execute.mockReturnValue(throwError(() => failure));
    page.review();
    page.save();
    fixture.detectChanges();
    return page;
  }
  function problem(status: number, body: Record<string, unknown>): HttpErrorResponse {
    return new HttpErrorResponse({ status, error: { status, detail: 'PRIVATE', ...body } });
  }
  it('says an invalid amount with the general message', async () => {
    const page = await fail(
      problem(422, { code: 'LLM_AMOUNT_BELOW_MINIMUM', error: 'invalid_amount' }),
    );
    expect(page.error()).not.toContain('no puede bajar');
    expect(page.error()).not.toBe('');
  });
  it('explains an idempotency conflict without asking to wait when no wait came', async () => {
    const page = await fail(
      problem(409, { code: 'LLM_IDEMPOTENCY_KEY_REUSED', error: 'idempotency_conflict' }),
    );
    expect(page.error()).toContain('todavía se está procesando');
    expect(page.error()).not.toContain('Probá de nuevo');
  });
  it('adds the wait the service asks for', async () => {
    const page = await fail(
      problem(503, { error: 'dependency_unavailable', retryAfter: 5, params: {} }),
    );
    expect(page.error()).toContain('Probá de nuevo en 5 segundos.');
  });
  it('says a timed-out operation may have applied and must be retried as the same one', async () => {
    const page = await fail(new TimeoutError());
    expect(page.error()).toContain('no sabemos si se aplicó');
    expect(page.saving()).toBe(false);
  });
  it('keeps an unscoped 422 at form level instead of blaming the amount', async () => {
    await create();
    const page = draft();
    commands.execute.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 422 })));
    page.review();
    page.save();
    fixture.detectChanges();
    expect(page.error()).toBeTruthy();
    expect(page.amountError()).toBe('');
    expect(page.reasonError()).toBe('');
    expect(page.recipientError()).toBe('');
  });

  describe('against the available credits (LF3)', () => {
    function withStudents(
      count: number,
      distributable: string | null,
    ): CourseCreditAdministrationComponent {
      fixture.componentRef.setInput(
        'students',
        Array.from({ length: count }, (_, i) => ({ id: `s${i}`, name: `Alumno ${i}` })),
      );
      fixture.componentRef.setInput('distributable', distributable);
      fixture.detectChanges();
      return fixture.componentInstance;
    }
    function host(): HTMLElement {
      return fixture.nativeElement as HTMLElement;
    }
    function button(label: string): HTMLButtonElement | undefined {
      return [...host().querySelectorAll('button')].find(b => b.textContent?.trim() === label);
    }

    it('says live that the amount for every chosen student exceeds the available credits', async () => {
      await create();
      const page = withStudents(3, '100000');
      page.toggleAll(true);
      page.credits.set('40000');
      page.reason.set('Reparto');
      fixture.detectChanges();
      expect(page.amountError()).toBe(
        'Vas a repartir 120.000 créditos y el curso tiene 100.000 disponibles. Bajá la cantidad o elegí menos alumnos.',
      );
      expect(page.valid()).toBe(false);
      // The review button stays enabled; reviewing never opens the confirmation nor sends.
      expect(button('Revisar')?.disabled).toBe(false);
      page.review();
      expect(page.confirming()).toBe(false);
      expect(commands.execute).not.toHaveBeenCalled();
      page.credits.set('30000');
      fixture.detectChanges();
      expect(page.amountError()).toBe('');
      expect(page.valid()).toBe(true);
    });

    it('never blocks on an unknown availability', async () => {
      await create();
      const page = withStudents(2, null);
      page.toggleAll(true);
      page.credits.set('90000000');
      expect(page.exceeds()).toBe(false);
    });

    it('splits everything in equal parts rounded down to tens and shows the calculation', async () => {
      await create();
      const page = withStudents(30, '500000');
      button('Repartir todo en partes iguales')?.click();
      fixture.detectChanges();
      expect(page.recipients()).toHaveLength(30);
      expect(page.credits()).toBe('16660');
      expect(page.reason()).toBe('Reparto en partes iguales');
      expect(host().textContent).toContain('30 alumnos × 16.660 = 499.800 créditos · sobran 200');
      // It still goes through review and confirmation, as a top-up that adds.
      const everyone = page.recipients();
      page.review();
      expect(page.confirming()).toBe(true);
      page.save();
      expect(commands.execute).toHaveBeenCalledWith(
        expect.objectContaining({ credits: '16660', studentIds: everyone }),
      );
      // Changing the amount drops the explanation.
      page.credits.set('1000');
      fixture.detectChanges();
      expect(page.splitText()).toBe('');
    });

    it('explains a share of zero and fills nothing', async () => {
      await create();
      const page = withStudents(10, '90');
      page.splitEqually();
      fixture.detectChanges();
      expect(page.credits()).toBe('');
      expect(page.recipients()).toEqual([]);
      expect(host().textContent).toContain(
        'Los 90 créditos disponibles no alcanzan para dar al menos 10 a cada uno de los 10 alumnos.',
      );
    });

    it.each(['recipients', 'amount', 'reason'] as const)(
      'clears the zero-share notice after editing the %s',
      async field => {
        await create();
        const page = withStudents(10, '90');
        page.splitEqually();
        fixture.detectChanges();
        expect(host().textContent).toContain('no alcanzan');
        if (field === 'recipients') page.toggleAll(true);
        if (field === 'amount') page.credits.set('10');
        if (field === 'reason') page.reason.set('Reparto manual');
        fixture.detectChanges();
        expect(page.split()).toBeNull();
        expect(host().textContent).not.toContain('no alcanzan');
      },
    );

    it('says to give by groups instead of offering the split over 500 students', async () => {
      await create();
      withStudents(501, '5000000');
      expect(button('Repartir todo en partes iguales')).toBeUndefined();
      expect(host().textContent).toContain('El curso tiene más de 500 alumnos activos');
    });

    it('keeps the confirmation open and both buttons disabled until the service answers', async () => {
      await create();
      const answer = new Subject<typeof topUpResult>();
      commands.execute.mockReturnValue(answer);
      const page = draft();
      page.review();
      page.save();
      fixture.detectChanges();
      expect(page.confirming()).toBe(true);
      expect(page.saving()).toBe(true);
      answer.next(topUpResult);
      answer.complete();
      fixture.detectChanges();
      expect(page.confirming()).toBe(false);
      expect(page.saving()).toBe(false);
    });

    it.each([
      [409, { code: 'budget_exceeded', error: 'budget_exceeded', availableCredits: '100' }],
      [503, { code: 'credit_store_unavailable' }],
    ])('says a %s in the form and leaves it usable', async (status, body) => {
      await create();
      commands.execute.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status, error: body })),
      );
      const page = draft();
      page.review();
      page.save();
      fixture.detectChanges();
      expect(page.error()).toBeTruthy();
      expect(page.error()).not.toMatch(/(409|503)/);
      expect(page.saving()).toBe(false);
      expect(page.confirming()).toBe(false);
      expect(page.editable()).toBe(true);
      expect(page.credits()).toBe('50000');
    });
  });
});
