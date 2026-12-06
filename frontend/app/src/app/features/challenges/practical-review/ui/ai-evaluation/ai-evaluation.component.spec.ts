import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { Provider } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import {
  provideEnglishI18n,
  provideFakeI18n,
  spanishSubset,
} from '../../../../../core/i18n/i18n-testing';

import { AiEvaluation } from '../../data-access/ai-evaluation.models';
import { AiEvaluationComponent } from './ai-evaluation.component';

describe('AiEvaluationComponent', () => {
  const evaluation: AiEvaluation = {
    attemptId: 'a1',
    courseCohortId: 'course',
    score: 0,
    currentScore: null,
    rubricVersionId: 'rubric',
    evaluatedAt: '2026-10-19T12:00:00Z',
    dimensions: [
      { key: 'efficiency', label: 'Eficiencia', weight: 100, score: 0, justification: null },
    ],
  };

  const renderFixture = (
    patch: Partial<AiEvaluation> = {},
    i18n: Provider = provideFakeI18n(
      spanishSubset('practicalReview.aiEvaluation', 'practicalReview.resultBreakdown'),
    ),
  ): ComponentFixture<AiEvaluationComponent> => {
    TestBed.configureTestingModule({
      providers: [provideSystemSettingsTesting(), i18n],
    });
    const fixture = TestBed.createComponent(AiEvaluationComponent);
    fixture.componentRef.setInput('evaluation', { ...evaluation, ...patch });
    fixture.detectChanges();
    return fixture;
  };
  const render = (patch: Partial<AiEvaluation> = {}, i18n?: Provider): HTMLElement =>
    renderFixture(patch, i18n).nativeElement as HTMLElement;

  it('shows a real zero and distinguishes a missing explanation', () => {
    const host = render();
    expect(host.textContent).toContain('0 / 100');
    expect(host.textContent).toContain('Eficiencia');
    expect(host.textContent).toContain('100 %');
    expect(host.textContent).not.toContain('Este resultado corresponde al uso del tutor de IA');
    expect(host.textContent).toContain('El evaluador no publicó una explicación');
    expect(host.textContent).not.toContain('Puntaje vigente tras revisión docente');
  });

  it('names a bare criterion key in the language of the screen and keeps a name the evaluator wrote', () => {
    const base = evaluation.dimensions[0];
    const host = render({
      dimensions: [
        { ...base, key: 'clarity', label: 'clarity' },
        { ...base, key: 'peer_review', label: 'peer_review' },
        { ...base, key: 'autonomy', label: 'Independencia' },
      ],
    });
    const names = Array.from(host.querySelectorAll('.eval-name')).map(node => node.textContent);

    expect(names).toEqual(['Claridad', 'Peer review', 'Independencia']);
    expect(host.textContent).not.toContain('clarity');
  });

  describe('rubric kind', () => {
    const institutionalKeys = ['clarity', 'autonomy', 'compliance', 'efficiency', 'progression'];
    const bareDimensions = (keys: readonly string[]): AiEvaluation['dimensions'] =>
      keys.map(key => ({ ...evaluation.dimensions[0], key, label: key, weight: null }));
    const names = (host: HTMLElement): (string | null)[] =>
      Array.from(host.querySelectorAll('.eval-name')).map(node => node.textContent);

    it('translates the five institutional keys in Spanish', () => {
      const host = render({
        rubricKind: 'DEFAULT_INSTITUTIONAL',
        dimensions: bareDimensions(institutionalKeys),
      });
      expect(names(host)).toEqual([
        'Claridad',
        'Autonomía',
        'Cumplimiento',
        'Eficiencia',
        'Progresión',
      ]);
    });

    it('translates the five institutional keys in English', () => {
      const host = render(
        { rubricKind: 'DEFAULT_INSTITUTIONAL', dimensions: bareDimensions(institutionalKeys) },
        provideEnglishI18n(),
      );
      expect(names(host)).toEqual([
        'Clarity',
        'Autonomy',
        'Compliance',
        'Efficiency',
        'Progression',
      ]);
    });

    it.each([undefined, null])('keeps translating the five keys when rubricKind is %s', kind => {
      const host = render({ rubricKind: kind, dimensions: bareDimensions(institutionalKeys) });
      expect(names(host)).toEqual([
        'Claridad',
        'Autonomía',
        'Cumplimiento',
        'Eficiencia',
        'Progresión',
      ]);
    });

    it('humanizes free keys of a modular rubric', () => {
      const host = render({
        rubricKind: 'MODULAR_CUSTOM',
        dimensions: bareDimensions(['test_coverage', 'peer_review']),
      });
      expect(names(host)).toEqual(['Test coverage', 'Peer review']);
    });

    it('never borrows the institutional label for a colliding modular key', () => {
      const host = render({
        rubricKind: 'MODULAR_CUSTOM',
        dimensions: bareDimensions(institutionalKeys),
      });
      expect(names(host)).toEqual([
        'Clarity',
        'Autonomy',
        'Compliance',
        'Efficiency',
        'Progression',
      ]);
      expect(host.textContent).not.toContain('Claridad');
    });

    it.each(['SOMETHING_NEW', 'modular_custom', ''])(
      'does not use institutional labels for the unrecognized kind "%s"',
      kind => {
        const host = render({ rubricKind: kind, dimensions: bareDimensions(institutionalKeys) });
        expect(names(host)).toEqual([
          'Clarity',
          'Autonomy',
          'Compliance',
          'Efficiency',
          'Progression',
        ]);
        expect(host.textContent).not.toContain('Claridad');
      },
    );

    it('lets a label given by the API win on a modular rubric', () => {
      const host = render({
        rubricKind: 'MODULAR_CUSTOM',
        dimensions: [{ ...evaluation.dimensions[0], key: 'clarity', label: 'Prompt quality' }],
      });
      expect(names(host)).toEqual(['Prompt quality']);
    });

    it('renders the justification of every dimension', () => {
      const fixture = renderFixture({
        rubricKind: 'MODULAR_CUSTOM',
        dimensions: ['a', 'b', 'c'].map(key => ({
          ...evaluation.dimensions[0],
          key,
          label: key,
          justification: `Because ${key}`,
        })),
      });
      const host = fixture.nativeElement as HTMLElement;
      // The table opens one criterion at a time, so each is opened in turn.
      const toggles = Array.from(host.querySelectorAll<HTMLElement>('.row-toggle'));
      expect(toggles).toHaveLength(3);
      ['a', 'b', 'c'].forEach((key, index) => {
        if (toggles[index].getAttribute('aria-expanded') !== 'true') toggles[index].click();
        fixture.detectChanges();
        expect(host.textContent).toContain(`Because ${key}`);
      });
    });
  });

  it('draws the criteria in the same table as the result, without columns it has no data for', () => {
    const base = evaluation.dimensions[0];
    const host = render({
      dimensions: [
        { ...base, key: 'clarity', label: 'clarity', weight: null, score: 20 },
        {
          ...base,
          key: 'autonomy',
          label: 'autonomy',
          weight: null,
          score: 25,
        },
      ],
      score: 24,
    });
    const headers = Array.from(host.querySelectorAll('thead th')).map(node =>
      node.textContent?.trim(),
    );

    expect(host.querySelector('app-result-breakdown table')).not.toBeNull();
    expect(headers).toEqual(['Evaluación', 'Logro']);
    expect(host.querySelector('tfoot')?.textContent).toContain('Puntaje del uso de IA');
    expect(host.querySelector('tfoot')?.textContent).toContain('24');
    expect(host.textContent).not.toContain('No disponible');
  });

  it('shows each AI criterion contribution from its score and weight', () => {
    const dimension = evaluation.dimensions[0];
    const host = render({
      score: 20,
      dimensions: [{ ...dimension, weight: 25, score: 80 }],
    });
    const headers = Array.from(host.querySelectorAll('thead th')).map(node =>
      node.textContent?.trim(),
    );

    expect(headers).toEqual(['Evaluación', 'Peso', 'Logro', 'Puntaje que aporta']);
    expect(host.querySelector('tbody')?.textContent).toContain('20');
    expect(host.textContent).toContain('80 × 25 % = 20 puntos');
  });

  it('labels the current score when a teacher has corrected the total', () => {
    const host = render({ currentScore: 0 });
    expect(host.textContent).toContain('Puntaje vigente tras revisión docente');
    expect(host.querySelector('.current')?.textContent).toContain('0 / 100');
    expect(host.querySelector('.scores')).toBeNull();
  });

  it('renders evaluator text as text, never as HTML', () => {
    const host = render({
      dimensions: [
        {
          ...evaluation.dimensions[0],
          justification: '<img src=x onerror=alert(1)>',
        },
      ],
    });
    expect(host.querySelector('img')).toBeNull();
    expect(host.textContent).toContain('<img src=x onerror=alert(1)>');
  });

  it('notEvaluatedShowsWhy', () => {
    const host = render({
      status: 'NOT_EVALUATED',
      notEvaluatedReason: 'NO_CHAT',
      score: null,
      evaluatedAt: null,
      dimensions: [],
    });
    expect(host.textContent).toContain(
      'No se evaluó el uso de IA: el intento no tuvo conversación con el tutor',
    );
    expect(host.textContent).not.toContain('/ 100');
  });

  it.each([
    ['AI_NOT_ALLOWED', 'este intento no permitía el uso de IA'],
    ['EVALUATION_FAILED', 'la evaluación automática no pudo completarse'],
    ['EVALUATION_TIMED_OUT', 'la evaluación tardó demasiado y no se completó'],
  ])('says why the evaluation of %s has no grade', (reason, text) => {
    const host = render({
      status: 'NOT_EVALUATED',
      notEvaluatedReason: reason,
      score: null,
      evaluatedAt: null,
      dimensions: [],
    });
    expect(host.textContent).toContain(`No se evaluó el uso de IA: ${text}`);
  });

  it('says a not evaluated attempt without a known reason in general words', () => {
    const host = render({
      status: 'NOT_EVALUATED',
      notEvaluatedReason: 'SOMETHING_NEW',
      score: null,
      evaluatedAt: null,
      dimensions: [],
    });
    expect(host.textContent).toContain('No se evaluó el uso de IA en este intento.');
  });

  it('pendingShowsPending', () => {
    const host = render({
      status: 'PENDING',
      score: null,
      evaluatedAt: null,
      dimensions: [],
    });
    expect(host.textContent).toContain('todavía está en curso');
    expect(host.textContent).not.toContain('/ 100');
  });

  it('keeps showing the score of an evaluation whose status is DONE', () => {
    const host = render({ status: 'DONE' });
    expect(host.textContent).toContain('0 / 100');
  });
});

