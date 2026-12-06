import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import {
  AiQuizError,
  aiQuizErrorView,
  uniqueByVersion,
  withChallengeContext,
} from './ai-quiz.rules';
import {
  DEFAULT_GENERATION_FORM,
  FOCUS_TOPIC_MAX_LENGTH,
  GenerationFormValue,
  INSTRUCTIONS_MAX_LENGTH,
  drawnPlan,
  withDrawnPlans,
} from './question-generator.rules';
import { TheoryItem } from './theory-bank.models';

const item = (itemVersionId: number): TheoryItem =>
  ({ itemId: itemVersionId, itemVersionId, statement: 'x' }) as TheoryItem;

describe('AI quiz rules', () => {
  describe('uniqueByVersion', () => {
    it('keeps the first of each bank version, in order (a quiz does not take the same question twice)', () => {
      expect(
        uniqueByVersion([item(3), item(1), item(3), item(2), item(1)]).map(i => i.itemVersionId),
      ).toEqual([3, 1, 2]);
    });
  });

  describe('aiQuizErrorView', () => {
    it('explains a failed generation with the message of its failure code', () => {
      const view = aiQuizErrorView(new AiQuizError('generation', 'req-1', 'INSUFFICIENT_MATERIAL'));
      expect(view.message).toBe('theoretical.generator.failure.insufficient');
      expect(view.reviewRequestId).toBeUndefined();
    });

    it('sends the professor to the draft when nothing could be approved or imported', () => {
      expect(aiQuizErrorView(new AiQuizError('nothing', 'req-1'))).toMatchObject({
        message: 'theoretical.aiQuiz.errors.nothing',
        reviewRequestId: 'req-1',
      });
      expect(aiQuizErrorView(new AiQuizError('importAll', 'req-1'))).toMatchObject({
        message: 'theoretical.aiQuiz.errors.importAll',
        reviewRequestId: 'req-1',
      });
    });

    it('keeps the draft reachable when the review or the approval failed', () => {
      const failure = new HttpErrorResponse({ status: 503 });
      const view = aiQuizErrorView(new AiQuizError('approval', 'req-1', undefined, failure));
      expect(view.reviewRequestId).toBe('req-1');
      expect(view.message).not.toBe('');
    });

    it('describes a plain HTTP error that did not come from a step', () => {
      const view = aiQuizErrorView(new HttpErrorResponse({ status: 0 }));
      expect(view.message).not.toBe('');
      expect(view.reviewRequestId).toBeUndefined();
    });
  });
  describe('withChallengeContext', () => {
    const form = (): GenerationFormValue => withDrawnPlans(DEFAULT_GENERATION_FORM, () => 0.5);

    it('starts the request from the challenge: its title is the focus and its description the instructions', () => {
      const value = withChallengeContext(form(), {
        title: '  Normalización  ',
        description: 'Formas normales de 1FN a 3FN.',
      });
      expect(value.focusTopic).toBe('Normalización');
      expect(value.instructions).toBe('Formas normales de 1FN a 3FN.');
    });

    it('never overwrites what the professor already wrote', () => {
      const value = withChallengeContext(
        { ...form(), focusTopic: 'Claves foráneas', instructions: 'Sin código.' },
        { title: 'Normalización', description: 'Formas normales.' },
      );
      expect(value.focusTopic).toBe('Claves foráneas');
      expect(value.instructions).toBe('Sin código.');
    });

    it('cuts the title and the description to what llm-service accepts', () => {
      const value = withChallengeContext(form(), {
        title: 't'.repeat(FOCUS_TOPIC_MAX_LENGTH + 20),
        description: 'd'.repeat(INSTRUCTIONS_MAX_LENGTH + 20),
      });
      expect(value.focusTopic).toHaveLength(FOCUS_TOPIC_MAX_LENGTH);
      expect(value.instructions).toHaveLength(INSTRUCTIONS_MAX_LENGTH);
    });

    it('asks a basic challenge for easy questions and an advanced one for hard ones, in every type it asks for', () => {
      const basic = withChallengeContext(form(), { difficulty: 'BASIC' });
      const advanced = withChallengeContext(form(), { difficulty: 'ADVANCED' });
      expect(Object.values(basic.typePlans).map(plan => plan?.mode)).toEqual([
        'EASY',
        'EASY',
        'EASY',
        'EASY',
      ]);
      expect(Object.values(advanced.typePlans).every(plan => plan?.mode === 'HARD')).toBe(true);
      // The types the request leaves out stay without a plan.
      expect(basic.typePlans.MATCHING).toBeUndefined();
    });

    it('keeps the random mix for a medium challenge, which asks for variety', () => {
      const start = form();
      expect(withChallengeContext(start, { difficulty: 'MEDIUM' }).typePlans).toEqual(
        start.typePlans,
      );
    });

    it('changes nothing without a context, or with a blank one', () => {
      const start = { ...form(), typePlans: { TRUE_FALSE: drawnPlan(() => 0.1) } };
      expect(withChallengeContext(start, {})).toEqual(start);
      expect(withChallengeContext(start, { title: '   ', description: null })).toEqual(start);
    });
  });
});
