import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { RoscoGeneratedQuestion } from '../../data-access/rosco.models';
import {
  ROSCO_ALPHABET,
  RoscoCreatorComponent,
  RoscoLetterDraft,
  buildInitialRoscoDrafts,
  buildRoscoQuestionsFromDrafts,
} from './rosco-creator.component';

describe('RoscoCreatorComponent helpers (HU75)', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  it('updates the parent draft from the extracted wheel and keeps each letter while switching', () => {
    const fixture = TestBed.createComponent(RoscoCreatorComponent);
    fixture.componentRef.setInput('initialQuestions', []);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    const component = fixture.componentInstance;
    const element = fixture.nativeElement as HTMLElement;
    const letterButton = (letter: string): HTMLButtonElement =>
      element.querySelector<HTMLButtonElement>(`.wheel-node-btn[aria-label^="Letra ${letter}"]`)!;

    letterButton('B').click();
    fixture.detectChanges();
    expect(component.selectedLetter()).toBe('B');
    component.updateStatement('Draft for B');
    component.updateAnswersText('Bucle');

    letterButton('C').click();
    fixture.detectChanges();
    component.updateStatement('Draft for C');
    component.updateAnswersText('Compilar');
    letterButton('B').click();
    fixture.detectChanges();

    expect(component.currentDraft().statement).toBe('Draft for B');
    expect(component.currentDraft().answersText).toBe('Bucle');
    expect(component.drafts()['C'].statement).toBe('Draft for C');
  });

  it('PR475: keeps typing and selection when the parent recreates initial questions', () => {
    const fixture = TestBed.createComponent(RoscoCreatorComponent);
    const questions: RoscoGeneratedQuestion[] = [
      { letter: 'B', mode: 'STARTS_WITH', statement: 'A loop', answers: ['Bucle'] },
    ];
    fixture.componentRef.setInput('initialQuestions', questions);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    const component = fixture.componentInstance;
    component.selectLetter('B');
    component.updateStatement('My unsaved clue');
    fixture.componentRef.setInput('initialQuestions', [...questions]);
    fixture.detectChanges();
    expect(component.drafts()['B'].statement).toBe('My unsaved clue');
    expect(component.selectedLetter()).toBe('B');
    component.open.set(false);
    fixture.detectChanges();
    expect(component.drafts()['B'].statement).toBe('My unsaved clue');
    component.open.set(true);
    fixture.detectChanges();
    expect(component.drafts()['B'].statement).toBe('My unsaved clue');
  });

  it('builds 27 initial drafts for each alphabet letter', () => {
    const drafts = buildInitialRoscoDrafts(ROSCO_ALPHABET);
    expect(Object.keys(drafts).length).toBe(27);
    expect(drafts['A'].letter).toBe('A');
    expect(drafts['A'].enabled).toBe(true);
    expect(drafts['A'].mode).toBe('STARTS_WITH');
    expect(drafts['A'].statement).toBe('');
    expect(drafts['A'].answersText).toBe('');
    expect(drafts['Z'].letter).toBe('Z');
    expect(drafts['Z'].enabled).toBe(true);
  });

  it('transforms and filters valid drafts into questions with comma-separated synonyms and time limit', () => {
    const drafts: Record<string, RoscoLetterDraft> = buildInitialRoscoDrafts(['A', 'B', 'C']);
    drafts['A'] = {
      letter: 'A',
      enabled: true,
      mode: 'STARTS_WITH',
      statement: 'Estructura de datos lineal',
      answersText: 'Arreglo, Vector, Array',
    };
    drafts['B'] = {
      letter: 'B',
      enabled: true,
      mode: 'STARTS_WITH',
      statement: 'Estructura repetitiva',
      answersText: 'Bucle, Loop',
    };
    // Letter C is empty: should be omitted.

    const questions = buildRoscoQuestionsFromDrafts(drafts, ['A', 'B', 'C'], 180);
    expect(questions.length).toBe(2);

    expect(questions[0].letter).toBe('A');
    expect(questions[0].statement).toBe('Estructura de datos lineal');
    expect(questions[0].answers).toEqual(['Arreglo', 'Vector', 'Array']);
    expect(questions[0].timeLimitSeconds).toBe(180);

    expect(questions[1].letter).toBe('B');
    expect(questions[1].statement).toBe('Estructura repetitiva');
    expect(questions[1].answers).toEqual(['Bucle', 'Loop']);
    expect(questions[1].timeLimitSeconds).toBe(180);
  });

  it('excludes letters marked as enabled: false even if content is filled', () => {
    const drafts: Record<string, RoscoLetterDraft> = buildInitialRoscoDrafts(['A', 'B']);
    drafts['A'] = {
      letter: 'A',
      enabled: true,
      mode: 'STARTS_WITH',
      statement: 'Letra A activa',
      answersText: 'Algoritmo',
    };
    drafts['B'] = {
      letter: 'B',
      enabled: false,
      mode: 'STARTS_WITH',
      statement: 'Letra B desactivada por el docente',
      answersText: 'Bucle',
    };

    const questions = buildRoscoQuestionsFromDrafts(drafts, ['A', 'B']);
    expect(questions.length).toBe(1);
    expect(questions[0].letter).toBe('A');
  });

  it('preserves CONTAINS condition mode in generated questions', () => {
    const drafts: Record<string, RoscoLetterDraft> = buildInitialRoscoDrafts(['E']);
    drafts['E'] = {
      letter: 'E',
      enabled: true,
      mode: 'CONTAINS',
      statement: 'Contiene la E: Ocultamiento de estado',
      answersText: 'Encapsulamiento',
    };

    const questions = buildRoscoQuestionsFromDrafts(drafts, ['E']);
    expect(questions.length).toBe(1);
    expect(questions[0].mode).toBe('CONTAINS');
    expect(questions[0].letter).toBe('E');
    expect(questions[0].answers).toEqual(['Encapsulamiento']);
  });

  it('ignores empty questions or questions without valid answers', () => {
    const drafts: Record<string, RoscoLetterDraft> = buildInitialRoscoDrafts(['A', 'B']);
    drafts['A'] = {
      letter: 'A',
      enabled: true,
      mode: 'STARTS_WITH',
      statement: 'Consigna sin respuesta',
      answersText: '   ,  ',
    };
    drafts['B'] = {
      letter: 'B',
      enabled: true,
      mode: 'STARTS_WITH',
      statement: '   ',
      answersText: 'Respuesta sin consigna',
    };

    const questions = buildRoscoQuestionsFromDrafts(drafts, ['A', 'B']);
    expect(questions.length).toBe(0);
  });

  describe('initialQuestions preloading (HU75)', () => {
    it('preloads letters, prompts, and target words when initialized with initialQuestions', () => {
      const fixture: ComponentFixture<RoscoCreatorComponent> =
        TestBed.createComponent(RoscoCreatorComponent);
      const initialQuestions: readonly RoscoGeneratedQuestion[] = [
        {
          letter: 'B',
          mode: 'STARTS_WITH',
          statement: 'Estructura iterativa',
          answers: ['Bucle', 'Loop'],
          timeLimitSeconds: 180,
        },
        {
          letter: 'E',
          mode: 'CONTAINS',
          statement: 'Contiene la E: Ocultamiento',
          answers: ['Encapsulamiento'],
          timeLimitSeconds: 180,
        },
      ];

      fixture.componentRef.setInput('initialQuestions', initialQuestions);
      fixture.componentRef.setInput('open', true);
      fixture.detectChanges();

      const component = fixture.componentInstance;
      const drafts = component.drafts();

      expect(drafts['B'].enabled).toBe(true);
      expect(drafts['B'].mode).toBe('STARTS_WITH');
      expect(drafts['B'].statement).toBe('Estructura iterativa');
      expect(drafts['B'].answersText).toBe('Bucle, Loop');

      expect(drafts['E'].enabled).toBe(true);
      expect(drafts['E'].mode).toBe('CONTAINS');
      expect(drafts['E'].statement).toBe('Contiene la E: Ocultamiento');
      expect(drafts['E'].answersText).toBe('Encapsulamiento');

      expect(drafts['A'].enabled).toBe(false);
      expect(drafts['A'].statement).toBe('');
      expect(drafts['A'].answersText).toBe('');
      expect(drafts['Z'].enabled).toBe(false);

      expect(component.selectedLetter()).toBe('B');
      expect(component.timeLimitSeconds()).toBe(180);
    });

    it('resets to default 27 blank enabled letters when opened without initial questions', () => {
      const fixture: ComponentFixture<RoscoCreatorComponent> =
        TestBed.createComponent(RoscoCreatorComponent);
      fixture.componentRef.setInput('initialQuestions', []);
      fixture.componentRef.setInput('open', true);
      fixture.detectChanges();

      const component = fixture.componentInstance;
      const drafts = component.drafts();
      expect(drafts['A'].enabled).toBe(true);
      expect(drafts['A'].statement).toBe('');
      expect(drafts['B'].enabled).toBe(true);
      expect(component.selectedLetter()).toBe('A');
    });
  });

  describe('in a side drawer, with a confirmed "Limpiar todo"', () => {
    const openCreator = (): {
      fixture: ComponentFixture<RoscoCreatorComponent>;
      component: RoscoCreatorComponent;
      element: HTMLElement;
    } => {
      const fixture = TestBed.createComponent(RoscoCreatorComponent);
      fixture.componentRef.setInput('initialQuestions', []);
      fixture.componentRef.setInput('open', true);
      fixture.detectChanges();
      return {
        fixture,
        component: fixture.componentInstance,
        element: fixture.nativeElement as HTMLElement,
      };
    };

    const clickClearAll = (element: HTMLElement): void =>
      Array.from(element.querySelectorAll<HTMLButtonElement>('.toolbar-actions button'))
        .find(button => button.textContent?.includes('Limpiar todo'))!
        .click();

    it('opens as a drawer instead of a modal', () => {
      const { element } = openCreator();

      expect(element.querySelector('generic-drawer')).not.toBeNull();
      expect(element.querySelector('generic-modal')).toBeNull();
    });

    it('clears at once when no letter has content yet', () => {
      const { fixture, component, element } = openCreator();
      component.toggleLetterEnabled('B');

      clickClearAll(element);
      fixture.detectChanges();

      expect(component.clearConfirmOpen()).toBe(false);
      expect(component.drafts()['B'].enabled).toBe(true);
    });

    it('asks before wiping letters with content, and keeps them when cancelled', () => {
      const { fixture, component, element } = openCreator();
      component.updateStatement('A clue for A');
      fixture.detectChanges();

      clickClearAll(element);
      fixture.detectChanges();
      const dialog = element.querySelector<HTMLElement>('[role="alertdialog"]');
      expect(dialog?.textContent).toContain('27');
      Array.from(dialog!.querySelectorAll<HTMLButtonElement>('button'))
        .find(button => button.textContent?.trim() === 'Cancelar')!
        .click();
      fixture.detectChanges();

      expect(element.querySelector('[role="alertdialog"]')).toBeNull();
      expect(component.drafts()['A'].statement).toBe('A clue for A');
    });

    it('wipes every letter once confirmed', () => {
      const { fixture, component, element } = openCreator();
      component.updateStatement('A clue for A');
      fixture.detectChanges();

      clickClearAll(element);
      fixture.detectChanges();
      Array.from(element.querySelectorAll<HTMLButtonElement>('[role="alertdialog"] button'))
        .find(button => button.textContent?.trim() === 'Limpiar todo')!
        .click();
      fixture.detectChanges();

      expect(component.drafts()['A'].statement).toBe('');
      expect(component.open()).toBe(true);
    });
  });
});