describe('AiEvaluationComponent: grade under review', () => {
  const held: AiEvaluation = {
    attemptId: 'a1',
    courseCohortId: 'course',
    status: 'UNDER_REVIEW',
    score: null,
    currentScore: null,
    rubricVersionId: 'rubric',
    evaluatedAt: null,
    dimensions: [],
  };

  const render = (patch: Partial<AiEvaluation>, staffView = false): HTMLElement => {
    TestBed.configureTestingModule({
      providers: [
        provideSystemSettingsTesting(),
        provideFakeI18n(
          spanishSubset('practicalReview.aiEvaluation', 'practicalReview.resultBreakdown'),
        ),
      ],
    });
    const fixture = TestBed.createComponent(AiEvaluationComponent);
    fixture.componentRef.setInput('evaluation', { ...held, ...patch });
    fixture.componentRef.setInput('staffView', staffView);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  it('tells the student the grade is under review by their teacher, with no number', () => {
    const host = render({});
    expect(host.textContent).toContain('Tu nota de uso de IA está en revisión por tu docente.');
    expect(host.textContent).not.toContain('/ 100');
    expect(host.textContent).not.toContain('todavía está en curso');
  });

  it('reads the review state of the learner view even when the status says done', () => {
    const host = render({ status: 'DONE', reviewState: 'UNDER_REVIEW' });
    expect(host.textContent).toContain('está en revisión por tu docente');
  });

  it('tells the teacher the grade is held for them instead', () => {
    const host = render({}, true);
    expect(host.textContent).toContain('La nota de la IA está retenida');
    expect(host.textContent).not.toContain('por tu docente');
  });
});
