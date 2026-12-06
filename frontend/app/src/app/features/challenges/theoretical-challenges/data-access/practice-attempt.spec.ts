import { afterEach, expect, vi } from 'vitest';

import type { LangCode } from '../../../../core/i18n/i18n.models';
import { stationOf } from '../ui/arcade-walkway/walkway-stations';

import { DEV_GATE, isDevAttempt } from './dev-attempts';
import {
  isPracticeAttempt,
  loadPractice,
  loadedPractice,
  PRACTICE_ATTEMPT_ID,
} from './practice-attempt';
import {
  gradePracticeAttempt,
  practiceContent,
  practiceOpenResult,
  practiceWorld,
} from './practice-attempt.data';

const LANGS: LangCode[] = ['es', 'en', 'pt'];

/** The correct answers of each language: the option of the single choice, the gap, the order and the pairs. */
const CORRECT: Record<
  LangCode,
  {
    single: number;
    gap: number;
    order: string[];
    pairs: Record<string, string>;
  }
> = {
  es: {
    single: 1,
    gap: 0,
    order: [
      'Elegir la vista (clásica o arcade)',
      'Responder las preguntas',
      'Entregar',
      'Ver la nota',
    ],
    pairs: {
      Tienda: 'Comprar ítems',
      Mochila: 'Ver los ítems que tenés',
      'Mi progreso': 'Ver tus notas',
    },
  },
  en: {
    single: 1,
    gap: 0,
    order: [
      'Choose the view (classic or arcade)',
      'Answer the questions',
      'Submit',
      'See the grade',
    ],
    pairs: {
      Shop: 'Buy items',
      Backpack: 'See the items you have',
      'My progress': 'See your grades',
    },
  },
  pt: {
    single: 1,
    gap: 0,
    order: [
      'Escolher a visualização (clássica ou arcade)',
      'Responder as perguntas',
      'Entregar',
      'Ver a nota',
    ],
    pairs: {
      Loja: 'Comprar itens',
      Mochila: 'Ver os itens que você tem',
      'Meu progresso': 'Ver suas notas',
    },
  },
};

/** The student's answers, by question version, in the shape each question answers with. */
const answersFor = (lang: LangCode, right: boolean): Record<number, unknown> => {
  const correct = CORRECT[lang];
  const pairs = Object.entries(correct.pairs);
  // Every left paired with the next right: a wrong match for each pair.
  const crossed = pairs.map(([left], index) => ({
    left,
    right: pairs[(index + 1) % pairs.length][1],
  }));
  return right
    ? {
        9001: { selectedIndex: correct.single },
        9002: { value: false },
        9003: { selectedIndexes: [correct.gap] },
        9004: { order: correct.order },
        9005: { pairs: pairs.map(([left, right]) => ({ left, right })) },
      }
    : {
        9001: { selectedIndex: 0 },
        9002: { value: true },
        9003: { selectedIndexes: [1] },
        9004: { order: [...correct.order].reverse() },
        9005: { pairs: crossed },
      };
};

describe('practice attempt', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('recognises only the exact practice id', () => {
    expect(isPracticeAttempt(PRACTICE_ATTEMPT_ID)).toBe(true);
    expect(isPracticeAttempt('practica')).toBe(true);
    expect(isPracticeAttempt('dev')).toBe(false);
    expect(isPracticeAttempt('practica2')).toBe(false);
    expect(isPracticeAttempt('')).toBe(false);
  });

  it('stays open outside of development mode, while the test attempts close', () => {
    vi.spyOn(DEV_GATE, 'isOpen').mockReturnValue(false);
    expect(isPracticeAttempt('practica')).toBe(true);
    expect(isDevAttempt('dev')).toBe(false);
  });

  it('loads the quiz once, with no development gate', async () => {
    vi.spyOn(DEV_GATE, 'isOpen').mockReturnValue(false);
    const first = await loadPractice();
    expect(loadedPractice()).toBe(first);
    expect(await loadPractice()).toBe(first);
    expect(first.practiceContent).toBeTypeOf('function');
  });

  it('keeps its own open state and world', () => {
    expect(practiceWorld()).toBe('MEADOW');
    const open = practiceOpenResult();
    expect(open).toMatchObject({
      attemptId: 'practica',
      status: 'OPEN',
      submitted: false,
      grade: null,
    });
  });

  for (const lang of LANGS)
    describe(`in ${lang}`, () => {
      it('has five questions of the expected kinds, worth 100 in all, that the arcade can walk', () => {
        const content = practiceContent(lang);
        expect(content.questions.map(question => question.type)).toEqual([
          'MULTIPLE_CHOICE',
          'TRUE_FALSE',
          'MISSING_WORD',
          'ORDERING',
          'MATCHING',
        ]);
        expect(content.questions.map(question => question.itemVersionId)).toEqual([
          9001, 9002, 9003, 9004, 9005,
        ]);
        expect(content.questions.reduce((sum, question) => sum + question.points, 0)).toBe(100);
        expect(content.questions.map(question => stationOf(question)?.mechanic)).toEqual([
          'DOORS',
          'DOORS',
          'BRIDGE',
          'SCROLLS',
          'DELIVERY',
        ]);
      });

      it('sends the content without a limit and without the key', () => {
        const now = new Date('2026-11-16T12:00:00.000Z');
        const content = practiceContent(lang, now);
        expect(content).toMatchObject({
          contentId: 'practice-content',
          draft: null,
          presentationMode: 'CLASSIC',
          closesAt: null,
          serverTime: now.toISOString(),
        });
        expect(JSON.stringify(content)).not.toMatch(/"kind"|"key"/);
      });

      it('grades a right quiz 100 and a wrong one 0', () => {
        const now = new Date('2026-11-16T12:00:00.000Z');
        const right = gradePracticeAttempt(lang, answersFor(lang, true), now);
        expect(right).toMatchObject({
          attemptId: 'practica',
          status: 'GRADED',
          submitted: true,
          grade: 100,
          correction: 'IMMEDIATE',
          submittedAt: now.toISOString(),
        });
        expect(right.items.map(item => item.pointsObtained)).toEqual([20, 20, 20, 20, 20]);

        const wrong = gradePracticeAttempt(lang, answersFor(lang, false), now);
        expect(wrong.status).toBe('GRADED');
        expect(wrong.grade).toBe(0);
        expect(wrong.items.map(item => item.pointsObtained)).toEqual([0, 0, 0, 0, 0]);
      });

      it('reports no answers when nothing was answered', () => {
        const result = gradePracticeAttempt(lang, {});
        expect(result.status).toBe('NO_ANSWERS');
        expect(result.grade).toBeNull();
        expect(result.items).toEqual([]);
      });
    });
});
