import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  CourseAssignment,
  CourseDeployment,
  PersonalKeyActivation,
} from '../../../admin/slices/10-llm-models/data-access/function-models.models';
import { CourseFunctionState } from '../../../admin/slices/10-llm-models/ui/llm-function-card/llm-function-card.component';
import { CourseAiModelsComponent } from './course-ai-models.component';

const ASSIGNMENTS: CourseAssignment[] = [
  {
    function: 'TUTOR',
    source: 'GLOBAL',
    principalModelDeploymentId: 'g1',
    backups: [],
    activationState: 'ACTIVE',
  },
  {
    function: 'EVALUATOR',
    source: 'COURSE',
    principalModelDeploymentId: 'c1',
    backups: [],
    activationState: 'PENDING_CALIBRATION',
  },
];

const DEPLOYMENTS: CourseDeployment[] = [
  {
    id: 'g1',
    provider: 'openai-compatible',
    modelId: 'gpt-oss-120b',
    state: 'ENABLED',
    credentialName: 'Groq A',
  },
  { id: 'c1', provider: 'anthropic', modelId: 'claude-haiku-5-5', state: 'ENABLED' },
];

const activation = (
  patch: Partial<PersonalKeyActivation> & Pick<PersonalKeyActivation, 'function'>,
): PersonalKeyActivation => ({
  ownerUserId: 'u1',
  mine: true,
  status: 'ACTIVE',
  updatedAt: '2026-10-21T10:00:00Z',
  ...patch,
});

