import { RubricWeights } from './rubric-authoring.models';
import { RUBRIC_AREAS, RubricAreaWeights } from './rubric-document.models';
import {
  normalizeAreaWeights,
  normalizeRubricWeights,
  rescaleRubricWeightsForDisplay,
  rescaleWeightsForDisplay,
} from './rubric-weights';

describe('rubric weights', () => {
  const weights = (
    correctness: number,
    performance: number,
    complexity: number,
    style: number,
  ): RubricWeights => ({ correctness, performance, complexity, style });
  const sum = (value: RubricWeights): number =>
    value.correctness + value.performance + value.complexity + value.style;

  describe('normalizeRubricWeights', () => {
    it('splits equal weights evenly', () => {
      expect(normalizeRubricWeights(weights(100, 100, 100, 100))).toEqual(weights(25, 25, 25, 25));
    });

    it('closes the rounding on 100 with the largest remainders', () => {
      const result = normalizeRubricWeights(weights(60, 20, 20, 20));

      expect(result).toEqual(weights(50, 17, 17, 16));
      expect(sum(result!)).toBe(100);
    });

    it('keeps correctness 100 with the rest at 0 valid', () => {
      expect(normalizeRubricWeights(weights(35, 0, 0, 0))).toEqual(weights(100, 0, 0, 0));
    });

    it('always adds up to exactly 100 with integers', () => {
      for (const raw of [weights(5, 10, 15, 20), weights(95, 5, 5, 5), weights(1, 1, 1, 0)]) {
        const result = normalizeRubricWeights(raw)!;

        expect(sum(result)).toBe(100);
        expect(Object.values(result).every(Number.isInteger)).toBe(true);
      }
    });

    it('cannot normalize when every weight is 0', () => {
      expect(normalizeRubricWeights(weights(0, 0, 0, 0))).toBeNull();
    });
  });

  describe('rescaleRubricWeightsForDisplay', () => {
    it('shows equal stored weights full', () => {
      expect(rescaleRubricWeightsForDisplay(weights(25, 25, 25, 25))).toEqual(
        weights(100, 100, 100, 100),
      );
    });

    it('keeps the proportion with the biggest weight at 100', () => {
      expect(rescaleRubricWeightsForDisplay(weights(50, 25, 25, 0))).toEqual(
        weights(100, 50, 50, 0),
      );
      expect(rescaleRubricWeightsForDisplay(weights(50, 17, 17, 16))).toEqual(
        weights(100, 34, 34, 32),
      );
    });

    it('leaves all-zero weights untouched', () => {
      expect(rescaleRubricWeightsForDisplay(weights(0, 0, 0, 0))).toEqual(weights(0, 0, 0, 0));
    });
  });
});

describe('area weights', () => {
  const areas = (
    correctness: number,
    performance: number,
    complexity: number,
    style: number,
    customCriteria: number,
  ): RubricAreaWeights => ({ correctness, performance, complexity, style, customCriteria });

  it('splits the five areas into integers that add up to 100', () => {
    const result = normalizeAreaWeights(areas(100, 100, 100, 100, 100));

    expect(result).toEqual(areas(20, 20, 20, 20, 20));
  });

  it('gives an area the language cannot weigh no share', () => {
    const result = normalizeAreaWeights(areas(60, 30, 30, 30, 40), [
      'correctness',
      'customCriteria',
    ]);

    expect(result).toEqual(areas(60, 0, 0, 0, 40));
  });

  it('answers null while every weight is 0', () => {
    expect(normalizeAreaWeights(areas(0, 0, 0, 0, 0))).toBeNull();
  });

  it('rescales the stored areas so the biggest one reads 100', () => {
    expect(rescaleWeightsForDisplay(areas(60, 0, 0, 0, 40), RUBRIC_AREAS)).toEqual(
      areas(100, 0, 0, 0, 67),
    );
  });
});
