import { describe, expect, it } from 'vitest';

import { mergeGitignore, mergeSampleGitignores } from './sample-gitignore-merge';

describe('mergeGitignore', () => {
  it('keeps the current lines in order and appends the missing sample lines', () => {
    expect(mergeGitignore('node_modules/\ndist/\n', 'target/\n')).toBe(
      'node_modules/\ndist/\ntarget/\n',
    );
  });

  it('does not duplicate a line that is already there, ignoring surrounding spaces', () => {
    expect(mergeGitignore('target/\n', ' target/ \nbuild/\n')).toBe('target/\nbuild/\n');
  });

  it('returns the current text untouched when the sample adds nothing', () => {
    expect(mergeGitignore('a\nb', 'b\n')).toBe('a\nb');
  });

  it('keeps CRLF line endings', () => {
    expect(mergeGitignore('a\r\nb\r\n', 'c\n')).toBe('a\r\nb\r\nc\r\n');
  });

  it('handles an empty current or sample text', () => {
    expect(mergeGitignore('', 'target/\n')).toBe('target/\n');
    expect(mergeGitignore('a\n', '')).toBe('a\n');
  });
});

describe('mergeSampleGitignores', () => {
  it('merges root and nested .gitignore files and leaves other files alone', () => {
    const draft = [
      { path: '.gitignore', content: 'node_modules/\n' },
      { path: 'frontend/.gitignore', content: 'dist/\n' },
    ];
    const sample = [
      { path: '.gitignore', content: 'target/\n' },
      { path: 'frontend/.gitignore', content: 'coverage/\n' },
      { path: 'other/.gitignore', content: 'x\n' },
      { path: 'a.txt', content: 'hi' },
    ];

    expect(mergeSampleGitignores(draft, sample)).toEqual([
      { path: '.gitignore', content: 'node_modules/\ntarget/\n' },
      { path: 'frontend/.gitignore', content: 'dist/\ncoverage/\n' },
      { path: 'other/.gitignore', content: 'x\n' },
      { path: 'a.txt', content: 'hi' },
    ]);
  });
});
