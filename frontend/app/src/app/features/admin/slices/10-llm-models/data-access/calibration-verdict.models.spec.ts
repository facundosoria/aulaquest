import { it } from 'vitest';

import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  CalibrationRunState,
  CalibrationRunSummary,
  CalibrationTolerance,
  measuresOf,
  pointsText,
  toVerdictView,
  verdictOf,
} from './calibration-verdict.models';

/** PAR-14 as Skill Hub seeds it. */
const TOLERANCE: CalibrationTolerance = { average: 5, dimension: 10 };

function run(overrides: Partial<CalibrationRunSummary> = {}): CalibrationRunSummary {
  return {
    runId: 'run-1',
    state: 'PASSED',
    maeFinal: 4.2,
    maxIndividualError: 8,
    finishedAt: '2026-10-04T18:00:00Z',
    ...overrides,
  };
}

describe('calibration verdict models (#284)', () => {
  describe('verdictOf', () => {
    it('reads an evaluator that never ran as not calibrated', () => {
      expect(verdictOf(null)).toBe('NOT_CALIBRATED');
    });

    it.each<[CalibrationRunState, string]>([
      ['PASSED', 'WITHIN_TOLERANCE'],
      ['FAILED', 'OUT_OF_TOLERANCE'],
      ['QUEUED', 'IN_PROGRESS'],
      ['RUNNING', 'IN_PROGRESS'],
      ['CANCELLED', 'NOT_CALIBRATED'],
    ])('maps a %s run to %s', (state, verdict) => {
      expect(verdictOf(run({ state }))).toBe(verdict);
    });

    it('never reads a state llm-service adds later as a calibration in progress', () => {
      expect(verdictOf(run({ state: 'PAUSED' as CalibrationRunState }))).toBe('NOT_CALIBRATED');
    });

    it('takes the verdict from llm-service even when the numbers look inside PAR-14', () => {
      expect(verdictOf(run({ state: 'FAILED', maeFinal: 1, maxIndividualError: 2 }))).toBe(
        'OUT_OF_TOLERANCE',
      );
    });
  });

  describe('measuresOf', () => {
    it('lists both errors of a finished run next to their limits', () => {
      expect(measuresOf(run(), TOLERANCE, spanishI18n(), 'es-AR')).toEqual([
        {
          label: 'Error promedio',
          value: '4,2 puntos',
          limit: 'máximo 5 puntos',
          exceeded: false,
        },
        { label: 'Peor caso', value: '8 puntos', limit: 'máximo 10 puntos', exceeded: false },
      ]);
    });

    it('marks only the limit that was crossed', () => {
      const measures = measuresOf(
        run({ state: 'FAILED', maeFinal: 6.2, maxIndividualError: 9 }),
        TOLERANCE,
        spanishI18n(),
        'es-AR',
      );

      expect(measures.map(measure => measure.exceeded)).toEqual([true, false]);
    });

    it('treats a value equal to the limit as inside it', () => {
      const measures = measuresOf(
        run({ maeFinal: 5, maxIndividualError: 10 }),
        TOLERANCE,
        spanishI18n(),
        'es-AR',
      );

      expect(measures.every(measure => !measure.exceeded)).toBe(true);
    });

    it('leaves out a measure the run did not report', () => {
      const measures = measuresOf(
        run({ maxIndividualError: null }),
        TOLERANCE,
        spanishI18n(),
        'es-AR',
      );

      expect(measures.map(measure => measure.label)).toEqual(['Error promedio']);
    });

    it('leaves out a measure absent from the JSON instead of printing NaN', () => {
      const { maeFinal: _absent, ...withoutMae } = run({ state: 'FAILED' });

      const measures = measuresOf(withoutMae, TOLERANCE, spanishI18n(), 'es-AR');

      expect(measures.map(measure => measure.label)).toEqual(['Peor caso']);
      expect(measures.some(measure => measure.value.includes('NaN'))).toBe(false);
    });

    it.each<CalibrationRunState>(['QUEUED', 'RUNNING', 'CANCELLED'])(
      'shows no measures while the run is %s',
      state => {
        expect(measuresOf(run({ state }), TOLERANCE, spanishI18n(), 'es-AR')).toEqual([]);
      },
    );

    it('leaves out a limit that is not a number instead of printing NaN', () => {
      const broken: CalibrationTolerance = { average: Number.NaN, dimension: 10 };

      const measures = measuresOf(run(), broken, spanishI18n(), 'es-AR');

      expect(measures[0].limit).toBe('');
      expect(measures[0].exceeded).toBe(false);
      expect(measures[1].limit).toBe('máximo 10 puntos');
      expect(measures.some(measure => measure.limit.includes('NaN'))).toBe(false);
    });

    it('shows no measures without a run', () => {
      expect(measuresOf(null, TOLERANCE, spanishI18n(), 'es-AR')).toEqual([]);
    });
  });

  describe('toVerdictView', () => {
    it('words an out of tolerance run, with its tone and its measures', () => {
      const view = toVerdictView(
        run({ state: 'FAILED', maeFinal: 6.2 }),
        TOLERANCE,
        spanishI18n(),
        'es-AR',
      );

      expect(view.verdict).toBe('OUT_OF_TOLERANCE');
      expect(view.label).toBe('Fuera de tolerancia');
      expect(view.tone).toBe('danger');
      expect(view.summary).toContain('sigue activo');
      expect(view.measures.length).toBe(2);
    });

    it('words a passed run in green', () => {
      const view = toVerdictView(run(), TOLERANCE, spanishI18n(), 'es-AR');

      expect(view.label).toBe('Dentro de tolerancia');
      expect(view.tone).toBe('success');
    });

    it('words a cancelled run as not calibrated, never as calibrating', () => {
      const view = toVerdictView(
        run({ state: 'CANCELLED', maeFinal: null }),
        TOLERANCE,
        spanishI18n(),
        'es-AR',
      );

      expect(view.label).toBe('Sin calibrar');
      expect(view.tone).toBe('neutral');
      expect(view.measures).toEqual([]);
    });

    it('words an evaluator without calibration in a neutral tone and without measures', () => {
      const view = toVerdictView(null, TOLERANCE, spanishI18n(), 'es-AR');

      expect(view.label).toBe('Sin calibrar');
      expect(view.tone).toBe('neutral');
      expect(view.measures).toEqual([]);
    });

    it('translates verdict labels, summaries and measures in English with en-US numbers', () => {
      const view = toVerdictView(
        run({ state: 'FAILED', maeFinal: 6.2, maxIndividualError: 12 }),
        TOLERANCE,
        englishI18n(),
        'en-US',
      );

      expect(view.label).toBe('Out of tolerance');
      expect(view.summary).toContain('remains active');
      expect(view.measures).toEqual([
        {
          label: 'Average error',
          value: '6.2 points',
          limit: 'maximum 5 points',
          exceeded: true,
        },
        {
          label: 'Worst case',
          value: '12 points',
          limit: 'maximum 10 points',
          exceeded: true,
        },
      ]);
    });
  });

  it('formats points with the regional number locale and active language', () => {
    expect(pointsText(6.25, spanishI18n(), 'es-AR')).toBe('6,3 puntos');
    expect(pointsText(10, spanishI18n(), 'es-AR')).toBe('10 puntos');
    expect(pointsText(1234.56, englishI18n(), 'en-US')).toBe('1,234.6 points');
  });
});
