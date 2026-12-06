import { MonacoTreeElement } from 'ngx-monaco-tree';

import { buildAuthoringTree } from './authoring-worktree';

function names(nodes: readonly MonacoTreeElement[]): string[] {
  return nodes.map(node => node.name);
}

function folder(nodes: readonly MonacoTreeElement[], name: string): MonacoTreeElement | undefined {
  return nodes.find(node => node.name === name);
}

function everyName(nodes: readonly MonacoTreeElement[]): string[] {
  return nodes.flatMap(node => [node.name, ...everyName(node.content ?? [])]);
}

describe('buildAuthoringTree', () => {
  it('nests files under their repository folders', () => {
    const tree = buildAuthoringTree([
      { path: 'src/Main.java', content: '' },
      { path: 'src/Helper.java', content: '' },
      { path: 'README.md', content: '' },
    ]);

    expect(names(tree)).toEqual(['src', 'README.md']);
    expect(names(folder(tree, 'src')?.content ?? [])).toEqual(['Helper.java', 'Main.java']);
  });

  it('creates an empty folder for a .gitkeep placeholder without adding the file', () => {
    const tree = buildAuthoringTree([
      { path: 'src/main/.gitkeep', content: '' },
      { path: 'src/test/.gitkeep', content: '' },
    ]);

    expect(names(tree)).toEqual(['src']);
    expect(names(folder(tree, 'src')?.content ?? [])).toEqual(['main', 'test']);
    expect(everyName(tree)).not.toContain('.gitkeep');
  });

  it('sorts folders before files and siblings alphabetically', () => {
    const tree = buildAuthoringTree([
      { path: 'b.txt', content: '' },
      { path: 'a.txt', content: '' },
      { path: 'src/z.java', content: '' },
      { path: 'docs/a.md', content: '' },
    ]);

    expect(names(tree)).toEqual(['docs', 'src', 'a.txt', 'b.txt']);
  });

  it('compresses a chain of single-child folders into one node', () => {
    const tree = buildAuthoringTree([{ path: 'a/b/c/File.java', content: '' }]);

    expect(names(tree)).toEqual(['a/b/c']);
    expect(names(folder(tree, 'a/b/c')?.content ?? [])).toEqual(['File.java']);
  });

  it('keeps branching folders separate', () => {
    const tree = buildAuthoringTree([
      { path: 'a/b/One.java', content: '' },
      { path: 'a/c/Two.java', content: '' },
    ]);

    expect(names(tree)).toEqual(['a']);
    expect(names(folder(tree, 'a')?.content ?? [])).toEqual(['b', 'c']);
  });

  it('returns an empty tree when there are no repository files', () => {
    expect(buildAuthoringTree([])).toEqual([]);
    expect(buildAuthoringTree([{ path: '.gitkeep', content: '' }])).toEqual([]);
  });
});
