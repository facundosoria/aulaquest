import type { LangCode } from '../../../../core/i18n/i18n.models';

import { gradeLocalAttempt, type LocalKey } from './local-attempt-grading';
import { RoadmapWorld } from './roadmap-world';
import { AttemptResult, StudentContent, StudentQuestion } from './student-attempt.models';
import { PRACTICE_ATTEMPT_ID } from './practice-attempt';

/**
 * The practice quiz: five questions, one of each kind a walkway can show (doors, a bridge,
 * scrolls, a delivery), with their answer key. It is the only quiz that ships to production,
 * so this file must never import the test attempts (the development module): the key of the
 * fake quizzes stays out of the bundle with them.
 *
 * Loaded with `import()` by `practice-attempt.ts`. The key is public, as the quiz is: it
 * only grades the practice, which counts for nothing.
 */

interface PracticeQuestion {
  question: StudentQuestion;
  key: LocalKey;
}

/** Points of each question; five of them make the 100 of the quiz. */
const POINTS = 20;

/** The texts of one language of the practice quiz. */
interface PracticeTexts {
  multipleChoice: { statement: string; options: string[]; correct: string };
  trueFalse: { statement: string };
  missingWord: { statement: string; text: string; options: string[]; correct: string };
  ordering: { statement: string; items: string[]; correct: string[] };
  matching: { statement: string; left: string[]; right: string[]; pairs: Record<string, string> };
}

const TEXTS: Record<LangCode, PracticeTexts> = {
  es: {
    multipleChoice: {
      statement: '¿Qué ganás al aprobar un desafío real?',
      options: ['Vidas extra', 'XP y monedas', 'Nada, solo la nota', 'Ítems de la mochila'],
      correct: 'XP y monedas',
    },
    trueFalse: {
      statement: 'Este cuestionario de práctica cuenta para tu nota de la cursada.',
    },
    missingWord: {
      statement: 'Completá la frase.',
      text: 'Las monedas se gastan en la ___ para comprar ítems.',
      options: ['tienda', 'mochila', 'nota'],
      correct: 'tienda',
    },
    ordering: {
      statement: 'Ordená los pasos para hacer un desafío.',
      items: [
        'Responder las preguntas',
        'Ver la nota',
        'Elegir la vista (clásica o arcade)',
        'Entregar',
      ],
      correct: [
        'Elegir la vista (clásica o arcade)',
        'Responder las preguntas',
        'Entregar',
        'Ver la nota',
      ],
    },
    matching: {
      statement: 'Uní cada sección del juego con lo que muestra.',
      left: ['Tienda', 'Mochila', 'Mi progreso'],
      right: ['Ver tus notas', 'Comprar ítems', 'Ver los ítems que tenés'],
      pairs: {
        Tienda: 'Comprar ítems',
        Mochila: 'Ver los ítems que tenés',
        'Mi progreso': 'Ver tus notas',
      },
    },
  },
  en: {
    multipleChoice: {
      statement: 'What do you earn for passing a real challenge?',
      options: [
        'Extra lives',
        'XP and coins',
        'Nothing, just the grade',
        'Items from the backpack',
      ],
      correct: 'XP and coins',
    },
    trueFalse: {
      statement: 'This practice quiz counts toward your grade for the course.',
    },
    missingWord: {
      statement: 'Complete the sentence.',
      text: 'Coins are spent at the ___ to buy items.',
      options: ['shop', 'backpack', 'grade'],
      correct: 'shop',
    },
    ordering: {
      statement: 'Put the steps of a challenge in order.',
      items: [
        'Answer the questions',
        'See the grade',
        'Choose the view (classic or arcade)',
        'Submit',
      ],
      correct: [
        'Choose the view (classic or arcade)',
        'Answer the questions',
        'Submit',
        'See the grade',
      ],
    },
    matching: {
      statement: 'Match each section of the game with what it shows.',
      left: ['Shop', 'Backpack', 'My progress'],
      right: ['See your grades', 'Buy items', 'See the items you have'],
      pairs: {
        Shop: 'Buy items',
        Backpack: 'See the items you have',
        'My progress': 'See your grades',
      },
    },
  },
  pt: {
    multipleChoice: {
      statement: 'O que você ganha ao passar em um desafio real?',
      options: ['Vidas extras', 'XP e moedas', 'Nada, só a nota', 'Itens da mochila'],
      correct: 'XP e moedas',
    },
    trueFalse: {
      statement: 'Este questionário de prática conta para a sua nota da disciplina.',
    },
    missingWord: {
      statement: 'Complete a frase.',
      text: 'As moedas são gastas na ___ para comprar itens.',
      options: ['loja', 'mochila', 'nota'],
      correct: 'loja',
    },
    ordering: {
      statement: 'Ordene os passos de um desafio.',
      items: [
        'Responder as perguntas',
        'Ver a nota',
        'Escolher a visualização (clássica ou arcade)',
        'Entregar',
      ],
      correct: [
        'Escolher a visualização (clássica ou arcade)',
        'Responder as perguntas',
        'Entregar',
        'Ver a nota',
      ],
    },
    matching: {
      statement: 'Relacione cada seção do jogo com o que ela mostra.',
      left: ['Loja', 'Mochila', 'Meu progresso'],
      right: ['Ver suas notas', 'Comprar itens', 'Ver os itens que você tem'],
      pairs: {
        Loja: 'Comprar itens',
        Mochila: 'Ver os itens que você tem',
        'Meu progresso': 'Ver suas notas',
      },
    },
  },
};

