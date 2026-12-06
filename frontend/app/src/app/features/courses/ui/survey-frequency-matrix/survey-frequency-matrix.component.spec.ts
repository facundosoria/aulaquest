import { ComponentFixture, TestBed } from '@angular/core/testing';
import { expect } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AnswerSubmission, FormQuestion } from '../../data-access/survey.models';
import {
  FREQUENCY_OPTIONS,
  SurveyFrequencyMatrixComponent,
} from './survey-frequency-matrix.component';

function question(id: string, text: string, required = true): FormQuestion {
  return {
    questionId: id,
    questionText: text,
    questionType: 'SCALE_FREQUENCY',
    required,
    orderIndex: 0,
    availableOptions: FREQUENCY_OPTIONS.map(option => option.code),
  };
}

const QUESTIONS = [
  question('q1', 'Repaso los apuntes después de clase'),
  question('q2', 'Uso el material del aula virtual', false),
];

describe('SurveyFrequencyMatrixComponent', () => {
  let fixture: ComponentFixture<SurveyFrequencyMatrixComponent>;
  let component: SurveyFrequencyMatrixComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [SurveyFrequencyMatrixComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(SurveyFrequencyMatrixComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('questions', QUESTIONS);
  });

  it('offers the six frequencies, from always to no answer', () => {
    expect(component.options.map(option => option.code)).toEqual([
      'SIEMPRE',
      'MUCHAS_VECES',
      'A_VECES',
      'CASI_NUNCA',
      'NUNCA',
      'NO_CONTESTA',
    ]);
  });

  it('builds a prompt column and one column per frequency, translated', () => {
    const columns = component.columns();

    expect(columns).toHaveLength(7);
    expect(columns[0]).toEqual(
      expect.objectContaining({ key: 'prompt', header: 'Criterio', align: 'left' }),
    );
    expect(columns[1]).toEqual(
      expect.objectContaining({ key: 'SIEMPRE', header: 'Siempre', align: 'center' }),
    );
    expect(columns[5].header).toBe('Nunca');
  });

  it('uses the prompt column label it is given', () => {
    fixture.componentRef.setInput('promptColumnLabel', 'Hábito');

    expect(component.columns()[0].header).toBe('Hábito');
  });

  it('numbers each question in its row and keeps whether it is required', () => {
    const rows = component.tableRows();

    expect(rows).toHaveLength(2);
    expect(rows[0]).toEqual(
      expect.objectContaining({
        questionId: 'q1',
        prompt: '1. Repaso los apuntes después de clase',
        required: true,
      }),
    );
    expect(rows[1]).toEqual(
      expect.objectContaining({ questionId: 'q2', prompt: '2. Uso el material del aula virtual' }),
    );
    expect(rows[1]['required']).toBe(false);
  });

  it('has no rows without questions', () => {
    fixture.componentRef.setInput('questions', []);

    expect(component.tableRows()).toEqual([]);
  });

  it('knows which frequency each question got', () => {
    fixture.componentRef.setInput('answers', {
      q1: { questionId: 'q1', selectedOption: 'A_VECES' },
    });

    expect(component.isSelected('q1', 'A_VECES')).toBe(true);
    expect(component.isSelected('q1', 'NUNCA')).toBe(false);
    expect(component.isSelected('q2', 'A_VECES')).toBe(false);
  });

  it('counts a question as answered only with a chosen option', () => {
    fixture.componentRef.setInput('answers', {
      q1: { questionId: 'q1', selectedOption: 'SIEMPRE' },
      q2: { questionId: 'q2', selectedOption: null },
    });

    expect(component.isQuestionAnswered('q1')).toBe(true);
    expect(component.isQuestionAnswered('q2')).toBe(false);
    expect(component.isQuestionAnswered('missing')).toBe(false);
  });

  it('answers a question with the frequency picked', () => {
    const answers: AnswerSubmission[] = [];
    component.answerSelected.subscribe(answer => answers.push(answer));

    component.selectOption('q2', 'CASI_NUNCA');

    expect(answers).toEqual([{ questionId: 'q2', selectedOption: 'CASI_NUNCA' }]);
  });

  it('renders the matrix with its caption', () => {
    fixture.componentRef.setInput('title', 'Hábitos de estudio');
    fixture.detectChanges();

    const region = (fixture.nativeElement as HTMLElement).querySelector('.matrix-wrapper');
    expect(region?.getAttribute('aria-label')).toBe('Hábitos de estudio');
  });

  it('falls back to the default label without a title', () => {
    fixture.detectChanges();

    const region = (fixture.nativeElement as HTMLElement).querySelector('.matrix-wrapper');
    expect(region?.getAttribute('aria-label')).toBe('Matriz de frecuencia');
  });
});