describe('CourseAiModelsComponent', () => {
  let fixture: ComponentFixture<CourseAiModelsComponent>;

  function render(): CourseAiModelsComponent {
    TestBed.configureTestingModule({
      imports: [CourseAiModelsComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CourseAiModelsComponent);
    fixture.componentRef.setInput('assignments', ASSIGNMENTS);
    fixture.componentRef.setInput('deployments', DEPLOYMENTS);
    fixture.detectChanges();
    return fixture.componentInstance;
  }

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  it('showsEveryStudentFunctionButEmbeddingsAsAReadOnlyCard', () => {
    const models = render();
    fixture.componentRef.setInput('assignments', [
      ...ASSIGNMENTS,
      ...(['AGENT', 'OPEN_ANSWER_GRADER', 'AUTHORING', 'PRACTICAL_GRADER'] as const).map(fn => ({
        ...ASSIGNMENTS[0],
        function: fn,
      })),
    ]);
    fixture.detectChanges();

    expect(models.cards().map(card => card.spec.key)).toEqual([
      'TUTOR',
      'AGENT',
      'MODERATOR',
      'EVALUATOR',
      'OPEN_ANSWER_GRADER',
      'GENERATOR',
      'AUTHORING',
      'PRACTICAL_GRADER',
    ]);
    const cards = host().querySelectorAll('app-llm-function-card');
    expect(cards.length).toBe(8);
    expect(host().querySelector('generic-select')).toBeNull();
  });

  it('hidesTheOptionalFunctionsTheCourseHasNoAssignmentFor', () => {
    const models = render();

    expect(models.cards().map(card => card.spec.key)).toEqual([
      'TUTOR',
      'MODERATOR',
      'EVALUATOR',
      'GENERATOR',
      'PRACTICAL_GRADER',
    ]);
  });

  it('alwaysOffersThePracticalGraderToTheCourseProfessors', () => {
    const models = render();

    // The ASSIGNMENTS of the course have no PRACTICAL_GRADER and its card is there anyway.
    expect(models.cards().map(card => card.spec.key)).toContain('PRACTICAL_GRADER');
    expect(host().querySelector('[data-item="PRACTICAL_GRADER"]')).not.toBeNull();
  });

  // The backend lists the Code agent for every course; the card shows whenever the list brings it.
  it('showsTheCodeAgentWhenTheCourseListBringsIt', () => {
    const models = render();
    fixture.componentRef.setInput('assignments', [
      ...ASSIGNMENTS,
      { ...ASSIGNMENTS[0], function: 'CODE_AGENT' as const },
    ]);
    fixture.detectChanges();

    expect(models.cards().map(card => card.spec.key)).toEqual([
      'TUTOR',
      'CODE_AGENT',
      'MODERATOR',
      'EVALUATOR',
      'GENERATOR',
      'PRACTICAL_GRADER',
    ]);
  });

  it('theCourseAgentWithoutAnyModelSaysItIsOff', () => {
    render();
    fixture.componentRef.setInput('assignments', [
      ...ASSIGNMENTS,
      { ...ASSIGNMENTS[0], function: 'AGENT', principalModelDeploymentId: null },
    ]);
    fixture.detectChanges();
    const text = host().querySelector('[data-item="AGENT"]')?.textContent ?? '';
    expect(text).toContain('el asistente del cuaderno está apagado');
  });

  it('theCodeAgentWithoutAnyModel_saysItIsDisabledInsteadOfTheOrganizationModel', () => {
    render();
    fixture.componentRef.setInput('assignments', [
      ...ASSIGNMENTS,
      {
        function: 'CODE_AGENT',
        source: 'GLOBAL',
        principalModelDeploymentId: null,
        backups: [],
        activationState: 'ACTIVE',
      } as CourseAssignment,
    ]);
    fixture.detectChanges();

    const text = host().querySelector('[data-item="CODE_AGENT"]')?.textContent ?? '';
    expect(text).toContain('el agente de código está deshabilitado');
    expect(text).not.toContain('Modelo de la organización');
  });

  it('movesACardWithTheKeyboardHandleAndKeepsTheOrder', () => {
    const models = render();

    models.moveCard(0, 1);
    fixture.detectChanges();

    expect(models.cards().map(card => card.spec.key)).toEqual([
      'MODERATOR',
      'TUTOR',
      'EVALUATOR',
      'GENERATOR',
      'PRACTICAL_GRADER',
    ]);
    expect(document.activeElement).toBe(host().querySelector('[data-item="TUTOR"] .card-handle'));
    expect(localStorage.getItem('tpi.order.courses.aiModels')).toContain('MODERATOR');
    localStorage.removeItem('tpi.order.courses.aiModels');
  });

  it('switchesToTheListAndRemembersIt', () => {
    const models = render();

    models.setView('list');
    fixture.detectChanges();

    expect(host().querySelector('.grid')?.classList.contains('is-list')).toBe(true);
    localStorage.removeItem('tpi.view.courses.aiModels');
  });

  it('explainsTheSectionInAnInfoPopoverNextToItsTitle_notInAParagraph', () => {
    render();

    expect(host().querySelector('.lede')).toBeNull();
    expect(host().querySelector('app-help-hint')).not.toBeNull();
    expect(host().querySelector('[role="button"][tabindex]')).toBeNull();
    expect(host().textContent).not.toContain('Los cambia solo la administración');
  });

  it('keepsTheCardsAndWarnsWhenTheModelsBehindThemFailToLoad', () => {
    render();
    fixture.componentRef.setInput('deploymentsFailed', true);
    fixture.detectChanges();

    expect(host().querySelectorAll('app-llm-function-card').length).toBeGreaterThan(0);
    expect(host().querySelector('generic-callout')?.textContent).toContain(
      'No se pudieron cargar los modelos',
    );
  });

  it('saysWhereEachFunctionComesFromAndWithWhichModel', () => {
    const models = render();
    const stateOf = (key: string): CourseFunctionState =>
      models.cards().find(card => card.spec.key === key)!.state;

    const summary = (key: string): unknown[] => {
      const state = stateOf(key);
      return [state.source, state.currentModel, state.currentProvider, state.pending];
    };

    expect(summary('TUTOR')).toEqual(['GLOBAL', 'gpt-oss-120b', 'Groq A', false]);
    expect(summary('EVALUATOR')).toEqual(['COURSE', 'claude-haiku-5-5', 'anthropic', true]);
    expect(summary('MODERATOR')).toEqual(['GLOBAL', 'Modelo de la organización', null, false]);
  });

  it('does not show the organization model when the function is off or requires a key without fallback', () => {
    const models = render();
    for (const mode of ['OFF', 'TEACHER_KEY_ONLY']) {
      fixture.componentRef.setInput('aiFunctions', [
        {
          function: 'TUTOR',
          effectiveMode: mode,
          effectiveStatus: 'UNAVAILABLE',
          fallback: { enabled: false },
        },
      ]);
      fixture.detectChanges();
      const tutor = models.cards().find(card => card.spec.key === 'TUTOR')!.state;
      expect(tutor.currentModel).not.toBe('gpt-oss-120b');
      expect(tutor.currentProvider).toBeNull();
    }
  });

  it('requires a key even with the fallback on when no teacher key is active', () => {
    const models = render();
    fixture.componentRef.setInput('aiFunctions', [
      {
        function: 'TUTOR',
        effectiveMode: 'TEACHER_KEY_ONLY',
        effectiveStatus: 'UNAVAILABLE',
        fallback: { enabled: true },
      },
    ]);
    fixture.detectChanges();
    const tutor = models.cards().find(card => card.spec.key === 'TUTOR')!.state;
    expect(tutor.currentModel).not.toBe('gpt-oss-120b');
    expect(tutor.currentProvider).toBeNull();
  });

  it('aTutorWithATeachersPersonalKeySaysSo', () => {
    const models = render();
    fixture.componentRef.setInput('activations', [
      activation({ function: 'tutor', mine: false, ownerUserId: 'u2' }),
    ]);
    fixture.detectChanges();

    const tutor = models.cards()[0].state;
    expect(tutor.source).toBe('COURSE');
    expect(tutor.currentModel).toContain('Key personal de un docente');
    expect(tutor.assignedLabel).toBe('Con la key personal de otro docente');
  });

  it('myOwnTutorKeyShowsItsModel_andAnotherTeachersGeneratorIsNotMine', () => {
    const models = render();
    fixture.componentRef.setInput('activations', [
      activation({
        function: 'tutor',
        model: {
          modelDeploymentId: 'k1',
          modelId: 'claude-sonnet-5-5',
          credentialId: 'cr1',
          credentialName: 'Mi Anthropic',
        },
      }),
      activation({ function: 'generator', mine: false, ownerUserId: 'u2' }),
    ]);
    fixture.detectChanges();

    const byKey = (key: string): CourseFunctionState =>
      models.cards().find(card => card.spec.key === key)!.state;
    const tutor = byKey('TUTOR');
    expect(tutor.currentModel).toBe('claude-sonnet-5-5');
    expect(tutor.currentProvider).toBe('Mi Anthropic');
    expect(tutor.assignedLabel).toBe('Con tu key personal');
    expect(byKey('GENERATOR').source).toBe('GLOBAL');
  });

  it('everyPerCourseFunctionShowsTheKeyThatAnswersIt_notOnlyTheTutor', () => {
    const models = render();
    fixture.componentRef.setInput('activations', [
      activation({ function: 'moderator', mine: false, ownerUserId: 'u2' }),
      activation({
        function: 'evaluator',
        model: {
          modelDeploymentId: 'k2',
          modelId: 'claude-haiku-5-5',
          credentialId: 'cr1',
          credentialName: 'Mi Anthropic',
        },
      }),
    ]);
    fixture.detectChanges();

    const byKey = (key: string): CourseFunctionState =>
      models.cards().find(card => card.spec.key === key)!.state;
    expect(byKey('MODERATOR').assignedLabel).toBe('Con la key personal de otro docente');
    expect(byKey('EVALUATOR').assignedLabel).toBe('Con tu key personal');
    expect(byKey('EVALUATOR').currentProvider).toBe('Mi Anthropic');
  });

  it('anUnavailablePersonalKeyFallsBackToThePlatformModel', () => {
    const models = render();
    fixture.componentRef.setInput('activations', [
      activation({ function: 'tutor', status: 'UNAVAILABLE' }),
    ]);
    fixture.detectChanges();

    expect(models.cards()[0].state.currentModel).toBe('gpt-oss-120b');
  });

  it('aFailedLoadOffersRetry_andKeepsTheCardsSoEachOneStillSaysHowItStands', () => {
    const models = render();
    let retried = 0;
    models.retry.subscribe(() => retried++);
    fixture.componentRef.setInput('assignments', []);
    fixture.componentRef.setInput('statuses', [
      { function: 'TUTOR', status: 'No disponible', statusTone: 'danger', change: '', notes: [] },
    ]);
    fixture.componentRef.setInput('failed', true);
    fixture.detectChanges();

    expect(host().textContent).toContain('No se pudieron cargar las funciones del curso.');
    expect(models.cards().find(card => card.spec.key === 'TUTOR')?.state.status).toBe(
      'No disponible',
    );
    expect(host().querySelector('app-llm-function-card')).not.toBeNull();
    host().querySelector<HTMLElement>('generic-button')!.click();
    expect(retried).toBe(1);
  });

  it('showsAnOptionalFunctionWithoutAssignment_whenAChangeIsScheduledForIt', () => {
    const models = render();
    fixture.componentRef.setInput('statuses', [
      {
        function: 'AUTHORING',
        status: 'No disponible',
        statusTone: 'neutral',
        change: 'Cambia el 20/11/2026',
        notes: [],
      },
    ]);
    fixture.detectChanges();

    const authoring = models.cards().find(card => card.spec.key === 'AUTHORING');
    expect(authoring?.state.change).toBe('Cambia el 20/11/2026');
  });

  it('showsSkeletonsWhileLoading', () => {
    render();
    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();

    expect(host().querySelectorAll('generic-skeleton').length).toBe(2);
    expect(host().querySelector('app-llm-function-card')).toBeNull();
  });
});
