import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  GradingPlanDocument,
  GradingPlanItem,
  GradingPlanSimulationResponse,
} from '../../data-access/grading-plan.models';
import {
  GradingPlanSimulationComponent,
  SCORE_STEP,
  quantizeScore,
} from './grading-plan-simulation.component';

describe('GradingPlanSimulationComponent', () => {
  const item = (
    itemId: string,
    source: GradingPlanItem['source'] = 'DETERMINISTIC',
  ): GradingPlanItem => ({
    itemId,
    source,
    refType: source === 'NON_DETERMINISTIC' ? 'LLM_CRITERION' : 'DIMENSION',
    refId: itemId,
    weight: 50,
    priority: 1,
    minimum: null,
    configuration: { label: itemId, description: '', params: {} },
  });
  const document: GradingPlanDocument = {
    schemaVersion: 1,
    language: 'JAVA',
    passingThreshold: 60,
    items: [item('correctness'), item('names', 'NON_DETERMINISTIC')],
    instructionSections: [],
  };
  let fixture: ComponentFixture<GradingPlanSimulationComponent>;
  const component = (): GradingPlanSimulationComponent => fixture.componentInstance;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(GradingPlanSimulationComponent);
    fixture.componentRef.setInput('document', document);
    fixture.detectChanges();
  });

  it('starts with a usable hypothetical case for every current plan item', () => {
    const rendered = fixture.nativeElement as HTMLElement;
    expect(component().cases().length).toBe(1);
    expect(component().cases()[0].items).toEqual([
      // A new case starts as the "Cerca del mínimo" student, with that preset selected.
      { itemId: 'correctness', state: 'EVALUATED', score: '60' },
      { itemId: 'names', state: 'EVALUATED', score: '60' },
    ]);
    expect(rendered.textContent).toContain('Simular resultados');
    expect(rendered.querySelector('.probe-name h4')?.textContent?.trim()).toBe('Corrección');
    expect(rendered.querySelectorAll('input[type="range"]').length).toBe(2);
    expect(rendered.textContent).toContain('Probalo vos');
    expect(rendered.querySelector('.probe-title app-help-hint')).not.toBeNull();
    expect(rendered.querySelector('.probe-intro > .simulation-note')).not.toBeNull();
    expect(rendered.querySelector('.probe > .simulation-note')).toBeNull();
    expect(rendered.querySelector('.probe-row[data-tone="0"]')).not.toBeNull();
    expect(rendered.querySelector('.probe-row[data-tone="1"]')).not.toBeNull();
    expect(rendered.querySelector('.probe-presets generic-button button')?.className).toContain(
      'tpi-btn-secondary',
    );
    component().addCase();
    fixture.detectChanges();
    expect(rendered.querySelector('.probe-case-head generic-button button')?.className).toContain(
      'tpi-btn-ghost',
    );
  });

  it('localizes system dimension identifiers instead of exposing backend enum labels', () => {
    fixture.componentRef.setInput('document', {
      ...document,
      items: [
        {
          ...item('correctness'),
          refType: 'CATALOG_CRITERION',
          refId: 'CORRECTNESS',
          configuration: { label: 'CORRECTNESS', description: '', params: {} },
        },
      ],
    });
    fixture.detectChanges();

    const rendered = fixture.nativeElement as HTMLElement;
    expect(rendered.querySelector('.probe-name h4')?.textContent?.trim()).toBe('Correcci\u00f3n');
  });

  it('applies a mock-style score preset only to the selected case', () => {
    component().addCase();
    component().selectCase('case-1');
    component().applyScenario(30);

    expect(
      component()
        .cases()[0]
        .items.map(entry => entry.score),
    ).toEqual(['30', '30']);
    expect(
      component()
        .cases()[1]
        .items.map(entry => entry.score),
    ).toEqual(['60', '60']);
  });

  it('formats slider output without changing the precise score sent to the simulator', () => {
    component().changeScore('case-1', 'correctness', '63.5503250761254');
    fixture.detectChanges();

    const rendered = fixture.nativeElement as HTMLElement;
    expect(rendered.querySelector('.probe-score')?.textContent).toMatch(/63[.,]6/);
    expect(rendered.querySelector('.probe-score')?.textContent).not.toContain('63.5503250761254');
    expect(component().cases()[0].items[0].score).toBe('63.5503250761254');
  });

  it('restores the selected case to the default scores without changing its name', () => {
    component().changeLabel('case-1', 'Caso personalizado');
    component().applyScenario(35);
    component().resetActiveCase();

    expect(component().cases()[0].label).toBe('Caso personalizado');
    expect(component().activeScenario()).toBe('60');
    expect(
      component()
        .cases()[0]
        .items.map(entry => entry.score),
    ).toEqual(['60', '60']);
  });

  it('requires integer scores for AI criteria and does not emit invalid cases', () => {
    const requests: unknown[] = [];
    component().simulate.subscribe(value => requests.push(value));
    component().changeScore('case-1', 'names', '80.5');

    expect(component().canRun()).toBe(false);
    component().run();
    expect(requests).toEqual([]);

    component().changeScore('case-1', 'names', '80');
    expect(component().canRun()).toBe(true);
    component().run();
    expect(requests).toEqual([
      [
        {
          caseId: 'case-1',
          label: 'Estudiante simulado 1',
          items: [
            { itemId: 'correctness', state: 'EVALUATED', score: 60 },
            { itemId: 'names', state: 'EVALUATED', score: 80 },
          ],
        },
      ],
    ]);
  });

  describe('slider scores', () => {
    const decimalsOf = (value: string): number => value.split('.')[1]?.length ?? 0;
    const drag = (itemId: string, raw: string): void => {
      component().setActiveScore(itemId, raw);
      fixture.detectChanges();
    };

    it('kills the float noise of a 0.1 step (the regression value)', () => {
      expect(0.1 * 798).not.toBe(79.8);
      expect(quantizeScore(String(0.1 * 798), SCORE_STEP)).toBe('79.8');
      expect(quantizeScore('79.80000000000001', SCORE_STEP)).toBe('79.8');
      expect(quantizeScore(0.1 * 3, SCORE_STEP)).toBe('0.3');
      expect(quantizeScore('abc', SCORE_STEP)).toBe('abc');
      expect(quantizeScore('', SCORE_STEP)).toBe('');
    });

    it('emits a clean step-rounded score at every slider position', () => {
      for (let position = 0; position <= 1000; position++) {
        const raw = String(position * SCORE_STEP);
        drag('correctness', raw);
        const stored = component().cases()[0].items[0].score;
        expect(decimalsOf(stored)).toBeLessThanOrEqual(1);
        expect(stored).toBe(String(Number((position / 10).toFixed(1))));
        expect(component().scoreError(document.items[0], stored)).toBe('');
      }
      for (let position = 0; position <= 100; position++) {
        drag('names', String(position));
        expect(component().cases()[0].items[1].score).toBe(String(position));
      }
    });

    it('never shows the precision warning after dragging, and sends the clean value', () => {
      const requests: { items: { score?: number }[] }[][] = [];
      component().simulate.subscribe(value => requests.push(value as never));
      drag('correctness', '79.80000000000001');
      drag('names', '80');

      const rendered = fixture.nativeElement as HTMLElement;
      expect(rendered.textContent).not.toContain('hasta 12 decimales');
      expect(component().canRun()).toBe(true);
      component().run();
      expect(requests[0][0].items[0].score).toBe(79.8);
      expect(JSON.stringify(requests[0])).toContain('"score":79.8');
    });

    it('renders the real steps and cleans a value that arrives through an input event', () => {
      const ranges = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'input[type="range"]',
      );
      expect(ranges[0].getAttribute('step')).toBe('0.1');
      expect(ranges[1].getAttribute('step')).toBe('1');

      const requests: { items: { score?: number }[] }[][] = [];
      component().simulate.subscribe(value => requests.push(value as never));
      // A browser can hand over interpolated noise; an input event carries whatever it computed.
      Object.defineProperty(ranges[0], 'value', {
        get: () => '79.80000000000001',
        set: () => undefined,
        configurable: true,
      });
      ranges[0].dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();

      expect(component().cases()[0].items[0].score).toBe('79.8');
      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
        'hasta 12 decimales',
      );
      component().run();
      expect(requests[0][0].items[0].score).toBe(79.8);
    });

    it('keeps the 12 decimals check as a safety net for typed text', () => {
      component().changeScore('case-1', 'correctness', '80.1234567890123');
      expect(component().canRun()).toBe(false);
    });
  });

  it('blocks an invalid plan and scores with more than twelve decimal places', () => {
    fixture.componentRef.setInput('planValid', false);
    expect(component().canRun()).toBe(false);

    fixture.componentRef.setInput('planValid', true);
    component().changeScore('case-1', 'correctness', '80.1234567890123');
    expect(component().canRun()).toBe(false);
  });

  it('omits a score for not-applicable items and caps cases at twenty', () => {
    const requests: unknown[] = [];
    component().simulate.subscribe(value => requests.push(value));
    component().changeState('case-1', 'correctness', 'NOT_APPLICABLE');
    component().run();
    expect(requests[0]).toEqual([
      {
        caseId: 'case-1',
        label: 'Estudiante simulado 1',
        items: [
          { itemId: 'correctness', state: 'NOT_APPLICABLE' },
          { itemId: 'names', state: 'EVALUATED', score: 60 },
        ],
      },
    ]);

    for (let index = 0; index < 24; index++) component().addCase();
    expect(component().cases().length).toBe(20);
    expect(component().canAddCase()).toBe(false);
  });

  it('renders pass, fail and no-applicable outcomes from the backend response', () => {
    const rendered = fixture.nativeElement as HTMLElement;
    const response: GradingPlanSimulationResponse = {
      passingThreshold: 60,
      cases: [
        {
          caseId: 'pass',
          label: 'Caso aprobado',
          items: [],
          automaticGrade: 75,
          suggestedPass: true,
          failedMinimumItemIds: [],
          reason: 'PASSED',
        },
        {
          caseId: 'all-na',
          label: 'Sin evaluación aplicable',
          items: [],
          automaticGrade: null,
          suggestedPass: null,
          failedMinimumItemIds: [],
          reason: 'ALL_NOT_APPLICABLE',
        },
      ],
    };
    fixture.componentRef.setInput('result', response);
    fixture.detectChanges();

    expect(rendered.textContent).toContain('Caso aprobado');
    expect(rendered.textContent).toContain('Sin evaluación aplicable');
    expect(rendered.textContent).toContain('No hay evaluaciones aplicables');
  });

  it('renders contribution segments and threshold/minimum statuses from backend results', () => {
    const rendered = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('result', {
      passingThreshold: 60,
      cases: [
        {
          caseId: 'rules',
          label: 'Reglas visibles',
          items: [
            {
              itemId: 'correctness',
              source: 'DETERMINISTIC',
              state: 'EVALUATED',
              score: 40,
              weight: 50,
              effectiveWeight: 50,
              contribution: 20,
              exactContribution: 20,
              minimum: 60,
              minimumMet: false,
            },
            {
              itemId: 'names',
              source: 'NON_DETERMINISTIC',
              state: 'EVALUATED',
              score: 80,
              weight: 50,
              effectiveWeight: 50,
              contribution: 40,
              exactContribution: 40,
              minimum: null,
              minimumMet: null,
            },
          ],
          automaticGrade: 60,
          suggestedPass: false,
          failedMinimumItemIds: ['correctness'],
          reason: 'MINIMUM_NOT_MET',
        },
      ],
    });
    fixture.detectChanges();

    expect(rendered.querySelectorAll('.contribution-segment').length).toBe(2);
    expect(rendered.querySelector('.contribution-threshold')).not.toBeNull();
    expect(rendered.querySelectorAll('.rule-status').length).toBe(2);
    expect(rendered.querySelector('.probe-name h4')?.textContent?.trim()).toBe('Corrección');
    expect(rendered.textContent).toContain('60%');
  });

  it('shows only the weighted grade and verdict cards, with no challenge XP card', () => {
    const rendered = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('result', {
      passingThreshold: 60,
      cases: [
        {
          caseId: 'rules',
          label: 'Reglas visibles',
          items: [],
          automaticGrade: 80,
          suggestedPass: true,
          failedMinimumItemIds: [],
          reason: 'PASSED',
        },
      ],
    });
    fixture.detectChanges();

    expect(rendered.querySelectorAll('.result-card').length).toBe(2);
    expect(rendered.querySelector('.xp-card')).toBeNull();
    expect(rendered.querySelector('.simulation-results')?.textContent).not.toContain(
      'XP del desafío',
    );
  });

  describe('contribution bar scale', () => {
    const contributionItem = (
      itemId: string,
      contribution: number,
    ): GradingPlanSimulationResponse['cases'][number]['items'][number] => ({
      itemId,
      source: 'DETERMINISTIC' as const,
      state: 'EVALUATED' as const,
      score: 50,
      weight: 50,
      effectiveWeight: 50,
      contribution,
      exactContribution: contribution,
      minimum: null,
      minimumMet: null,
    });
    const render = (contributions: number[], automaticGrade: number): HTMLElement => {
      fixture.componentRef.setInput('result', {
        passingThreshold: 60,
        cases: [
          {
            caseId: 'scale',
            label: 'Scale',
            items: contributions.map((value, index) => contributionItem(`item-${index}`, value)),
            automaticGrade,
            suggestedPass: false,
            failedMinimumItemIds: [],
            reason: 'BELOW_THRESHOLD',
          },
        ],
      });
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };
    const widths = (rendered: HTMLElement): string[] =>
      Array.from(rendered.querySelectorAll<HTMLElement>('.contribution-segment')).map(
        segment => segment.style.width,
      );

    it('sizes each segment as its contribution percent of the track and shows the total', () => {
      const rendered = render([23, 4, 3], 30);
      const segments = Array.from(rendered.querySelectorAll<HTMLElement>('.contribution-segment'));

      expect(widths(rendered)).toEqual(['23%', '4%', '3%']);
      expect(segments.every(segment => segment.style.flexGrow === '')).toBe(true);
      expect(rendered.querySelector('.contribution-total-value')?.textContent?.trim()).toBe(
        '30 / 100',
      );
    });

    it('never lets the cumulative width exceed 100% of the track', () => {
      const rendered = render([70, 50, 20], 100);
      const total = widths(rendered).reduce((sum, width) => sum + parseFloat(width), 0);

      expect(widths(rendered)).toEqual(['70%', '30%']);
      expect(total).toBeLessThanOrEqual(100);
    });
  });
});
