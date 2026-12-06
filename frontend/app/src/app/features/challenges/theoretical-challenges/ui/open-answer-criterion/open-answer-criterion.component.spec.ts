import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { BehaviorSubject, Observable, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericSelect, GenericTextarea } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  OpenAnswerRubric,
  RubricSuggestion,
  RubricSuggestionRequest,
} from '../../data-access/open-answer-rubric.models';

import { OpenAnswerCriterionComponent } from './open-answer-criterion.component';
import { provideOpenAnswerRubricStub } from './open-answer-criterion.testing';

const rubric = (id: string, over: Partial<OpenAnswerRubric> = {}): OpenAnswerRubric => ({
  id,
  version: 1,
  title: `Rúbrica ${id}`,
  description: `Descripción de ${id}`,
  gradingInstructions: `Criterio de ${id}`,
  default: false,
  ...over,
});

const CATALOG = [rubric('general', { default: true }), rubric('comparison')];

describe('OpenAnswerCriterionComponent (D19)', () => {
  let fixture: ComponentFixture<OpenAnswerCriterionComponent>;
  let course: BehaviorSubject<ReturnType<typeof convertToParamMap>>;
  let suggest: (id: string, request: RubricSuggestionRequest) => Observable<RubricSuggestion>;
  let answer: Subject<RubricSuggestion>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent?.replace(/\s+/g, ' ') ?? '';
  const textarea = (): GenericTextarea =>
    fixture.debugElement.query(By.directive(GenericTextarea)).componentInstance as GenericTextarea;
  const select = (): GenericSelect | undefined =>
    fixture.debugElement.query(By.directive(GenericSelect))?.componentInstance as
      GenericSelect | undefined;
  const click = (label: string): void => {
    [...host().querySelectorAll('generic-button')]
      .find(element => element.textContent?.includes(label))
      ?.dispatchEvent(new Event('click'));
    fixture.detectChanges();
  };
  const modalButton = (label: string): HTMLElement | undefined =>
    [...host().querySelectorAll<HTMLElement>('generic-confirm-modal button')].find(
      button => button.textContent?.trim() === label,
    );
  const improve = (): HTMLElement | undefined =>
    [...host().querySelectorAll<HTMLElement>('generic-button')].find(element =>
      element.textContent?.includes('Mejorar con IA'),
    );

  const setup = (
    inputs: { statement?: string; applyDefault?: boolean; text?: string } = {},
    aiEnabled: boolean | null = null,
    catalogFails = false,
  ): void => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: ActivatedRoute, useValue: { pathFromRoot: [{ paramMap: course }] } },
        ...provideOpenAnswerRubricStub({
          rubrics: CATALOG,
          catalogFails,
          aiEnabled,
          suggest: (id: string, request: RubricSuggestionRequest) => suggest(id, request),
        }),
      ],
    });
    fixture = TestBed.createComponent(OpenAnswerCriterionComponent);
    fixture.componentRef.setInput('statement', inputs.statement ?? 'Explique la herencia');
    fixture.componentRef.setInput('applyDefault', inputs.applyDefault ?? false);
    fixture.componentInstance.text.set(inputs.text ?? '');
    fixture.detectChanges();
  };

  beforeEach(() => {
    course = new BehaviorSubject(convertToParamMap({ cohortId: 'course-1' }));
    answer = new Subject<RubricSuggestion>();
    suggest = vi.fn(() => answer);
  });

  it('starts a new question from the default predefined rubric', () => {
    setup({ applyDefault: true });

    expect(fixture.componentInstance.text()).toBe('Criterio de general');
    expect(fixture.componentInstance.rubricRef()).toEqual({ id: 'general', version: 1 });
  });

  it('tells the form when it filled in the default by itself', () => {
    const applied = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: ActivatedRoute, useValue: { pathFromRoot: [{ paramMap: course }] } },
        ...provideOpenAnswerRubricStub({ rubrics: CATALOG }),
      ],
    });
    fixture = TestBed.createComponent(OpenAnswerCriterionComponent);
    fixture.componentInstance.defaultApplied.subscribe(applied);
    fixture.componentRef.setInput('statement', 'Explique la herencia');
    fixture.componentRef.setInput('applyDefault', true);
    fixture.detectChanges();

    expect(applied).toHaveBeenCalledTimes(1);
  });

  it('says the catalog failed and still lets the professor write the criterion', () => {
    setup({}, null, true);

    expect(select()).toBeUndefined();
    expect(text()).toContain('No pudimos traer las rúbricas predefinidas');
    textarea().value.set('Mi criterio');
    fixture.detectChanges();
    expect(fixture.componentInstance.text()).toBe('Mi criterio');
  });

  it('leaves an edited question as it was', () => {
    setup({ applyDefault: false });

    expect(fixture.componentInstance.text()).toBe('');
    expect(fixture.componentInstance.rubricRef()).toBeNull();
  });

  it('does not overwrite what is already written when it starts from the default', () => {
    setup({ applyDefault: true, text: 'Mi criterio' });

    expect(fixture.componentInstance.text()).toBe('Mi criterio');
    expect(fixture.componentInstance.rubricRef()).toBeNull();
  });

  it('copies the chosen rubric and its reference into an empty field', () => {
    setup();

    select()?.value.set('comparison');
    fixture.detectChanges();

    expect(fixture.componentInstance.text()).toBe('Criterio de comparison');
    expect(fixture.componentInstance.rubricRef()).toEqual({ id: 'comparison', version: 1 });
  });

  it('asks before replacing what the professor wrote with a predefined rubric', () => {
    setup({ text: 'Mi criterio' });

    select()?.value.set('comparison');
    fixture.detectChanges();

    expect(fixture.componentInstance.text()).toBe('Mi criterio');
    expect(text()).toContain('¿Reemplazar tu criterio?');
  });

  it('swaps a predefined rubric the professor did not edit without asking', () => {
    setup({ applyDefault: true });

    select()?.value.set('comparison');
    fixture.detectChanges();

    expect(text()).not.toContain('¿Reemplazar tu criterio?');
    expect(fixture.componentInstance.text()).toBe('Criterio de comparison');
    expect(fixture.componentInstance.rubricRef()).toEqual({ id: 'comparison', version: 1 });
  });

  it('asks again once the professor edited the predefined rubric', () => {
    setup({ applyDefault: true });
    textarea().value.set('Criterio de general, ajustado');
    fixture.detectChanges();

    select()?.value.set('comparison');
    fixture.detectChanges();

    expect(fixture.componentInstance.text()).toBe('Criterio de general, ajustado');
    expect(text()).toContain('¿Reemplazar tu criterio?');
  });

  it('replaces what the professor wrote once they confirm', () => {
    setup({ text: 'Mi criterio' });

    select()?.value.set('comparison');
    fixture.detectChanges();
    modalButton('Reemplazar')?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.text()).toBe('Criterio de comparison');
    expect(select()?.value()).toBe('comparison');
  });

  it('puts the select back on the applied rubric when the professor cancels', () => {
    setup({ text: 'Mi criterio' });

    select()?.value.set('comparison');
    fixture.detectChanges();
    modalButton('Cancelar')?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.text()).toBe('Mi criterio');
    expect(fixture.componentInstance.rubricRef()).toBeNull();
    expect(select()?.value()).toBe('');
  });

  it('marks the replace confirmation as destructive, since it drops what was written', () => {
    setup({ text: 'Mi criterio' });

    select()?.value.set('comparison');
    fixture.detectChanges();
    const confirm = [...host().querySelectorAll('generic-confirm-modal button')].find(
      button => button.textContent?.trim() === 'Reemplazar',
    );

    expect(confirm?.classList.contains('tpi-btn-danger')).toBe(true);
  });

  it('drops the reference once the professor edits the text of a predefined rubric', () => {
    setup({ applyDefault: true });

    textarea().value.set('Criterio de general, ajustado');
    fixture.detectChanges();

    expect(fixture.componentInstance.text()).toBe('Criterio de general, ajustado');
    expect(fixture.componentInstance.rubricRef()).toBeNull();
  });

  it('keeps the reference while the text is still the one of the rubric', () => {
    setup({ applyDefault: true });

    textarea().value.set('Criterio de general');
    fixture.detectChanges();

    expect(fixture.componentInstance.rubricRef()).toEqual({ id: 'general', version: 1 });
  });

  it('limits the criterion to 4000 characters, with a counter', () => {
    setup();

    expect(textarea().maxLength()).toBe(4000);
    expect(textarea().showCount()).toBe(true);
  });

  describe('Improve with AI', () => {
    it('asks the assistant for the course of the route, with the statement and the current text', () => {
      setup({ text: ' Mi criterio ' });

      click('Mejorar con IA');

      expect(suggest).toHaveBeenCalledWith('course-1', {
        questionStatement: 'Explique la herencia',
        gradingInstructions: 'Mi criterio',
      });
      expect(text()).toContain('Puede tardar unos 15 segundos');
    });

    it('asks for a first draft when there is no criterion yet', () => {
      setup();

      click('Mejorar con IA');

      expect(suggest).toHaveBeenCalledWith('course-1', {
        questionStatement: 'Explique la herencia',
      });
    });

    it('shows the proposal and the rationale next to the current criterion without applying it', () => {
      setup({ text: 'Mi criterio' });

      click('Mejorar con IA');
      answer.next({
        gradingInstructions: 'Criterio mejorado',
        rationale: 'Agrega el reparto de la nota',
        model: 'm',
        promptVersion: 'p1',
      });
      fixture.detectChanges();

      expect(text()).toContain('Criterio mejorado');
      expect(text()).toContain('Agrega el reparto de la nota');
      expect(text()).toContain('Mi criterio');
      expect(fixture.componentInstance.text()).toBe('Mi criterio');
    });

    it('applies the proposal only when the professor accepts it, and it is no predefined rubric', () => {
      setup({ applyDefault: true });

      click('Mejorar con IA');
      answer.next({
        gradingInstructions: 'Criterio mejorado',
        rationale: '',
        model: 'm',
        promptVersion: 'p',
      });
      fixture.detectChanges();
      click('Usar esta');

      expect(fixture.componentInstance.text()).toBe('Criterio mejorado');
      expect(fixture.componentInstance.rubricRef()).toBeNull();
      expect(text()).not.toContain('Propuesta del asistente');
    });

    it('does not let a proposal longer than the field be used', () => {
      setup({ text: 'Mi criterio' });

      click('Mejorar con IA');
      answer.next({
        gradingInstructions: 'x'.repeat(4001),
        rationale: '',
        model: 'm',
        promptVersion: 'p',
      });
      fixture.detectChanges();
      click('Usar esta');

      expect(text()).toContain('supera los 4000 caracteres');
      expect(fixture.componentInstance.text()).toBe('Mi criterio');
    });

    it('does not apply a proposal once the criterion changed after asking for it', () => {
      setup({ text: 'Mi criterio' });

      click('Mejorar con IA');
      answer.next({
        gradingInstructions: 'Criterio mejorado',
        rationale: '',
        model: 'm',
        promptVersion: 'p',
      });
      fixture.componentInstance.text.set('Mi criterio editado');
      fixture.detectChanges();
      click('Usar esta');

      expect(text()).toContain('quedó vieja');
      expect(fixture.componentInstance.text()).toBe('Mi criterio editado');
    });

    it('does not apply a proposal once the statement changed after asking for it', () => {
      setup({ text: 'Mi criterio' });

      click('Mejorar con IA');
      fixture.componentRef.setInput('statement', 'Explique el polimorfismo');
      answer.next({
        gradingInstructions: 'Criterio mejorado',
        rationale: '',
        model: 'm',
        promptVersion: 'p',
      });
      fixture.detectChanges();
      click('Usar esta');

      expect(text()).toContain('quedó vieja');
      expect(fixture.componentInstance.text()).toBe('Mi criterio');
    });

    it('discards the proposal and keeps the criterion', () => {
      setup({ text: 'Mi criterio' });

      click('Mejorar con IA');
      answer.next({
        gradingInstructions: 'Criterio mejorado',
        rationale: '',
        model: 'm',
        promptVersion: 'p',
      });
      fixture.detectChanges();
      click('Descartar');

      expect(fixture.componentInstance.text()).toBe('Mi criterio');
      expect(text()).not.toContain('Propuesta del asistente');
    });

    it('puts the ghost discard before the primary use of the proposal', () => {
      setup({ text: 'Mi criterio' });

      click('Mejorar con IA');
      answer.next({
        gradingInstructions: 'Criterio mejorado',
        rationale: '',
        model: 'm',
        promptVersion: 'p',
      });
      fixture.detectChanges();
      const buttons = [...host().querySelectorAll('.proposal-actions generic-button')];

      expect(buttons.map(button => button.textContent?.trim())).toEqual(['Descartar', 'Usar esta']);
      expect(buttons[0].querySelector('button')?.classList.contains('tpi-btn-ghost')).toBe(true);
      expect(buttons[1].querySelector('button')?.classList.contains('tpi-btn-primary')).toBe(true);
    });

    it('lets the professor cancel the wait', () => {
      setup();

      click('Mejorar con IA');
      expect(answer.observed).toBe(true);
      click('Cancelar');

      expect(answer.observed).toBe(false);
      expect(improve()).toBeDefined();
    });

    it('is off, and says why, when the course does not use AI', () => {
      setup({}, false);

      expect(improve()?.querySelector('button')?.disabled).toBe(true);
      expect(text()).toContain('Este curso no usa IA');
    });

    it('is available when the course is not known yet: the 409 would say so anyway', () => {
      setup({}, null);

      expect(improve()?.querySelector('button')?.disabled).toBe(false);
    });

    it('is off without a statement, because the assistant has nothing to improve on', () => {
      setup({ statement: '   ' });

      expect(improve()?.querySelector('button')?.disabled).toBe(true);
      expect(text()).toContain('Escribí el enunciado');
    });

    it('is off outside a course', () => {
      course.next(convertToParamMap({}));
      setup();

      expect(improve()?.querySelector('button')?.disabled).toBe(true);
    });

    it('words the failures of the assistant, not those of the generator', () => {
      suggest = vi.fn(() =>
        throwError(
          () =>
            new HttpErrorResponse({ status: 409, error: { status: 409, error: 'ai_disabled' } }),
        ),
      );
      setup();

      click('Mejorar con IA');

      expect(text()).toContain('El asistente no está disponible');
      expect(text()).not.toContain('generador');
      expect(improve()).toBeDefined();
    });
  });

  describe('structure of the section', () => {
    const status = (): string =>
      [...host().querySelectorAll('.state > *')].map(each => each.textContent?.trim()).join(' ');

    it('does not announce the summary on its own: the sum of the criteria already does', () => {
      const state = host().querySelector('.state');

      expect(state).not.toBeNull();
      expect(state?.getAttribute('role')).toBeNull();
      expect(state?.getAttribute('aria-live')).toBeNull();
    });

    it('explains what the AI looks at and «Mejorar con IA» with a help beside each, never inside', () => {
      setup();
      const titleHelp = host().querySelector(
        '.section-head .title-row button[aria-label="Ayuda: Qué mira la IA"]',
      );
      const improveHelp = host().querySelector(
        '.assistant .improve-row button[aria-label="Ayuda: Mejorar con IA"]',
      );

      expect(titleHelp).not.toBeNull();
      expect(titleHelp!.closest('h3')).toBeNull();
      expect(improveHelp).not.toBeNull();
    });

    it('puts the predefined rubric first, then the text, then the assistant', () => {
      setup();
      const order = [
        host().querySelector('.section-head'),
        host().querySelector('generic-select'),
        host().querySelector('generic-textarea'),
        host().querySelector('.assistant'),
      ];

      expect(order.every(each => each !== null)).toBe(true);
      for (let i = 1; i < order.length; i++) {
        expect(
          order[i - 1]!.compareDocumentPosition(order[i]!) & Node.DOCUMENT_POSITION_FOLLOWING,
        ).toBeTruthy();
      }
      expect(host().querySelector('h3')?.textContent).toContain('Qué mira la IA');
    });

    it('says a predefined rubric is predefined, with its title and whether it is recommended', () => {
      setup({ applyDefault: true });

      expect(status()).toBe('Predefinida Rúbrica general (recomendada)');
    });

    it('names a predefined rubric that is not the recommended one without the suffix', () => {
      setup();

      select()?.value.set('comparison');
      fixture.detectChanges();

      expect(status()).toBe('Predefinida Rúbrica comparison');
    });

    it('calls the criterion custom once the professor types', () => {
      setup({ applyDefault: true });

      textarea().value.set('Mi criterio');
      fixture.detectChanges();

      expect(status()).toBe('Criterio propio');
    });

    it('does not claim what the AI does without a criterion', () => {
      setup();

      expect(status()).toBe('Sin criterio de corrección');
    });

    it('sums the weighted criteria in the status line', () => {
      setup();
      fixture.componentRef.setInput('withCriteria', true);
      fixture.componentRef.setInput('criteria', [
        { key: 'a', name: 'A', description: 'a', weight: 60 },
        { key: 'b', name: 'B', description: 'b', weight: 30 },
      ]);
      fixture.detectChanges();

      expect(status()).toBe('2 criterios · 90 %');
    });

    it('shows the predefined rubrics without a "Más opciones" to open', () => {
      setup();

      expect(host().querySelector('generic-disclosure')).toBeNull();
      expect(text()).not.toContain('Más opciones');
      expect(select()).toBeDefined();
    });

    it('sizes the select to its longest option, not to the whole block', () => {
      setup();

      expect(select()?.chars()).toBe('Rúbrica general (recomendada)'.length);
    });

    it('warns when the catalog failed, where the select would be', () => {
      setup({}, null, true);

      expect(select()).toBeUndefined();
      expect(text()).toContain('No pudimos traer las rúbricas predefinidas');
    });

    it('shows the problem of the back with the rubric reference under the select', () => {
      setup();
      fixture.componentRef.setInput('presetError', 'La rúbrica no existe');
      fixture.detectChanges();

      expect(select()?.error()).toBe('La rúbrica no existe');
    });

    it('shows the problem of the back with the rubric reference even with no catalog', () => {
      setup({}, null, true);
      fixture.componentRef.setInput('presetError', 'La rúbrica no existe');
      fixture.detectChanges();

      expect(text()).toContain('La rúbrica no existe');
    });
  });
});
