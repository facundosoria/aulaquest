import { WorkspaceFileDto } from './practical-challenges.models';
import {
  DRAFT_VERSION,
  MemoryDraftStorage,
  WorkspaceDraft,
  clearDraft,
  diffFiles,
  draftKey,
  draftStatus,
  parseDraft,
  readDraft,
  writeDraft,
} from './workspace-draft.store';

describe('workspace-draft.store', () => {
  const saved: WorkspaceFileDto[] = [
    { path: 'src/Main.java', content: 'class Main {}' },
    { path: 'src/Solver.java', content: 'class Solver {}' },
  ];

  const draftOf = (files: readonly WorkspaceFileDto[]): WorkspaceDraft => ({
    version: DRAFT_VERSION,
    attemptId: 'intento-1',
    baseCommitSha: null,
    savedAt: '2026-01-01T00:00:00.000Z',
    files,
  });

  describe('diffFiles', () => {
    it('reports no differences when both sides match', () => {
      expect(diffFiles(saved, saved)).toEqual([]);
    });

    it('reports a modified file when the content changes', () => {
      const working = [{ ...saved[0], content: 'class Main { /* edit */ }' }, saved[1]];

      expect(diffFiles(saved, working)).toEqual([{ path: 'src/Main.java', kind: 'modified' }]);
    });

    it('reports an added file present only in the working copy', () => {
      const working = [...saved, { path: 'src/New.java', content: 'class New {}' }];

      expect(diffFiles(saved, working)).toEqual([{ path: 'src/New.java', kind: 'added' }]);
    });

    it('reports a removed file present only in the saved version', () => {
      expect(diffFiles(saved, [saved[0]])).toEqual([{ path: 'src/Solver.java', kind: 'removed' }]);
    });

    it('orders the differences by path', () => {
      const working = [
        { path: 'src/Solver.java', content: 'changed' },
        { path: 'src/Main.java', content: 'changed' },
      ];

      expect(diffFiles(saved, working).map(change => change.path)).toEqual([
        'src/Main.java',
        'src/Solver.java',
      ]);
    });
  });

  describe('draftStatus', () => {
    it('reports none without a draft', () => {
      expect(draftStatus(null, saved)).toBe('none');
    });

    it('reports identical when the draft matches the saved version', () => {
      expect(draftStatus(draftOf(saved), saved)).toBe('identical');
    });

    it('reports different when the draft diverges', () => {
      const draft = draftOf([{ path: 'src/Main.java', content: 'edited' }, saved[1]]);

      expect(draftStatus(draft, saved)).toBe('different');
    });
  });

  describe('persistence', () => {
    it('builds a namespaced key per attempt', () => {
      expect(draftKey('intento-1')).toBe('practical-challenge:draft:intento-1');
    });

    it('writes and reads a draft back', () => {
      const storage = new MemoryDraftStorage();
      const draft = draftOf(saved);

      writeDraft(storage, draft);

      expect(readDraft(storage, 'intento-1')).toEqual(draft);
    });

    it('clears a stored draft', () => {
      const storage = new MemoryDraftStorage();
      writeDraft(storage, draftOf(saved));

      clearDraft(storage, 'intento-1');

      expect(readDraft(storage, 'intento-1')).toBeNull();
    });

    it('ignores a payload of an unsupported version', () => {
      const storage = new MemoryDraftStorage();
      storage.setItem(draftKey('intento-1'), JSON.stringify({ version: 999, attemptId: 'x' }));

      expect(readDraft(storage, 'intento-1')).toBeNull();
    });

    it('ignores a corrupt payload', () => {
      expect(parseDraft('not-json')).toBeNull();
      expect(parseDraft('null')).toBeNull();
    });

    it('drops malformed files from a draft', () => {
      const storage = new MemoryDraftStorage();
      storage.setItem(
        draftKey('intento-1'),
        JSON.stringify({
          version: DRAFT_VERSION,
          attemptId: 'intento-1',
          savedAt: '',
          files: [{ path: 'ok.java', content: 'x' }, { path: 1 }, null],
        }),
      );

      expect(readDraft(storage, 'intento-1')?.files).toEqual([{ path: 'ok.java', content: 'x' }]);
    });
  });
});
