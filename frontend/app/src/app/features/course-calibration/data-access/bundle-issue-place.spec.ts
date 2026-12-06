import { describe, expect, it } from 'vitest';

import { describeIssuePlace } from './bundle-issue-place';

const label = (name: string): string => `<${name}>`;

describe('describeIssuePlace', () => {
  it('numbers from 1 the item a pointer goes through', () => {
    expect(describeIssuePlace('/golden_cases/2/reference_scores/claridad', label)).toBe(
      '<golden_cases> 3 · <reference_scores> · claridad',
    );
    expect(describeIssuePlace('/dimensions/0/weight', label)).toBe('<dimensions> 1 · <weight>');
  });

  it('keeps a name it does not know as the agent wrote it', () => {
    expect(describeIssuePlace('/extra_field', label)).toBe('extra_field');
  });

  it('points at the whole file when there is no path', () => {
    expect(describeIssuePlace('', label)).toBe('<whole>');
    expect(describeIssuePlace('/', label)).toBe('<whole>');
  });
});
