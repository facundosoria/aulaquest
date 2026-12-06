import { summarizeGradingYamlDiff } from './grading-diff.util';

describe('summarizeGradingYamlDiff', () => {
  it('reports nothing changed when both texts are equal', () => {
    const yaml = 'schemaVersion: 1\nprofile: java21-junit\n';

    const summary = summarizeGradingYamlDiff(yaml, yaml);

    expect(summary).toEqual({ addedLines: 0, removedLines: 0, identical: true });
  });

  it('ignores the trailing newline when comparing line by line', () => {
    const summary = summarizeGradingYamlDiff('a\nb\n', 'a\nb');

    expect(summary.identical).toBe(true);
  });

  it('counts an added line', () => {
    const summary = summarizeGradingYamlDiff('a\nb\n', 'a\nb\nc\n');

    expect(summary).toEqual({ addedLines: 1, removedLines: 0, identical: false });
  });

  it('counts a removed line', () => {
    const summary = summarizeGradingYamlDiff('a\nb\nc\n', 'a\nc\n');

    expect(summary).toEqual({ addedLines: 0, removedLines: 1, identical: false });
  });

  it('reports a changed line as one addition and one removal', () => {
    const summary = summarizeGradingYamlDiff('profile: old\n', 'profile: new\n');

    expect(summary).toEqual({ addedLines: 1, removedLines: 1, identical: false });
  });

  it('does not count unchanged lines when a block is appended', () => {
    const published = 'schemaVersion: 1\nprofile: java21-junit\n';
    const current = `${published}limits:\n  timeoutSec: 20\n  memoryMb: 512\n`;

    const summary = summarizeGradingYamlDiff(published, current);

    expect(summary).toEqual({ addedLines: 3, removedLines: 0, identical: false });
  });

  it('treats an absent published version as no countable change', () => {
    const summary = summarizeGradingYamlDiff(null, 'schemaVersion: 1\n');

    expect(summary).toEqual({ addedLines: 0, removedLines: 0, identical: false });
  });

  it('counts every line of the current YAML when the published one is empty', () => {
    const summary = summarizeGradingYamlDiff('', 'a\nb\n');

    expect(summary).toEqual({ addedLines: 2, removedLines: 0, identical: false });
  });
});
