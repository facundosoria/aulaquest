import { withoutInternalSections } from './statement-internal-sections';

describe('withoutInternalSections', () => {
  it('drops the generator section of a README up to the end', () => {
    const readme = [
      '# Sum',
      '',
      'Implement `sum`.',
      '',
      '## Test boundary for the generator',
      '',
      'The backend must keep private tests under `tests/hidden`.',
    ].join('\n');

    expect(withoutInternalSections(readme)).toBe('# Sum\n\nImplement `sum`.');
  });

  it('keeps what follows the section once a heading of the same level comes back', () => {
    const readme =
      '## A\n\ntext\n\n### Internal notes\n\nsecret\n\n### Hints\n\nuse a loop\n\n## B\n\nend';

    const visible = withoutInternalSections(readme);

    expect(visible).not.toContain('secret');
    expect(visible).toContain('### Hints');
    expect(visible).toContain('## B');
  });

  it('drops a block wrapped in internal comments', () => {
    const readme = 'before\n<!-- internal:start -->\nsecret\n<!-- internal:end -->\nafter';

    expect(withoutInternalSections(readme)).toBe('before\nafter');
  });

  it('does not read headings inside fenced code', () => {
    const readme = '# Task\n\n```md\n## generator\n```\n\nDone';

    expect(withoutInternalSections(readme)).toBe(readme);
  });

  it('returns a statement without internal sections unchanged', () => {
    expect(withoutInternalSections('# Task\n\nSolve it.')).toBe('# Task\n\nSolve it.');
  });
});
