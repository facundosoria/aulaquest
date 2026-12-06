import { describe, expect, it } from 'vitest';

import { buildTestsScope } from './execution-target.models';

describe('buildTestsScope', () => {
  it.each([
    ['https://github.com/org/repo', 'org/repo'],
    ['https://github.com/org/repo.git', 'org/repo'],
    ['https://github.com/org/repo/', 'org/repo'],
    ['https://github.com/org-name/my.repo_1', 'org-name/my.repo_1'],
  ])('readsTheRepositoryOutOf %s', (url, repository) => {
    expect(buildTestsScope(url)).toEqual({ testsRepo: repository, testsPath: 'tests' });
  });

  it.each([
    null,
    undefined,
    '',
    'org/repo',
    'https://example.com/org/repo',
    'https://github.com/org',
  ])('hasNoScopeWithoutAGitHubRepository (%s)', url => {
    expect(buildTestsScope(url)).toBeNull();
  });
});
