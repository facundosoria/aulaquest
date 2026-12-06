import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { describe, expect, it } from 'vitest';
import { I18nPort } from '../../../../core/i18n';
import {
  aggregateBulkResults,
  bulkGradeError,
  bulkReasonError,
  calculateBulkImpact,
  chunkCorrectionIds,
  hasDivergentMaxPoints,
  summarizeBulkErrors,
} from './settled-corrections-bulk';
import {
  BulkRectifyItemResult,
  BulkRectifyResponse,
  SettledCorrectionAnswer,
} from './settled-corrections.models';

// The grades are formatted with Angular's es-AR data, which the app registers in provideI18n().
registerLocaleData(localeEsAr, 'es-AR');

const mockI18n: I18nPort = {
  lang: () => 'es',
  locale: () => 'es-AR',
  t: (key: string, params?: Record<string, unknown>) => {
    if (key === 'manualCorrection.validation.gradeRequired') return 'Ingresá una nota';
    if (key === 'manualCorrection.validation.gradeRange') {
      const max =
        typeof params?.['max'] === 'string' || typeof params?.['max'] === 'number'
          ? params['max']
          : '';
      return `La nota debe estar entre 0 y ${max}`;
    }
    if (key === 'manualCorrection.validation.gradeDecimals') return 'Máximo 2 decimales';
    if (key === 'manualCorrection.validation.reasonRequired') return 'Ingresá un motivo';
    if (key === 'manualCorrection.validation.reasonTooShort') {
      const min =
        typeof params?.['min'] === 'string' || typeof params?.['min'] === 'number'
          ? params['min']
          : '';
      return `El motivo debe tener al menos ${min} caracteres`;
    }
    if (key === 'manualCorrection.validation.reasonInvalid')
      return 'El motivo debe contener al menos una letra o número';
    if (key === 'rectifyAnswers.bulk.errors.EXPIRED') return 'Venció el plazo de corrección';
    if (key === 'rectifyAnswers.bulk.errors.NOT_FOUND') return 'Respuesta no encontrada';
    if (key === 'rectifyAnswers.bulk.errors.INVALID_POINTS')
      return 'Puntaje inválido para la pregunta';
    if (key === 'rectifyAnswers.bulk.divergentMaxWarning')
      return 'Las respuestas de esta pregunta tienen puntajes máximos diferentes';
    if (key === 'rectifyAnswers.bulk.errors.RECALCULATION_PENDING') return 'Recálculo pendiente';
    if (key === 'rectifyAnswers.bulk.errors.unknown') return 'Error al procesar la respuesta';
    return key;
  },
} as unknown as I18nPort;

const makeItem = (
  id: string,
  currentScore: number,
  points = 25,
  gradeScale: 10 | 100 = 100,
): SettledCorrectionAnswer => ({
  correctionId: id,
  contentId: 'content-1',
  questionId: 1,
  questionType: 'OPEN_ANSWER',
  statement: 'Pregunta',
  instructions: null,
  rubric: null,
  points,
  gradeScale,
  answer: 'Respuesta',
  currentScore,
  gradedBy: 'TEACHER',
  suggestion: null,
});

