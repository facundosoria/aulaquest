import { describe, expect, it } from 'vitest';

import { TYPE_PERCENT_FIELD, type GenerationMaterialDocument } from './question-generator.models';
import { totalQuestionsOf } from './question-generator.rules';
import {
  AUTO_QUIZ_MAX_QUESTIONS,
  AUTO_QUIZ_MIN_QUESTIONS,
  AUTO_QUIZ_TYPES,
  buildAutoQuizForm,
} from './auto-quiz-preset';

const material = (
  id: string,
  pageCount: number,
  name = `${id}.pdf`,
): GenerationMaterialDocument => ({ id, name, pageCount });

/** Deterministic source: a small Park-Miller generator, so a test can repeat the same draw. */
const seeded = (seed: number): (() => number) => {
  let value = seed;
  return () => {
    value = (value * 16807) % 2147483647;
    return value / 2147483647;
  };
};

describe('buildAutoQuizForm', () => {
  it('uses only the documents of the section when they match the material', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 10), material('doc-2', 10)],
      suggestedIds: ['doc-2'],
      random: seeded(7),
    });

    expect(form.documents).toEqual([{ documentId: 'doc-2', pageFrom: null, pageTo: null }]);
  });

  it('matches the suggested contents by title when the ids differ', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 10, 'Unidad 1'), material('doc-2', 10, 'Unidad 2')],
      suggestedNames: ['unidad 2'],
      random: seeded(11),
    });

    expect(form.documents).toEqual([{ documentId: 'doc-2', pageFrom: null, pageTo: null }]);
  });

  it('falls back to every document when no suggestion matches and the request is not scoped', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 10), material('doc-2', 10)],
      suggestedIds: ['missing'],
      random: seeded(3),
    });

    expect(form.documents.length).toBeGreaterThan(0);
    expect(form.documents.every(document => document.documentId.startsWith('doc-'))).toBe(true);
  });

  it('never uses material outside the section when the request is scoped', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 10), material('doc-2', 10)],
      suggestedIds: ['missing'],
      sectionScoped: true,
      random: seeded(5),
    });

    expect(form.documents).toEqual([]);
  });

  it('leaves a scoped request without material when the section has no contents', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 10)],
      sectionScoped: true,
      random: seeded(9),
    });

    expect(form.documents).toEqual([]);
  });

  it('asks between the recovery bounds when the material has enough pages', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 50)],
      random: seeded(13),
    });

    expect(totalQuestionsOf(form)).toBeGreaterThanOrEqual(AUTO_QUIZ_MIN_QUESTIONS);
    expect(totalQuestionsOf(form)).toBeLessThanOrEqual(AUTO_QUIZ_MAX_QUESTIONS);
  });

  it('caps the questions to the pages the material can cover', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 3)],
      random: seeded(17),
    });

    expect(totalQuestionsOf(form)).toBe(3);
  });

  it('keeps the recovery range for a video that reports one page', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 1, 'Video https://youtu.be/Kp4Mvapo5kc')],
      random: seeded(19),
    });

    expect(totalQuestionsOf(form)).toBeGreaterThanOrEqual(AUTO_QUIZ_MIN_QUESTIONS);
    expect(totalQuestionsOf(form)).toBeLessThanOrEqual(AUTO_QUIZ_MAX_QUESTIONS);
  });

  it('keeps the recovery range for an HTML page that reports one page', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 1, 'apunte.html')],
      random: seeded(21),
    });

    expect(totalQuestionsOf(form)).toBeGreaterThanOrEqual(AUTO_QUIZ_MIN_QUESTIONS);
    expect(totalQuestionsOf(form)).toBeLessThanOrEqual(AUTO_QUIZ_MAX_QUESTIONS);
  });

  it('asks only auto-gradable types, each one with a drawn difficulty', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 20)],
      random: seeded(23),
    });
    const asked = AUTO_QUIZ_TYPES.filter(type => form.typeCount[TYPE_PERCENT_FIELD[type]] > 0);

    expect(asked.length).toBeGreaterThan(0);
    expect(Object.keys(form.typePlans).sort()).toEqual([...asked].sort());
    for (const type of asked) {
      expect(form.typePlans[type]?.mode).toBe('RANDOM');
    }
    expect(form.typeCount.openAnswer).toBe(0);
    expect(form.typeCount.matching).toBe(0);
    expect(form.typeCount.ordering).toBe(0);
    expect(form.typeCount.missingWord).toBe(0);
    expect(form.typeCount.numeric).toBe(0);
    expect(form.typeCount.cloze).toBe(0);
  });

  it('takes the focus and the instructions from the generated challenge', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 20)],
      context: {
        title: 'Recuperación: Unidad 1',
        description: 'Desafío de recuperación de la sección «Unidad 1».',
        difficulty: 'ADVANCED',
      },
      random: seeded(29),
    });

    expect(form.focusTopic).toContain('Recuperación');
    expect(form.instructions).toContain('Unidad 1');
    // The challenge level never forces every question into one difficulty.
    for (const type of AUTO_QUIZ_TYPES) {
      expect(form.typePlans[type]?.mode).toBe('RANDOM');
    }
  });

  it('honours a forced total for the insufficient-material retry', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 20)],
      totalQuestions: 3,
      random: seeded(31),
    });

    expect(totalQuestionsOf(form)).toBe(3);
  });

  it('adds documents until their pages can hold the asked questions', () => {
    const form = buildAutoQuizForm({
      material: [material('doc-1', 2), material('doc-2', 4)],
      totalQuestions: 6,
      random: seeded(37),
    });

    expect(form.documents).toHaveLength(2);
    expect(totalQuestionsOf(form)).toBe(6);
  });
});
