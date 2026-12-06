import { describe, expect, it } from 'vitest';

import { RepositoryEntry } from './repository-browser.models';
import {
  WHOLE_REPOSITORY,
  allFiles,
  filesSelectedBy,
  repositoryTree,
  ruleKeeps,
  rulesFor,
  sameSelection,
  selectedCount,
  selectedEntries,
  selectionSummary,
  toggled,
} from './repository-selection.models';

const dir = (path: string): RepositoryEntry => ({
  name: path.slice(path.lastIndexOf('/') + 1),
  path,
  type: 'DIRECTORY',
  size: null,
});
const file = (path: string, size = 10): RepositoryEntry => ({
  name: path.slice(path.lastIndexOf('/') + 1),
  path,
  type: 'FILE',
  size,
});

const ENTRIES: RepositoryEntry[] = [
  file('README.md', 100),
  dir('soluciones'),
  file('soluciones/tp1.java', 50),
  dir('src'),
  file('src/Main.java', 30),
  dir('src/tests'),
  file('src/tests/MainTest.java', 20),
  dir('srcs'),
  file('srcs/otro.txt', 5),
];

describe('repository selection', () => {
  it('builds the tree with folders first and every file a folder holds', () => {
    const tree = repositoryTree(ENTRIES);

    expect(tree.map(node => node.entry.path)).toEqual(['soluciones', 'src', 'srcs', 'README.md']);
    const src = tree[1];
    expect(src.children.map(node => node.entry.path)).toEqual(['src/tests', 'src/Main.java']);
    expect([...src.files].sort()).toEqual(['src/Main.java', 'src/tests/MainTest.java']);
  });

  it('turns every file chosen into the whole repository', () => {
    const tree = repositoryTree(ENTRIES);

    expect(rulesFor(tree, new Set(allFiles(ENTRIES)))).toEqual(WHOLE_REPOSITORY);
  });

  it('names a whole folder once and the loose files one by one', () => {
    const tree = repositoryTree(ENTRIES);
    const chosen = new Set([
      'README.md',
      'src/Main.java',
      'src/tests/MainTest.java',
      'srcs/otro.txt',
    ]);

    expect(rulesFor(tree, chosen)).toEqual({
      includePaths: ['src', 'srcs', 'README.md'],
      excludePaths: [],
    });
  });

  it('goes into a folder chosen in part', () => {
    const tree = repositoryTree(ENTRIES);

    expect(rulesFor(tree, new Set(['src/Main.java'])).includePaths).toEqual(['src/Main.java']);
  });

  it('reads the saved rules the same way the backend does', () => {
    const rules = { includePaths: ['src'], excludePaths: ['src/tests'] };

    expect(ruleKeeps(rules, 'src/Main.java')).toBe(true);
    expect(ruleKeeps(rules, 'src/tests/MainTest.java')).toBe(false);
    expect(ruleKeeps(rules, 'srcs/otro.txt')).toBe(false);
    expect([
      ...filesSelectedBy(ENTRIES, { includePaths: [], excludePaths: ['soluciones'] }),
    ]).toEqual(['README.md', 'src/Main.java', 'src/tests/MainTest.java', 'srcs/otro.txt']);
  });

  it('checks and clears a whole folder at once', () => {
    const tree = repositoryTree(ENTRIES);
    const src = tree[1];

    const checked = toggled(new Set(), src, true);
    expect(selectedCount(src, checked)).toBe(2);
    expect(selectedCount(src, toggled(checked, src.children[0], false))).toBe(1);
  });

  it('shows students only the chosen files and the folders that hold them', () => {
    const shown = selectedEntries(ENTRIES, new Set(['src/tests/MainTest.java', 'README.md']));

    expect(shown.map(entry => entry.path)).toEqual([
      'README.md',
      'src',
      'src/tests',
      'src/tests/MainTest.java',
    ]);
  });

  it('counts the chosen files and their size', () => {
    expect(selectionSummary(ENTRIES, new Set(['README.md', 'src/Main.java']))).toEqual({
      files: 2,
      totalFiles: 5,
      bytes: 130,
    });
  });

  it('tells when two selections hold the same files', () => {
    expect(sameSelection(new Set(['a', 'b']), new Set(['b', 'a']))).toBe(true);
    expect(sameSelection(new Set(['a']), new Set(['a', 'b']))).toBe(false);
  });
});