/**
 * The questions of the practice quiz in one language, with their keys.
 * @param lang the language of the texts
 * @returns the five questions, in order
 */
const questionsOf = (lang: LangCode): PracticeQuestion[] => {
  const t = TEXTS[lang];
  return [
    {
      question: {
        itemVersionId: 9001,
        statement: t.multipleChoice.statement,
        type: 'MULTIPLE_CHOICE',
        payload: { options: t.multipleChoice.options },
        points: POINTS,
      },
      key: { kind: 'single', index: t.multipleChoice.options.indexOf(t.multipleChoice.correct) },
    },
    {
      question: {
        itemVersionId: 9002,
        statement: t.trueFalse.statement,
        type: 'TRUE_FALSE',
        payload: {},
        points: POINTS,
      },
      key: { kind: 'value', value: false },
    },
    {
      question: {
        itemVersionId: 9003,
        statement: t.missingWord.statement,
        type: 'MISSING_WORD',
        payload: {
          text: t.missingWord.text,
          gaps: [{ options: t.missingWord.options }],
        },
        points: POINTS,
      },
      key: { kind: 'gaps', indexes: [t.missingWord.options.indexOf(t.missingWord.correct)] },
    },
    {
      question: {
        itemVersionId: 9004,
        statement: t.ordering.statement,
        type: 'ORDERING',
        payload: { items: t.ordering.items },
        points: POINTS,
      },
      key: { kind: 'order', order: t.ordering.correct },
    },
    {
      question: {
        itemVersionId: 9005,
        statement: t.matching.statement,
        type: 'MATCHING',
        payload: { left: t.matching.left, right: t.matching.right },
        points: POINTS,
      },
      key: { kind: 'pairs', pairs: t.matching.pairs },
    },
  ];
};

/**
 * The practice quiz as the backend would send it: without the key, and with no time limit.
 * @param lang the language of the texts
 * @param now  when it opens
 * @returns the content to solve, with no draft
 */
export const practiceContent = (lang: LangCode, now: Date = new Date()): StudentContent => {
  return {
    contentId: 'practice-content',
    questions: questionsOf(lang).map(({ question }) => question),
    draft: null,
    presentationMode: 'CLASSIC',
    closesAt: null,
    serverTime: now.toISOString(),
  };
};

/**
 * The world of the practice quiz, which gives the arcade its scene.
 * @returns the meadow
 */
export const practiceWorld = (): RoadmapWorld => 'MEADOW';

/**
 * The open state of the practice quiz, before submitting.
 * @returns an open attempt without a grade
 */
export const practiceOpenResult = (): AttemptResult => ({
  attemptId: PRACTICE_ATTEMPT_ID,
  status: 'OPEN',
  submitted: false,
  grade: null,
  correction: 'IMMEDIATE',
  submittedAt: null,
  items: [],
  manuallyAdjusted: false,
});

/**
 * Grades the practice quiz in the language of its texts (the key follows the texts).
 * @param lang    the language the student answered in
 * @param answers the student's answers, by question version
 * @param now     when it was submitted
 * @returns the graded attempt, with the grade over 100
 */
export const gradePracticeAttempt = (
  lang: LangCode,
  answers: Readonly<Record<number, unknown>>,
  now: Date = new Date(),
): AttemptResult => gradeLocalAttempt(PRACTICE_ATTEMPT_ID, questionsOf(lang), answers, now);
