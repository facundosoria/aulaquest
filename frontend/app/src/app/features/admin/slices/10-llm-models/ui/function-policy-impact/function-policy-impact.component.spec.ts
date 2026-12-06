import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  FunctionMode,
  FunctionPolicyImpact,
  LlmFunction,
} from '../../data-access/function-models.models';
import { FunctionModelsService } from '../../data-access/function-models.service';
import {
  FunctionPolicyImpactComponent,
  needsDependentsAcknowledge,
} from './function-policy-impact.component';

const IMPACT: FunctionPolicyImpact = {
  function: 'TUTOR',
  mode: 'TEACHER_KEY_ONLY',
  coursesAffected: 4,
  coursesWithoutTutor: 0,
  dependentFunctions: [],
  teacherKeysAffected: 2,
};

describe('needsDependentsAcknowledge', () => {
  it('asksOnlyWhenTheModeratorLeavesTheOrganization', () => {
    expect(needsDependentsAcknowledge('MODERATOR', 'OFF')).toBe(true);
    expect(needsDependentsAcknowledge('MODERATOR', 'TEACHER_KEY_ONLY')).toBe(true);
    expect(needsDependentsAcknowledge('MODERATOR', 'ORGANIZATION')).toBe(false);
    expect(needsDependentsAcknowledge('TUTOR', 'OFF')).toBe(false);
  });
});

