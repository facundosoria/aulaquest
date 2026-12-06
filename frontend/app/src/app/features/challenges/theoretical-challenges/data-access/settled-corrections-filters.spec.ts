import { describe, expect, it } from 'vitest';
import {
  correctionResult,
  filterSettledCorrections,
  readSettledCorrectionFilters,
  settledQuestionChoices,
} from './settled-corrections-filters';
import { SettledCorrectionAnswer } from './settled-corrections.models';

const answer = (overrides: Partial<SettledCorrectionAnswer> = {}): SettledCorrectionAnswer => ({
  correctionId: 'z',
  contentId: 'content',
  questionId: 7,
  questionType: 'OPEN_ANSWER',
  statement: 'Explique herencia',
  instructions: null,
  rubric: null,
  points: 25,
  gradeScale: 100,
  answer: 'Reutilización',
  currentScore: 25,
  gradedBy: 'AI',
  suggestion: null,
  ...overrides,
});

describe('Filtros de respuestas asentadas', () => {
  it('compara centésimos sin depender de la escala visible ni de residuos binarios', () => {
    expect(correctionResult(answer({ points: 0.3, currentScore: 0.1 + 0.2 }))).toBe('correct');
    expect(correctionResult(answer({ currentScore: 0.00000001 }))).toBe('failed');
    expect(correctionResult(answer({ currentScore: 24.99, gradeScale: 10 }))).toBe('partial');
    expect(correctionResult(answer({ currentScore: 0.01 }))).toBe('partial');
    expect(correctionResult(answer({ points: 0, currentScore: 0 }))).toBe('correct');
  });

  it('combina los tres filtros sin ordenar, agrupar ni mutar las respuestas', () => {
    const items = [
      answer(),
      answer({ correctionId: 'a', questionId: 8 }),
      answer({ correctionId: 'x', gradedBy: 'TEACHER' }),
      answer({ correctionId: 'b' }),
      answer({ correctionId: 'c', currentScore: 0 }),
    ];
    const filters = { question: '7', result: 'correct', graded_by: 'AI' };
    const parsed = readSettledCorrectionFilters(filters, items);
    expect(filterSettledCorrections(items, parsed).map(item => item.correctionId)).toEqual([
      'z',
      'b',
    ]);
    expect(items.map(item => item.correctionId)).toEqual(['z', 'a', 'x', 'b', 'c']);
    expect(filterSettledCorrections(items, readSettledCorrectionFilters({}, items))).toEqual(items);
  });

  it('ignora valores inválidos y preguntas que no están en el cuestionario', () => {
    for (const question of ['-1', '7.1', '7x', '1e1', '0', '999', '9007199254740993']) {
      expect(
        readSettledCorrectionFilters({ question, result: 'other', graded_by: 'ADMIN' }, [answer()]),
      ).toEqual({ question: '', result: '', gradedBy: '' });
    }
    expect(
      readSettledCorrectionFilters({ question: '7', result: 'failed', graded_by: 'AUTO' }, [
        answer(),
      ]),
    ).toEqual({ question: '7', result: 'failed', gradedBy: 'AUTO' });
  });

  it('deduplica preguntas por identidad y cuenta todas sus respuestas en orden de aparición', () => {
    const items = [
      answer({ questionNumber: 4 }),
      answer({ correctionId: 'a', questionId: 8 }),
      answer(),
    ];
    expect(settledQuestionChoices(items)).toEqual([
      { id: 7, number: 4, statement: 'Explique herencia', count: 2 },
      { id: 8, number: 2, statement: 'Explique herencia', count: 1 },
    ]);
    expect(settledQuestionChoices([])).toEqual([]);
  });
});
