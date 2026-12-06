import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  ExecutionFunction,
  SelectionResolution,
  TechnologyOption,
} from '../../data-access/technology-selection.models';

import { TechnologyCompositionSummaryComponent } from './technology-composition-summary.component';

const OPTIONS: TechnologyOption[] = [
  {
    id: 'java',
    name: 'Java',
    language: null,
    kind: 'backend',
    available: true,
    reason: null,
    combinations: [],
  },
  {
    id: 'javascript',
    name: 'JavaScript',
    language: null,
    kind: 'dual',
    available: true,
    reason: null,
    combinations: [],
  },
  {
    id: 'angular',
    name: 'Angular',
    language: null,
    kind: 'frontend',
    available: true,
    reason: null,
    combinations: [],
  },
];

function answer(overrides: Partial<SelectionResolution>): SelectionResolution {
  return {
    catalogVersion: 1,
    selection: [],
    status: 'RESOLVED',
    language: null,
    frontendKind: null,
    compositionVersion: null,
    executionFunction: null,
    persistenceKind: null,
    components: [],
    questions: [],
    unsupportedReason: null,
    message: null,
    ...overrides,
  };
}

describe('TechnologyCompositionSummaryComponent', () => {
  let fixture: ComponentFixture<TechnologyCompositionSummaryComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent?.replace(/\s+/g, ' ') ?? '';

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TechnologyCompositionSummaryComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(TechnologyCompositionSummaryComponent);
    fixture.componentRef.setInput('options', OPTIONS);
  });

  it('is a polite live region that is busy while the answer is asked', () => {
    fixture.componentRef.setInput('state', 'loading');
    fixture.detectChanges();
    const region = host().querySelector('section');
    expect(region?.getAttribute('aria-live')).toBe('polite');
    expect(region?.getAttribute('aria-busy')).toBe('true');
    expect(host().querySelector('generic-spinner')).not.toBeNull();
  });

  it('shows the composition exactly as the backend answered it', () => {
    fixture.componentRef.setInput('state', 'answered');
    fixture.componentRef.setInput(
      'result',
      answer({
        selection: ['java', 'angular'],
        components: [
          { technology: 'java', role: 'BACKEND', runtime: 'java' },
          { technology: 'angular', role: 'FRONTEND', runtime: 'node' },
        ],
      }),
    );
    fixture.detectChanges();
    const rows = Array.from(host().querySelectorAll('li')).map(row =>
      row.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(rows).toEqual([
      'Java Se ejecuta como backend java',
      'Angular Se ejecuta como frontend node',
    ]);
    expect(host().querySelector('generic-radio-group')).toBeNull();
  });

  it('names the role of an application persistence instead of showing the raw enum', () => {
    fixture.componentRef.setInput('state', 'answered');
    fixture.componentRef.setInput(
      'result',
      answer({
        selection: ['java', 'h2'],
        components: [
          { technology: 'java', role: 'BACKEND', runtime: 'java' },
          { technology: 'h2', role: 'PERSISTENCE', runtime: 'java' },
        ],
      }),
    );
    fixture.detectChanges();
    const rows = Array.from(host().querySelectorAll('li')).map(row =>
      row.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(rows[1]).not.toContain('PERSISTENCE');
    expect(rows[1]).toContain('Guarda los datos en una base en memoria');
  });

  it('says an inline challenge is solved in the browser instead of how it runs', () => {
    fixture.componentRef.setInput('state', 'answered');
    fixture.componentRef.setInput('inline', true);
    fixture.componentRef.setInput(
      'result',
      answer({
        selection: ['java'],
        components: [{ technology: 'java', role: 'BACKEND', runtime: 'java' }],
      }),
    );
    fixture.detectChanges();
    const rows = Array.from(host().querySelectorAll('li')).map(row =>
      row.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(rows).toEqual(['Java Se resuelve en el navegador java']);
  });

  it('asks the function of a standalone JavaScript pick with the options the backend returned', () => {
    fixture.componentRef.setInput('state', 'answered');
    fixture.componentRef.setInput('asksFunction', true);
    fixture.componentRef.setInput('questions', [
      {
        id: 'execution_function',
        technologies: ['javascript'],
        options: ['BACKEND', 'FRONTEND'],
        reason: 'Either',
      },
    ]);
    fixture.componentRef.setInput(
      'result',
      answer({
        selection: ['javascript'],
        status: 'NEEDS_CLARIFICATION',
        questions: [
          {
            id: 'execution_function',
            technologies: ['javascript'],
            options: ['BACKEND', 'FRONTEND'],
            reason: 'Either',
          },
        ],
      }),
    );
    fixture.detectChanges();
    expect(text()).toContain('Elegí una opción para continuar');
    const radios = Array.from(host().querySelectorAll<HTMLInputElement>('input[type="radio"]'));
    expect(radios.map(radio => radio.value)).toEqual(['BACKEND', 'FRONTEND']);
    expect(radios.some(radio => radio.checked)).toBe(false);

    const chosen: ExecutionFunction[] = [];
    fixture.componentInstance.functionChosen.subscribe(value => chosen.push(value));
    radios[1]?.click();
    expect(chosen).toEqual(['FRONTEND']);
  });

  it('keeps every answer control outside the live region so choosing is never announced as a change', () => {
    const question = {
      id: 'execution_function',
      technologies: ['javascript'],
      options: ['BACKEND', 'FRONTEND'],
      reason: 'Either',
    };
    fixture.componentRef.setInput('state', 'answered');
    fixture.componentRef.setInput('asksFunction', true);
    fixture.componentRef.setInput('questions', [question]);
    fixture.componentRef.setInput(
      'result',
      answer({ selection: ['javascript'], status: 'NEEDS_CLARIFICATION', questions: [question] }),
    );
    fixture.detectChanges();

    const live = host().querySelectorAll('[aria-live]');
    expect(live.length).toBe(1);
    expect(live[0]?.textContent).toContain('Elegí una opción para continuar');
    expect(live[0]?.querySelector('input, generic-radio-group, fieldset')).toBeNull();
    const group = host().querySelector('generic-radio-group fieldset');
    expect(group?.querySelector('legend')?.textContent).toContain('JavaScript');
    expect(group?.closest('[aria-live]')).toBeNull();
    expect(group?.querySelectorAll('input[type="radio"][name="execution-function"]').length).toBe(
      2,
    );
  });

  it('explains every question the backend asks and answers a technology one by ticking it', () => {
    const questions = [
      {
        id: 'backend',
        technologies: ['angular'],
        options: ['java'],
        reason: 'Angular needs a backend',
      },
      {
        id: 'future_question',
        technologies: ['angular'],
        options: ['SOMETHING'],
        reason: 'A reason the screen has no text for',
      },
    ];
    fixture.componentRef.setInput('state', 'answered');
    fixture.componentRef.setInput('questions', questions);
    fixture.componentRef.setInput(
      'result',
      answer({ selection: ['angular'], status: 'NEEDS_CLARIFICATION', questions }),
    );
    fixture.detectChanges();

    expect(text()).toContain('Este frontend necesita un backend');
    expect(text()).toContain('A reason the screen has no text for');
    // Only the question whose options are catalog technologies gets an answer; nothing is guessed.
    const buttons = Array.from(host().querySelectorAll<HTMLButtonElement>('generic-button button'));
    expect(buttons.map(button => button.textContent?.trim())).toEqual(['Agregar Java']);
    expect(buttons[0]?.closest('[aria-live]')).toBeNull();
    expect(buttons[0]?.closest('[role="group"]')?.getAttribute('aria-label')).toContain(
      'Este frontend necesita un backend',
    );
    expect(host().querySelector('generic-radio-group')).toBeNull();

    const chosen: string[] = [];
    fixture.componentInstance.technologyChosen.subscribe(id => chosen.push(id));
    buttons[0]?.click();
    expect(chosen).toEqual(['java']);
  });

  it('keeps the picker after the answer resolved, showing the function the backend returned', () => {
    fixture.componentRef.setInput('state', 'answered');
    fixture.componentRef.setInput('asksFunction', true);
    fixture.componentRef.setInput(
      'result',
      answer({
        selection: ['javascript'],
        executionFunction: 'BACKEND',
        components: [{ technology: 'javascript', role: 'BACKEND', runtime: 'node' }],
      }),
    );
    fixture.detectChanges();
    const radios = Array.from(host().querySelectorAll<HTMLInputElement>('input[type="radio"]'));
    expect(radios.find(radio => radio.checked)?.value).toBe('BACKEND');
    expect(text()).toContain('JavaScript Se ejecuta como backend');
  });

  it('explains an unsupported combination by its code, and falls back to the backend message', () => {
    fixture.componentRef.setInput('state', 'answered');
    fixture.componentRef.setInput(
      'result',
      answer({
        status: 'UNSUPPORTED',
        unsupportedReason: 'single_frontend_only',
        message: 'A challenge has one frontend at most',
      }),
    );
    fixture.detectChanges();
    expect(text()).toContain('Un desafío tiene un frontend como máximo.');

    fixture.componentRef.setInput(
      'result',
      answer({ status: 'UNSUPPORTED', unsupportedReason: 'future_code', message: 'Backend says' }),
    );
    fixture.detectChanges();
    expect(text()).toContain('Backend says');
  });

  it('offers a retry when the combination could not be checked', () => {
    const retries: unknown[] = [];
    fixture.componentInstance.retry.subscribe(() => retries.push(1));
    fixture.componentRef.setInput('state', 'error');
    fixture.detectChanges();
    host().querySelector<HTMLButtonElement>('generic-button button')?.click();
    expect(retries.length).toBe(1);
  });
});
