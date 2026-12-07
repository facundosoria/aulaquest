import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { beforeAll, describe, expect, it } from 'vitest';

import {
  aiUnavailableNoticeKeys,
  canAcceptSuggestion,
  isSuspectAnswer,
  suggestionView,
} from './correction-suggestion.rules';
import { formatInScale } from './grade-scale';
import { CorrectionSuggestion, PenaltyScore } from './manual-correction.models';

const suggestion = (overrides: Partial<CorrectionSuggestion> = {}): CorrectionSuggestion => ({
  status: 'SUGGESTED',
  correct: true,
  suggestedPoints: 25,
  reviewReason: 'RUBRIC_MET',
  source: 'LLM_SERVICE',
  suspectAnswer: false,
  coverage: null,
  matchedTerms: null,
  missingTerms: null,
  needsReview: true,
  correctionPath: 'AI',
  aiOutcome: 'APPLIED',
  score: 1,
  justification: 'Explica la diferencia entre pila y cola.',
  ...overrides,
});

const byTerms = (overrides: Partial<CorrectionSuggestion> = {}): CorrectionSuggestion =>
  suggestion({
    reviewReason: 'PARTIAL_COVERAGE',
    correctionPath: 'NO_AI',
    aiOutcome: 'NOT_APPLIED',
    score: null,
    justification: null,
    coverage: 0.5,
    matchedTerms: ['pila'],
    missingTerms: ['cola'],
    ...overrides,
  });

