import { parse } from 'yaml';

import { TestCard } from './cards/test-card.model';
import { rebalanceProposedWeights } from './grading-yaml.util';
import { splitEvenly, weightsSumError } from './totals/grading-totals';

interface Suite {
  id: string;
  points?: number;
}

const yamlOf = (suites: readonly Suite[]): string =>
  `schemaVersion: 1\nprofile: java21-junit\nsuites:\n${suites
    .map(
      s =>
        `  - id: ${s.id}\n${s.points === undefined ? '' : `    points: ${s.points}\n`}    scoring: tests\n`,
    )
    .join('')}`;

const weightsOf = (text: string): number[] =>
  (parse(text, { version: '1.1' }) as { suites: Suite[] }).suites.map(s => s.points ?? 0);

describe('rebalanceProposedWeights', () => {
  it('shares 100 equally when the draft had no suites', () => {
    const proposed = yamlOf([{ id: 'web-starter', points: 1 }]);

    const result = rebalanceProposedWeights(null, proposed);

    expect(weightsOf(result)).toEqual([100]);
  });

  it('gives a suite of 100 and one starter a half each', () => {
    const current = yamlOf([{ id: 'a', points: 100 }]);
    const proposed = yamlOf([
      { id: 'a', points: 100 },
      { id: 'web-starter', points: 1 },
    ]);

    expect(weightsOf(rebalanceProposedWeights(current, proposed))).toEqual([50, 50]);
  });

  it('shares equally among four suites whatever the previous uneven weights', () => {
    const before = [
      { id: 'a', points: 50 },
      { id: 'b', points: 30 },
      { id: 'c', points: 20 },
    ];
    const proposed = yamlOf([...before, { id: 'web-starter', points: 1 }]);

    expect(weightsOf(rebalanceProposedWeights(yamlOf(before), proposed))).toEqual([25, 25, 25, 25]);
  });

  it('gives every suite the same share when the previous weights were 70 and 30', () => {
    const before = [
      { id: 'a', points: 70 },
      { id: 'b', points: 30 },
    ];
    const proposed = yamlOf([...before, { id: 'web-starter', points: 1 }]);

    expect(weightsOf(rebalanceProposedWeights(yamlOf(before), proposed))).toEqual([
      33.33333, 33.33333, 33.33333,
    ]);
  });

  it('gives one existing suite and two new starters three equal shares', () => {
    const current = yamlOf([{ id: 'a', points: 100 }]);
    const proposed = yamlOf([
      { id: 'a', points: 100 },
      { id: 'x-starter', points: 1 },
      { id: 'y-starter', points: 1 },
    ]);

    expect(weightsOf(rebalanceProposedWeights(current, proposed))).toEqual([
      33.33333, 33.33333, 33.33333,
    ]);
  });

  it('shares equally when the previous weights added up to 0', () => {
    const before = [{ id: 'a', points: 0 }, { id: 'b' }];
    const proposed = yamlOf([...before, { id: 'web-starter', points: 1 }]);

    expect(weightsOf(rebalanceProposedWeights(yamlOf(before), proposed))).toEqual([
      33.33333, 33.33333, 33.33333,
    ]);
  });

  it('shares equally when the previous weights added up to 60', () => {
    const before = [
      { id: 'a', points: 40 },
      { id: 'b', points: 20 },
    ];
    const proposed = yamlOf([...before, { id: 'web-starter', points: 1 }]);

    expect(weightsOf(rebalanceProposedWeights(yamlOf(before), proposed))).toEqual([
      33.33333, 33.33333, 33.33333,
    ]);
  });

  it('sets the weights of the "Repartir en partes iguales" button, which the sum check accepts', () => {
    for (let existing = 1; existing <= 12; existing++) {
      const before = Array.from({ length: existing }, (_, i) => ({
        id: `s${i}`,
        points: i + 1.5,
      }));
      const proposed = yamlOf([...before, { id: 'new-starter', points: 1 }]);

      const weights = weightsOf(rebalanceProposedWeights(yamlOf(before), proposed));

      expect(weights).toEqual(splitEvenly(existing + 1) ?? []);
      expect(weightsSumError(weights.map(points => ({ points }) as TestCard))).toBeNull();
    }
  });

  it('leaves uneven weights as they are when the proposal adds no suite', () => {
    const current = yamlOf([
      { id: 'a', points: 70 },
      { id: 'b', points: 30 },
    ]);

    expect(rebalanceProposedWeights(current, current)).toBe(current);
  });

  it('leaves the file as it is when the proposal adds no suite', () => {
    const current = yamlOf([{ id: 'a', points: 60 }]);

    expect(rebalanceProposedWeights(current, current)).toBe(current);
  });

  it('leaves the file as it is when it cannot be read', () => {
    expect(rebalanceProposedWeights('suites: []', 'suites: [unclosed')).toBe('suites: [unclosed');
  });

  it('keeps every other line of the file', () => {
    const proposed = `# header\nschemaVersion: 1\nprofile: java21-junit\nlimits:\n  timeoutSec: 20\n${yamlOf([{ id: 'web-starter', points: 1 }]).split('suites:')[1] ? 'suites:' + yamlOf([{ id: 'web-starter', points: 1 }]).split('suites:')[1] : ''}`;

    const result = rebalanceProposedWeights(null, proposed);

    expect(result).toContain('# header');
    expect(result).toContain('limits:\n  timeoutSec: 20');
    expect(result).toContain('points: 100');
  });
});