describe('settled-corrections-bulk pure logic', () => {
  describe('chunkCorrectionIds', () => {
    it('devuelve array vacío ante lista vacía o tamaño no positivo', () => {
      expect(chunkCorrectionIds([])).toEqual([]);
      expect(chunkCorrectionIds(['a', 'b'], 0)).toEqual([]);
      expect(chunkCorrectionIds(['a', 'b'], -5)).toEqual([]);
    });

    it('divide correctamente en tandas de 100 por defecto y conserva orden', () => {
      const ids = Array.from({ length: 250 }, (_, i) => `id-${i + 1}`);
      const chunks = chunkCorrectionIds(ids);
      expect(chunks.length).toBe(3);
      expect(chunks[0].length).toBe(100);
      expect(chunks[1].length).toBe(100);
      expect(chunks[2].length).toBe(50);
      expect(chunks[0][0]).toBe('id-1');
      expect(chunks[0][99]).toBe('id-100');
      expect(chunks[1][0]).toBe('id-101');
      expect(chunks[2][49]).toBe('id-250');
    });

    it('respeta tamaño de tanda personalizado', () => {
      const ids = ['a', 'b', 'c', 'd', 'e'];
      expect(chunkCorrectionIds(ids, 2)).toEqual([['a', 'b'], ['c', 'd'], ['e']]);
    });
  });

  describe('aggregateBulkResults', () => {
    it('agrega lista vacía devolviendo ceros', () => {
      expect(aggregateBulkResults([])).toEqual({
        total: 0,
        updated: 0,
        unchanged: 0,
        failed: 0,
        results: [],
      });
    });

    it('suma contadores y concatena resultados en orden de tandas', () => {
      const batch1: BulkRectifyResponse = {
        total: 2,
        updated: 1,
        unchanged: 1,
        failed: 0,
        results: [
          { correctionId: 'c1', status: 'UPDATED', pointsObtained: 25, error: null },
          { correctionId: 'c2', status: 'UNCHANGED', pointsObtained: 20, error: null },
        ],
      };
      const batch2: BulkRectifyResponse = {
        total: 2,
        updated: 1,
        unchanged: 0,
        failed: 1,
        results: [
          { correctionId: 'c3', status: 'UPDATED', pointsObtained: 25, error: null },
          { correctionId: 'c4', status: 'FAILED', pointsObtained: null, error: 'EXPIRED' },
        ],
      };

      const consolidated = aggregateBulkResults([batch1, batch2]);
      expect(consolidated.total).toBe(4);
      expect(consolidated.updated).toBe(2);
      expect(consolidated.unchanged).toBe(1);
      expect(consolidated.failed).toBe(1);
      expect(consolidated.results.map(r => r.correctionId)).toEqual(['c1', 'c2', 'c3', 'c4']);
    });
  });

  describe('calculateBulkImpact', () => {
    it('devuelve ceros ante lista vacía', () => {
      const summary = calculateBulkImpact([], 'FULL_SCORE', '');
      expect(summary.willChangeCount).toBe(0);
      expect(summary.unchangedCount).toBe(0);
      expect(summary.deltaCents).toBe(0);
      expect(summary.deltaPointsFormatted).toBe('0,00');
    });

    it('calcula impacto para FULL_SCORE (aumenta o se mantiene)', () => {
      const items = [
        makeItem('c1', 10, 25), // cambia de 10 a 25 (+15)
        makeItem('c2', 25, 25), // ya tiene 25 (sin cambio)
        makeItem('c3', 0, 25), // cambia de 0 a 25 (+25)
      ];
      const summary = calculateBulkImpact(items, 'FULL_SCORE', '');
      expect(summary.willChangeCount).toBe(2);
      expect(summary.unchangedCount).toBe(1);
      expect(summary.deltaCents).toBe(4000); // 40 puntos = 4000 centavos
      expect(summary.deltaPointsFormatted).toBe('+40,00');
    });

    it('calcula impacto para ZERO (baja o se mantiene en 0)', () => {
      const items = [
        makeItem('c1', 10, 25), // cambia de 10 a 0 (-10)
        makeItem('c2', 0, 25), // ya tiene 0 (sin cambio)
        makeItem('c3', 25, 25), // cambia de 25 a 0 (-25)
      ];
      const summary = calculateBulkImpact(items, 'ZERO', '');
      expect(summary.willChangeCount).toBe(2);
      expect(summary.unchangedCount).toBe(1);
      expect(summary.deltaCents).toBe(-3500); // -35 puntos
      expect(summary.deltaPointsFormatted).toBe('-35,00');
    });

    it('calcula impacto para POINTS con valor personalizado', () => {
      const items = [
        makeItem('c1', 10, 25), // cambia de 10 a 20 (+10)
        makeItem('c2', 20, 25), // ya tiene 20 (sin cambio)
        makeItem('c3', 25, 25), // cambia de 25 a 20 (-5)
      ];
      const summary = calculateBulkImpact(items, 'POINTS', '20');
      expect(summary.willChangeCount).toBe(2);
      expect(summary.unchangedCount).toBe(1);
      expect(summary.deltaCents).toBe(500); // +5 puntos
      expect(summary.deltaPointsFormatted).toBe('+5,00');
    });

    it('calcula impacto respetando escala 10', () => {
      // 25 en base 100 equivale a 2.5 en escala 10
      // 10 en base 100 equivale a 1.0 en escala 10
      const items = [
        makeItem('c1', 10, 25, 10), // 1.0 -> 2.0 (+1.0)
        makeItem('c2', 20, 25, 10), // 2.0 -> 2.0 (0)
      ];
      const summary = calculateBulkImpact(items, 'POINTS', '2,0');
      expect(summary.willChangeCount).toBe(1);
      expect(summary.unchangedCount).toBe(1);
      expect(summary.deltaCents).toBe(100); // +1.00 en escala 10
      expect(summary.deltaPointsFormatted).toBe('+1,00');
    });

    it('devuelve ceros si modo POINTS tiene entrada inválida o vacía', () => {
      const items = [makeItem('c1', 10, 25)];
      expect(calculateBulkImpact(items, 'POINTS', '').willChangeCount).toBe(0);
      expect(calculateBulkImpact(items, 'POINTS', 'abc').willChangeCount).toBe(0);
      expect(calculateBulkImpact(items, 'POINTS', '-5').willChangeCount).toBe(0);
    });

    it('devuelve ceros si la nota de POINTS supera el máximo de la pregunta', () => {
      const items = [makeItem('c1', 10, 25)];
      expect(calculateBulkImpact(items, 'POINTS', '30').willChangeCount).toBe(0);
      expect(calculateBulkImpact(items, 'POINTS', '25').willChangeCount).toBe(1);
    });
  });

  describe('validaciones: bulkGradeError y bulkReasonError', () => {
    it('detecta puntajes máximos divergentes entre respuestas', () => {
      const itemsSame = [makeItem('c1', 10, 25), makeItem('c2', 15, 25)];
      const itemsDiff = [makeItem('c1', 10, 20), makeItem('c2', 15, 30)];
      expect(hasDivergentMaxPoints(itemsSame)).toBe(false);
      expect(hasDivergentMaxPoints(itemsDiff)).toBe(true);
      expect(hasDivergentMaxPoints([makeItem('c1', 10, 25)])).toBe(false);
      expect(hasDivergentMaxPoints([])).toBe(false);
    });

    it('valida nota contra el máximo de los items y bloquea si divergen', () => {
      const items = [makeItem('c1', 10, 25), makeItem('c2', 15, 25)];
      expect(bulkGradeError(mockI18n, '', items)).toBe('Ingresá una nota');
      expect(bulkGradeError(mockI18n, '-1', items)).toBe('La nota debe estar entre 0 y 25,00');
      expect(bulkGradeError(mockI18n, '35', items)).toBe('La nota debe estar entre 0 y 25,00');
      expect(bulkGradeError(mockI18n, '15.555', items)).toBe('Máximo 2 decimales');
      expect(bulkGradeError(mockI18n, '20', items)).toBeNull();
      expect(bulkGradeError(mockI18n, '25', [])).toBeNull();

      const itemsDiff = [makeItem('c1', 10, 20), makeItem('c2', 15, 30)];
      expect(bulkGradeError(mockI18n, '15', itemsDiff)).toBe(
        'Las respuestas de esta pregunta tienen puntajes máximos diferentes',
      );
    });

    it('valida motivo obligatorio con mínimo de 10 caracteres', () => {
      expect(bulkReasonError(mockI18n, '')).toBe('Ingresá un motivo');
      expect(bulkReasonError(mockI18n, 'Corto')).toBe(
        'El motivo debe tener al menos 10 caracteres',
      );
      expect(bulkReasonError(mockI18n, '           ')).toBe('Ingresá un motivo');
      expect(bulkReasonError(mockI18n, '----------')).toBe(
        'El motivo debe contener al menos una letra o número',
      );
      expect(bulkReasonError(mockI18n, 'Rectificación masiva acordada con la cátedra')).toBeNull();
    });
  });

  describe('summarizeBulkErrors', () => {
    it('devuelve array vacío si no hay fallos', () => {
      const results: BulkRectifyItemResult[] = [
        { correctionId: 'c1', status: 'UPDATED', pointsObtained: 20, error: null },
        { correctionId: 'c2', status: 'UNCHANGED', pointsObtained: 20, error: null },
      ];
      expect(summarizeBulkErrors(results, mockI18n)).toEqual([]);
    });

    it('agrupa por código de error y traduce los mensajes sin identificar alumnos', () => {
      const results: BulkRectifyItemResult[] = [
        { correctionId: 'c1', status: 'FAILED', pointsObtained: null, error: 'EXPIRED' },
        { correctionId: 'c2', status: 'FAILED', pointsObtained: null, error: 'EXPIRED' },
        { correctionId: 'c3', status: 'FAILED', pointsObtained: null, error: 'NOT_FOUND' },
        { correctionId: 'c4', status: 'FAILED', pointsObtained: null, error: 'INVALID_POINTS' },
        {
          correctionId: 'c5',
          status: 'FAILED',
          pointsObtained: null,
          error: 'RECALCULATION_PENDING',
        },
        { correctionId: 'c6', status: 'FAILED', pointsObtained: null, error: null },
      ];
      const summary = summarizeBulkErrors(results, mockI18n);
      expect(summary).toEqual([
        { code: 'EXPIRED', message: 'Venció el plazo de corrección', count: 2 },
        { code: 'NOT_FOUND', message: 'Respuesta no encontrada', count: 1 },
        { code: 'INVALID_POINTS', message: 'Puntaje inválido para la pregunta', count: 1 },
        { code: 'RECALCULATION_PENDING', message: 'Recálculo pendiente', count: 1 },
        { code: 'unknown', message: 'Error al procesar la respuesta', count: 1 },
      ]);
    });
  });
});