describe('correction suggestion rules (HU123)', () => {
  // The points are written with the es-AR locale data: registered here, not by an earlier spec.
  beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

  describe('suggestionView', () => {
    it('says there is no suggestion for an answer queued before HU91', () => {
      expect(suggestionView(null, 100)).toEqual({ kind: 'none' });
      expect(suggestionView(undefined, 100)).toEqual({ kind: 'none' });
    });

    it('says the suggestion is on its way while Servicio de LLM / Inteligencia Artificial has not answered', () => {
      expect(suggestionView(suggestion({ status: 'REQUESTED' }), 100)).toEqual({
        kind: 'requested',
      });
    });

    it('says the AI could not help when Servicio de LLM / Inteligencia Artificial failed or could not grade it', () => {
      expect(suggestionView(suggestion({ status: 'UNAVAILABLE' }), 100)).toEqual({
        kind: 'unavailable',
        reason: null,
      });
    });

    it('says why the AI could not grade it, when the service says', () => {
      expect(
        suggestionView(
          suggestion({ status: 'UNAVAILABLE', unavailableReason: 'TEACHER_KEY_NO_BALANCE' }),
          100,
        ),
      ).toEqual({ kind: 'unavailable', reason: 'TEACHER_KEY_NO_BALANCE' });
    });

    it('reads a reason it does not know as a technical failure', () => {
      expect(
        suggestionView(suggestion({ status: 'UNAVAILABLE', unavailableReason: 'NEW_REASON' }), 100),
      ).toEqual({ kind: 'unavailable', reason: 'TECHNICAL' });
    });

    describe('when the AI failed (ai_outcome UNAVAILABLE)', () => {
      const aiFailed = (overrides: Partial<CorrectionSuggestion> = {}): CorrectionSuggestion =>
        byTerms({ aiOutcome: 'UNAVAILABLE', correctionPath: 'AI', ...overrides });

      it('falls back to the suggestion by key terms, flagged as a fallback, when it has a verdict', () => {
        expect(suggestionView(aiFailed({ correct: false, suggestedPoints: 10 }), 100)).toEqual({
          kind: 'terms',
          correct: false,
          points: formatInScale(10, 100),
          matchedTerms: ['pila'],
          missingTerms: ['cola'],
          aiFailed: true,
          aiFailedReason: null,
        });
      });

      it('carries why the AI failed into the fallback by key terms', () => {
        const view = suggestionView(aiFailed({ unavailableReason: 'USAGE_CAP' }), 100);
        expect(view).toMatchObject({ kind: 'terms', aiFailed: true, aiFailedReason: 'USAGE_CAP' });
      });

      it('says the AI could not help when the key terms found no support', () => {
        expect(suggestionView(aiFailed({ reviewReason: 'NO_SUPPORT' }), 100)).toEqual({
          kind: 'unavailable',
          reason: null,
        });
      });

      it('says the AI could not help when the reason is unknown or undecided', () => {
        expect(suggestionView(aiFailed({ reviewReason: 'SOMETHING_NEW' }), 100)).toEqual({
          kind: 'unavailable',
          reason: null,
        });
        expect(suggestionView(aiFailed({ reviewReason: 'REVIEW' }), 100)).toEqual({
          kind: 'unavailable',
          reason: null,
        });
      });

      it('says the AI could not help without a verdict or without points', () => {
        expect(suggestionView(aiFailed({ correct: null }), 100)).toEqual({
          kind: 'unavailable',
          reason: null,
        });
        expect(suggestionView(aiFailed({ suggestedPoints: null }), 100)).toEqual({
          kind: 'unavailable',
          reason: null,
        });
      });

      it('does not let the professor accept the fallback with one click', () => {
        expect(canAcceptSuggestion(suggestionView(aiFailed(), 100))).toBe(false);
      });
    });

    it('says there is no material when the question is not from the generator or has no support', () => {
      expect(suggestionView(suggestion({ status: 'NO_ORIGIN' }), 100)).toEqual({
        kind: 'noMaterial',
      });
      expect(suggestionView(byTerms({ reviewReason: 'NO_SUPPORT' }), 100)).toEqual({
        kind: 'noMaterial',
      });
    });

    it('shows the rubric verdict, the points on the scale and the justification when the AI graded it', () => {
      expect(suggestionView(suggestion(), 10)).toEqual({
        kind: 'rubric',
        met: true,
        points: '2,50',
        percent: 25,
        justification: 'Explica la diferencia entre pila y cola.',
        criteria: [],
        penalties: null,
      });
    });

    it('fills the bar over the maximum of the question, not over 100', () => {
      // A 25-point question with 20 suggested is 80 %, not 20 %.
      const view = suggestionView(suggestion({ suggestedPoints: 20 }), 100, 'es-AR', 25);

      expect(view).toMatchObject({ kind: 'rubric', percent: 80 });
      expect(suggestionView(suggestion({ suggestedPoints: 30 }), 100, 'es-AR', 25)).toMatchObject({
        percent: 100,
      });
    });

    describe('penalties', () => {
      const penalty = (overrides: Partial<PenaltyScore> = {}): PenaltyScore => ({
        key: 'sin_codigo',
        name: 'Sin código',
        weight: 30,
        breach: 1,
        deduction: 0.3,
        deductionPoints: 30,
        justification: 'Pega un bloque de código.',
        ...overrides,
      });

      it('shows what the rubric gave, what each penalty took off and the net points of the back', () => {
        const view = suggestionView(
          suggestion({
            suggestedPoints: 40,
            rubricScore: 0.7,
            rubricPoints: 70,
            penaltyScores: [penalty()],
          }),
          10,
        );

        expect(view).toMatchObject({
          kind: 'rubric',
          points: '4,00',
          penalties: {
            rubricPoints: '7,00',
            floored: false,
            rows: [
              {
                key: 'sin_codigo',
                name: 'Sin código',
                weight: '30',
                breach: '100',
                points: '3,00',
                applied: true,
                justification: 'Pega un bloque de código.',
              },
            ],
          },
        });
      });

      it('marks a penalty the answer keeps as taking nothing off, and a partial breach as partial', () => {
        const view = suggestionView(
          suggestion({
            suggestedPoints: 55,
            rubricPoints: 70,
            penaltyScores: [
              penalty({ key: 'a', breach: 0, deduction: 0, deductionPoints: 0 }),
              penalty({ key: 'b', breach: 0.5, deduction: 0.15, deductionPoints: 15 }),
            ],
          }),
          100,
        );

        expect(view).toMatchObject({
          penalties: {
            rows: [
              { key: 'a', applied: false, points: '0,00' },
              { key: 'b', applied: true, breach: '50', points: '15,00' },
            ],
          },
        });
      });

      it("does not recalculate: the final points are the back's even when its rounding differs by a cent", () => {
        const view = suggestionView(
          suggestion({
            suggestedPoints: 33.34,
            rubricPoints: 66.67,
            penaltyScores: [penalty({ deductionPoints: 33.34 })],
          }),
          100,
        );

        expect(view).toMatchObject({
          points: '33,34',
          penalties: { floored: false, closes: false, taken: '33,34' },
        });
      });

      it('writes each criterion and penalty in points and closes the subtraction to the cent', () => {
        const view = suggestionView(
          suggestion({
            correct: false,
            reviewReason: 'RUBRIC_NOT_MET',
            suggestedPoints: 36.67,
            rubricPoints: 56.67,
            criteriaScores: [
              { key: 'a', name: 'Explicar', weight: 33.33, score: 0.7, justification: 'Bien.' },
              { key: 'b', name: 'Ejemplo', weight: 33.33, score: 0, justification: 'No da.' },
              { key: 'c', name: 'Simple', weight: 33.34, score: 1, justification: 'Sí.' },
            ],
            penaltyScores: [
              penalty({ key: 'x', weight: 10, deduction: 0.1, deductionPoints: 10 }),
              penalty({ key: 'y', weight: 10, deduction: 0.1, deductionPoints: 10 }),
            ],
          }),
          100,
          'es-AR',
          100,
        );

        expect(view).toMatchObject({
          points: '36,67',
          criteria: [
            { points: '23,33', max: '33,33' },
            { points: '0,00', max: '33,33' },
            { points: '33,34', max: '33,34' },
          ],
          penalties: {
            rubricPoints: '56,67',
            taken: '20,00',
            closes: true,
            rows: [
              { points: '10,00', max: '10,00' },
              { points: '10,00', max: '10,00' },
            ],
          },
        });
      });

      it('keeps the subtotal for a rubric of one text, without a breakdown by criterion', () => {
        const view = suggestionView(
          suggestion({ suggestedPoints: 40, rubricPoints: 70, penaltyScores: [penalty()] }),
          10,
          'es-AR',
          100,
        );

        expect(view).toMatchObject({
          criteria: [],
          penalties: { rubricPoints: '7,00', taken: '3,00', closes: true, rows: [{ max: '3,00' }] },
        });
      });

      it('leaves the points of each row out when the question points are not known', () => {
        const view = suggestionView(
          suggestion({ suggestedPoints: 40, rubricPoints: 70, penaltyScores: [penalty()] }),
          100,
        );

        expect(view).toMatchObject({ penalties: { rows: [{ max: null, weight: '30' }] } });
      });

      it('says the points stopped at 0 when the penalties take off more than the rubric gave', () => {
        const view = suggestionView(
          suggestion({
            correct: false,
            reviewReason: 'RUBRIC_NOT_MET',
            suggestedPoints: 0,
            rubricPoints: 20,
            penaltyScores: [penalty({ deductionPoints: 30 })],
          }),
          100,
        );

        // 20 − 30 is not 0: the line shows only the final points, with the note.
        expect(view).toMatchObject({ points: '0,00', penalties: { floored: true, closes: false } });
      });

      it('does not say it stopped at 0 when the penalties take off exactly what the rubric gave', () => {
        const view = suggestionView(
          suggestion({
            suggestedPoints: 0,
            rubricPoints: 30,
            penaltyScores: [penalty()],
          }),
          100,
        );

        expect(view).toMatchObject({ penalties: { floored: false } });
      });

      it('shows no penalties when the question has none, null or absent', () => {
        expect(suggestionView(suggestion({ penaltyScores: null }), 100)).toMatchObject({
          penalties: null,
        });
        expect(suggestionView(suggestion({ penaltyScores: [] }), 100)).toMatchObject({
          penalties: null,
        });
      });

      it('never shows residual penalties next to a suggestion by terms', () => {
        const view = suggestionView(byTerms({ penaltyScores: [penalty()] }), 100);

        expect(view).not.toHaveProperty('penalties');
      });
    });

    describe('breakdown by criterion (D24 T-R3)', () => {
      const breakdown = [
        { key: 'concepto', name: 'Concepto', weight: 60, score: 1, justification: 'Lo define.' },
        { key: 'ejemplo', name: 'Ejemplo', weight: 40, score: 0, justification: 'No da uno.' },
      ];

      it('passes each criterion of an APPLIED suggestion, in order, with its numbers on 100', () => {
        const view = suggestionView(
          suggestion({ suggestedPoints: 60, criteriaScores: breakdown }),
          100,
        );

        expect(view).toMatchObject({
          kind: 'rubric',
          points: '60,00',
          criteria: [
            {
              key: 'concepto',
              name: 'Concepto',
              weight: '60',
              score: '100',
              justification: 'Lo define.',
            },
            {
              key: 'ejemplo',
              name: 'Ejemplo',
              weight: '40',
              score: '0',
              justification: 'No da uno.',
            },
          ],
        });
      });

      it('does not recalculate the grade: the points are the weighted total the service sent', () => {
        const view = suggestionView(
          suggestion({ suggestedPoints: 36, criteriaScores: breakdown }),
          100,
        );

        expect(view).toMatchObject({ kind: 'rubric', points: '36,00' });
      });

      it('writes decimal weights and partial scores with the decimal separator of the language', () => {
        const view = suggestionView(
          suggestion({
            criteriaScores: [
              { key: 'a', name: 'A', weight: 33.3, score: 0.755, justification: 'Casi.' },
            ],
          }),
          100,
          'es-AR',
        );

        expect(view).toMatchObject({
          criteria: [{ weight: '33,3', score: '75,5', percent: 75.5 }],
        });
      });

      it('shows no breakdown for a rubric of one text, null or absent', () => {
        expect(suggestionView(suggestion({ criteriaScores: null }), 100)).toMatchObject({
          criteria: [],
        });
        expect(suggestionView(suggestion(), 100)).toMatchObject({ criteria: [] });
      });

      it('never shows a residual breakdown next to a suggestion by terms', () => {
        const view = suggestionView(byTerms({ criteriaScores: breakdown }), 100);

        expect(view.kind).toBe('terms');
        expect(view).not.toHaveProperty('criteria');
      });
    });

    it('keeps the partial credit of a rubric not met, as the service suggests it', () => {
      const view = suggestionView(
        suggestion({
          correct: false,
          reviewReason: 'RUBRIC_NOT_MET',
          score: 0.4,
          suggestedPoints: 10,
        }),
        100,
      );

      expect(view).toEqual({
        kind: 'rubric',
        met: false,
        points: '10,00',
        percent: 10,
        justification: 'Explica la diferencia entre pila y cola.',
        criteria: [],
        penalties: null,
      });
    });

    it('shows the found and the missing terms when the suggestion comes from the coverage', () => {
      expect(suggestionView(byTerms({ correct: false, suggestedPoints: 0 }), 100)).toEqual({
        kind: 'terms',
        correct: false,
        points: '0,00',
        matchedTerms: ['pila'],
        missingTerms: ['cola'],
        aiFailed: false,
        aiFailedReason: null,
      });
    });

    it('reads a suggestion without ai_outcome, saved before D19, as one by terms', () => {
      const view = suggestionView(
        byTerms({ aiOutcome: null, matchedTerms: null, missingTerms: null }),
        100,
      );

      expect(view).toEqual({
        kind: 'terms',
        correct: true,
        points: '25,00',
        matchedTerms: [],
        missingTerms: [],
        aiFailed: false,
        aiFailedReason: null,
      });
    });

    it('asks to review when the AI could not decide', () => {
      expect(
        suggestionView(byTerms({ reviewReason: 'SEMANTIC_UNCERTAIN', correct: null }), 100),
      ).toEqual({
        kind: 'review',
      });
      expect(suggestionView(suggestion({ reviewReason: 'REVIEW' }), 100)).toEqual({
        kind: 'review',
      });
    });

    it('asks to review a suggestion without a verdict or without points', () => {
      expect(suggestionView(suggestion({ correct: null }), 100)).toEqual({ kind: 'review' });
      expect(suggestionView(suggestion({ suggestedPoints: null }), 100)).toEqual({
        kind: 'review',
      });
    });

    it('never reads an unknown value as correct: it asks to review', () => {
      expect(suggestionView(suggestion({ status: 'SOMETHING_NEW' }), 100)).toEqual({
        kind: 'review',
      });
      expect(suggestionView(suggestion({ aiOutcome: 'PARTIALLY_APPLIED' }), 100)).toEqual({
        kind: 'review',
      });
      expect(suggestionView(suggestion({ reviewReason: 'BRAND_NEW_REASON' }), 100)).toEqual({
        kind: 'review',
      });
    });
  });

  describe('canAcceptSuggestion', () => {
    it('lets the professor accept only a suggestion the AI made with the rubric', () => {
      expect(canAcceptSuggestion(suggestionView(suggestion(), 100))).toBe(true);
    });

    it('does not offer to accept a suggestion by key terms: it did not go through the AI', () => {
      expect(canAcceptSuggestion(suggestionView(byTerms(), 100))).toBe(false);
    });

    it('does not offer to accept when there is nothing to accept or it has to be reviewed', () => {
      for (const view of [
        suggestionView(null, 100),
        suggestionView(suggestion({ status: 'REQUESTED' }), 100),
        suggestionView(suggestion({ status: 'UNAVAILABLE' }), 100),
        suggestionView(suggestion({ status: 'NO_ORIGIN' }), 100),
        suggestionView(suggestion({ reviewReason: 'REVIEW' }), 100),
      ]) {
        expect(canAcceptSuggestion(view)).toBe(false);
      }
    });
  });

  describe('isSuspectAnswer', () => {
    it('flags an answer that seems to carry instructions for a model, whatever the suggestion says', () => {
      expect(isSuspectAnswer(suggestion({ suspectAnswer: true }))).toBe(true);
      expect(isSuspectAnswer(suggestion({ suspectAnswer: true, status: 'UNAVAILABLE' }))).toBe(
        true,
      );
    });

    it('does not flag an answer without the mark or without a suggestion', () => {
      expect(isSuspectAnswer(suggestion())).toBe(false);
      expect(isSuspectAnswer(suggestion({ suspectAnswer: null }))).toBe(false);
      expect(isSuspectAnswer(null)).toBe(false);
    });
  });
  describe('aiUnavailableNoticeKeys', () => {
    const KEY = 'manualCorrection.suggestion.aiUnavailable';

    it('keeps the generic text when the service does not say why', () => {
      expect(aiUnavailableNoticeKeys({ kind: 'unavailable', reason: null })).toEqual([
        'manualCorrection.suggestion.unavailable',
      ]);
    });

    it('says why, then to grade it by hand, without a suggestion', () => {
      expect(
        aiUnavailableNoticeKeys({ kind: 'unavailable', reason: 'TEACHER_KEY_NO_BALANCE' }),
      ).toEqual([`${KEY}.teacherKeyNoBalance`, `${KEY}.gradeByHand`]);
    });

    it('says only that the student did not answer for a blank answer', () => {
      expect(aiUnavailableNoticeKeys({ kind: 'unavailable', reason: 'BLANK_ANSWER' })).toEqual([
        `${KEY}.blankAnswer`,
      ]);
    });

    it('says why, then to check the key terms, for the fallback by key terms', () => {
      const view = suggestionView(
        byTerms({ aiOutcome: 'UNAVAILABLE', unavailableReason: 'FUNCTION_OFF' }),
        100,
      );
      expect(aiUnavailableNoticeKeys(view)).toEqual([`${KEY}.functionOff`, `${KEY}.reviewTerms`]);
    });

    it('keeps the generic fallback text when the service does not say why', () => {
      const view = suggestionView(byTerms({ aiOutcome: 'UNAVAILABLE' }), 100);
      expect(aiUnavailableNoticeKeys(view)).toEqual(['manualCorrection.suggestion.aiFailedTerms']);
    });

    it('has no notice when the AI was simply not used', () => {
      expect(aiUnavailableNoticeKeys(suggestionView(byTerms(), 100))).toBeNull();
      expect(aiUnavailableNoticeKeys({ kind: 'requested' })).toBeNull();
    });
  });
});
