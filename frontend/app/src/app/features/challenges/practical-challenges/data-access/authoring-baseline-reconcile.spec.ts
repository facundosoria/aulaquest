import { reconcileBaseline } from './authoring-baseline-reconcile';

describe('reconcileBaseline', () => {
  const file = (path: string, content: string): { path: string; content: string } => ({
    path,
    content,
  });

  it('reports no baseline change and keeps the draft when the repository equals the snapshot', () => {
    const snapshot = [file('Main.java', 'a'), file('Util.java', 'b')];
    const draft = [file('Main.java', 'edited'), file('Util.java', 'b')];

    const result = reconcileBaseline(snapshot, snapshot, draft);

    expect(result.baselineChanged).toBe(false);
    expect(result.conflictingPaths).toEqual([]);
    expect(Object.fromEntries(result.files.map(f => [f.path, f.content]))).toEqual({
      'Main.java': 'edited',
      'Util.java': 'b',
    });
  });

  it('re-applies local edits on paths the repository did not touch and takes the rest', () => {
    const snapshot = [file('Main.java', 'a'), file('Util.java', 'b')];
    const repository = [file('Main.java', 'a'), file('Util.java', 'b2'), file('pom.xml', 'x')];
    const draft = [file('Main.java', 'mine'), file('Util.java', 'b')];

    const result = reconcileBaseline(snapshot, repository, draft);

    expect(result.baselineChanged).toBe(true);
    expect(result.conflictingPaths).toEqual([]);
    expect(Object.fromEntries(result.files.map(f => [f.path, f.content]))).toEqual({
      'Main.java': 'mine',
      'Util.java': 'b2',
      'pom.xml': 'x',
    });
  });

  it('keeps the draft on conflicting paths and reports them', () => {
    const snapshot = [file('Main.java', 'a')];
    const repository = [file('Main.java', 'from repo')];
    const draft = [file('Main.java', 'mine')];

    const result = reconcileBaseline(snapshot, repository, draft);

    expect(result.conflictingPaths).toEqual(['Main.java']);
    expect(result.files).toEqual([file('Main.java', 'mine')]);
  });

  it('treats identical edits on both sides as converged, not as a conflict', () => {
    const result = reconcileBaseline(
      [file('Main.java', 'a')],
      [file('Main.java', 'same')],
      [file('Main.java', 'same')],
    );

    expect(result.conflictingPaths).toEqual([]);
    expect(result.files).toEqual([file('Main.java', 'same')]);
  });

  it('keeps local additions and honours local deletions of untouched paths', () => {
    const snapshot = [file('Main.java', 'a'), file('Old.java', 'o')];
    const repository = [file('Main.java', 'a'), file('Old.java', 'o')];
    const draft = [file('Main.java', 'a'), file('New.java', 'n')];

    const result = reconcileBaseline(snapshot, repository, draft);

    expect(result.files.map(f => f.path).sort()).toEqual(['Main.java', 'New.java']);
    expect(result.conflictingPaths).toEqual([]);
  });

  it('flags a local edit against a remote deletion as a conflict and keeps the local file', () => {
    const result = reconcileBaseline(
      [file('Main.java', 'a'), file('Gone.java', 'g')],
      [file('Main.java', 'a')],
      [file('Main.java', 'a'), file('Gone.java', 'edited')],
    );

    expect(result.conflictingPaths).toEqual(['Gone.java']);
    expect(result.files.find(f => f.path === 'Gone.java')?.content).toBe('edited');
  });

  it('drops a path both sides deleted', () => {
    const result = reconcileBaseline(
      [file('Main.java', 'a'), file('Gone.java', 'g')],
      [file('Main.java', 'a')],
      [file('Main.java', 'a')],
    );

    expect(result.files).toEqual([file('Main.java', 'a')]);
    expect(result.conflictingPaths).toEqual([]);
  });
});
