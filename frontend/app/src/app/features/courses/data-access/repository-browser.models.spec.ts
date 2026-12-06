import { describe, expect, it } from 'vitest';

import {
  entryNameOf,
  folderTrail,
  normalizeRepositoryPath,
  parentFolderOf,
  shortCommit,
} from './repository-browser.models';

describe('repository-browser.models', () => {
  it('builds the trail from the root, named after the repository, to the folder', () => {
    expect(folderTrail('utn/tp', '')).toEqual([{ path: '', label: 'utn/tp' }]);
    expect(folderTrail('utn/tp', 'src/app')).toEqual([
      { path: '', label: 'utn/tp' },
      { path: 'src', label: 'src' },
      { path: 'src/app', label: 'app' },
    ]);
  });

  it('finds the folder and the name of a path', () => {
    expect(parentFolderOf('src/app/main.ts')).toBe('src/app');
    expect(parentFolderOf('README.md')).toBe('');
    expect(entryNameOf('src/app/main.ts')).toBe('main.ts');
    expect(entryNameOf('README.md')).toBe('README.md');
  });

  it('shortens a commit as GitHub shows it', () => {
    expect(shortCommit('0123456789abcdef0123456789abcdef01234567')).toBe('0123456');
  });

  it('cleans the slashes at the ends of a path from the address bar', () => {
    expect(normalizeRepositoryPath('/src/app/')).toBe('src/app');
    expect(normalizeRepositoryPath(undefined)).toBe('');
    expect(normalizeRepositoryPath(null)).toBe('');
  });
});