describe('FunctionPolicyImpactComponent', () => {
  let policyImpact: ReturnType<typeof vi.fn>;
  let coursePolicyImpact: ReturnType<typeof vi.fn>;
  let bulkCoursePolicyImpact: ReturnType<typeof vi.fn>;

  function setup(
    inputs: {
      fn?: LlmFunction;
      mode?: FunctionMode;
      courseId?: string;
      courseIds?: readonly string[];
    } = {},
  ): ComponentFixture<FunctionPolicyImpactComponent> {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: FunctionModelsService,
          useValue: { policyImpact, coursePolicyImpact, bulkCoursePolicyImpact },
        },
      ],
    });
    const fixture = TestBed.createComponent(FunctionPolicyImpactComponent);
    fixture.componentRef.setInput('function', inputs.fn ?? 'TUTOR');
    fixture.componentRef.setInput('mode', inputs.mode ?? 'TEACHER_KEY_ONLY');
    if (inputs.courseId !== undefined) fixture.componentRef.setInput('courseId', inputs.courseId);
    if (inputs.courseIds !== undefined)
      fixture.componentRef.setInput('courseIds', inputs.courseIds);
    fixture.detectChanges();
    return fixture;
  }

  const text = (fixture: ComponentFixture<unknown>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';
  const items = (fixture: ComponentFixture<unknown>): string[] =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('li')).map(li =>
      (li.textContent ?? '').trim(),
    );

  beforeEach(() => {
    policyImpact = vi.fn().mockReturnValue(of(IMPACT));
    coursePolicyImpact = vi.fn().mockReturnValue(of(IMPACT));
    bulkCoursePolicyImpact = vi.fn().mockReturnValue(of(IMPACT));
  });

  it('asksTheImpactOfOneCourseWhenItHasACourse', () => {
    setup({ courseId: 'c-1' });

    expect(coursePolicyImpact).toHaveBeenCalledWith('TUTOR', 'c-1', 'TEACHER_KEY_ONLY');
    expect(policyImpact).not.toHaveBeenCalled();
    expect(bulkCoursePolicyImpact).not.toHaveBeenCalled();
  });

  it('asksTheBulkImpactWhenItHasSeveralCourses_evenWithASingleCourseToo', () => {
    setup({ courseId: 'c-1', courseIds: ['c-1', 'c-2'] });

    expect(bulkCoursePolicyImpact).toHaveBeenCalledWith(
      'TUTOR',
      ['c-1', 'c-2'],
      'TEACHER_KEY_ONLY',
    );
    expect(coursePolicyImpact).not.toHaveBeenCalled();
  });

  it('asksTheOrganizationImpactWhenTheCourseListIsEmpty', () => {
    setup({ courseIds: [] });

    expect(policyImpact).toHaveBeenCalledWith('TUTOR', 'TEACHER_KEY_ONLY');
    expect(bulkCoursePolicyImpact).not.toHaveBeenCalled();
  });

  it('saysItIsCalculatingAndCannotConfirmUntilTheImpactArrives', () => {
    const pending = new Subject<FunctionPolicyImpact>();
    policyImpact.mockReturnValue(pending);
    const fixture = setup();

    expect(text(fixture)).toContain('Calculando el impacto…');
    expect(fixture.componentInstance.canConfirm()).toBe(false);

    pending.next(IMPACT);
    fixture.detectChanges();
    expect(text(fixture)).not.toContain('Calculando el impacto…');
    expect(fixture.componentInstance.canConfirm()).toBe(true);
  });

  it('showsTheFiguresWithoutTheNoTutorWarningWhenNoCourseLosesItsTutor', () => {
    const fixture = setup();

    expect(items(fixture)).toEqual([
      'Cursos afectados: 4',
      'Cursos que quedarían sin tutor ni agente: 0',
      'API keys de docentes afectadas: 2',
    ]);
    expect(text(fixture)).not.toContain('Estos cursos no tendrán tutor ni agente');
    expect(text(fixture)).not.toContain('Ningún docente recibe un aviso');
  });

  it('leavesOutTheFiguresTheBackendDoesNotSend', () => {
    policyImpact.mockReturnValue(
      of({ ...IMPACT, coursesWithoutTutor: null, teacherKeysAffected: null }),
    );
    const fixture = setup();

    expect(items(fixture)).toEqual(['Cursos afectados: 4']);
  });

  it('saysNothingIsAffectedWhenEveryFigureIsZero', () => {
    policyImpact.mockReturnValue(
      of({ ...IMPACT, coursesAffected: 0, coursesWithoutTutor: 0, teacherKeysAffected: 0 }),
    );
    const fixture = setup();

    expect(text(fixture)).toContain('No hay cursos ni API keys afectados.');
    expect(text(fixture)).toContain('Ningún docente recibe un aviso porque no hay keys activadas.');
    expect(items(fixture)).toEqual([]);
  });

  it('listsTheDependentsInsteadOfNothingAffected_whenOnlyTheyAreReached', () => {
    policyImpact.mockReturnValue(
      of({
        ...IMPACT,
        coursesAffected: 0,
        teacherKeysAffected: 0,
        dependentFunctions: [{ function: 'TUTOR', courses: 3 }],
      }),
    );
    const fixture = setup({ fn: 'MODERATOR', mode: 'OFF' });

    expect(text(fixture)).not.toContain('No hay cursos ni API keys afectados.');
    expect(items(fixture)).toContain('Tutor: 3 cursos');
  });

  it('warnsWhenSomeCourseLosesItsTutor', () => {
    policyImpact.mockReturnValue(of({ ...IMPACT, coursesWithoutTutor: 5 }));
    const fixture = setup();

    const alert = (fixture.nativeElement as HTMLElement).querySelector('generic-callout');
    expect(alert?.getAttribute('tone')).toBe('danger');
    expect(alert?.textContent).toContain(
      'Estos cursos no tendrán tutor ni agente hasta que haya un clasificador disponible.',
    );
  });

  it('showsAWarningWithoutFiguresAndStillLetsConfirm_whenTheImpactFails', () => {
    policyImpact.mockReturnValue(throwError(() => new Error('boom')));
    const fixture = setup();

    expect(text(fixture)).toContain('No se pudo calcular el impacto.');
    expect(items(fixture)).toEqual([]);
    expect(fixture.componentInstance.failed()).toBe(true);
    expect(fixture.componentInstance.canConfirm()).toBe(true);
  });

  it('needsTheCheckboxForTheModerator_andConfirmsOnceItIsTicked', () => {
    const fixture = setup({ fn: 'MODERATOR', mode: 'OFF' });
    const checkbox = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[type="checkbox"]',
    );

    expect(checkbox).not.toBeNull();
    expect(fixture.componentInstance.canConfirm()).toBe(false);

    checkbox!.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.acknowledged()).toBe(true);
    expect(fixture.componentInstance.canConfirm()).toBe(true);
  });

  it('showsNoCheckboxForAnyOtherFunction', () => {
    const fixture = setup({ fn: 'TUTOR', mode: 'OFF' });

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('input[type="checkbox"]'),
    ).toBeNull();
  });
});
