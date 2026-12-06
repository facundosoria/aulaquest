import {
  AUTHORING_DRAFT_VERSION,
  authoringDraftKey,
  clearAuthoringDraft,
  draftFilesSignature,
  parseAuthoringDraft,
  readAuthoringDraft,
  writeAuthoringDraft,
} from './authoring-draft.store';
import { MemoryDraftStorage } from './workspace-draft.store';

describe('authoring draft store', () => {
  let storage: MemoryDraftStorage;

  beforeEach(() => {
    storage = new MemoryDraftStorage();
  });

  it('round-trips a draft through the storage', () => {
    writeAuthoringDraft(storage, {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: 'challenge-1',
      savedAt: '2026-01-01T00:00:00Z',
      files: [{ path: 'template/starter/Main.java', content: 'class Main {}' }],
      originalPaths: ['template/starter/Main.java'],
      originalFiles: [{ path: 'template/starter/Main.java', content: 'class Main {}' }],
    });

    expect(readAuthoringDraft(storage, 'challenge-1')?.files).toEqual([
      { path: 'template/starter/Main.java', content: 'class Main {}' },
    ]);

    clearAuthoringDraft(storage, 'challenge-1');
    expect(readAuthoringDraft(storage, 'challenge-1')).toBeNull();
  });

  it('keys each draft by challenge id', () => {
    expect(authoringDraftKey('challenge-1')).toBe(
      'practical-challenge:authoring-draft:challenge-1',
    );
  });

  it('discards a payload written by another version', () => {
    storage.setItem(
      authoringDraftKey('challenge-1'),
      JSON.stringify({
        version: AUTHORING_DRAFT_VERSION + 1,
        challengeId: 'challenge-1',
        savedAt: '',
        files: [],
        originalPaths: [],
        originalFiles: [],
      }),
    );

    expect(readAuthoringDraft(storage, 'challenge-1')).toBeNull();
  });

  it('drops malformed files and paths while parsing', () => {
    const parsed = parseAuthoringDraft(
      JSON.stringify({
        version: AUTHORING_DRAFT_VERSION,
        challengeId: 'challenge-1',
        savedAt: '2026-01-01T00:00:00Z',
        files: [
          { path: 'template/starter/Main.java', content: 'class Main {}' },
          { path: 42, content: 'nope' },
        ],
        originalPaths: ['template/starter/Main.java', 7],
        originalFiles: [
          { path: 'template/starter/Main.java', content: 'class Main {}' },
          { path: 42, content: 'nope' },
        ],
      }),
    );

    expect(parsed?.files).toEqual([
      { path: 'template/starter/Main.java', content: 'class Main {}' },
    ]);
    expect(parsed?.originalPaths).toEqual(['template/starter/Main.java']);
    expect(parsed?.originalFiles).toEqual([
      { path: 'template/starter/Main.java', content: 'class Main {}' },
    ]);
  });

  it('round-trips the conflict paths persisted with a draft', () => {
    writeAuthoringDraft(storage, {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: 'challenge-1',
      savedAt: '2026-01-01T00:00:00Z',
      files: [{ path: 'template/starter/Main.java', content: 'local edit' }],
      originalPaths: ['template/starter/Main.java'],
      originalFiles: [{ path: 'template/starter/Main.java', content: 'repository version' }],
      conflictPaths: ['template/starter/Main.java'],
    });

    expect(readAuthoringDraft(storage, 'challenge-1')?.conflictPaths).toEqual([
      'template/starter/Main.java',
    ]);
  });

  it('drops malformed conflict paths while parsing', () => {
    const parsed = parseAuthoringDraft(
      JSON.stringify({
        version: AUTHORING_DRAFT_VERSION,
        challengeId: 'challenge-1',
        savedAt: '2026-01-01T00:00:00Z',
        files: [],
        originalPaths: [],
        originalFiles: [],
        conflictPaths: ['template/starter/Main.java', 7],
      }),
    );

    expect(parsed?.conflictPaths).toEqual(['template/starter/Main.java']);
  });

  it('returns null for an empty or unparseable payload', () => {
    expect(parseAuthoringDraft(null)).toBeNull();
    expect(parseAuthoringDraft('not json')).toBeNull();
  });

  it('signs the draft by path and content, regardless of file order', () => {
    const first = draftFilesSignature([
      { path: 'b/Main.java', content: 'class B {}' },
      { path: 'a/Main.java', content: 'class A {}' },
    ]);
    const reordered = draftFilesSignature([
      { path: 'a/Main.java', content: 'class A {}' },
      { path: 'b/Main.java', content: 'class B {}' },
    ]);
    const changed = draftFilesSignature([
      { path: 'a/Main.java', content: 'class A { int x; }' },
      { path: 'b/Main.java', content: 'class B {}' },
    ]);

    expect(first).toBe(reordered);
    expect(first).not.toBe(changed);
  });
});
