import { beforeEach, describe, expect, it } from 'vitest';

import {
  VpcrAuthoringDraft,
  VpcrStudentDraft,
  clearVpcrAuthoringDraft,
  clearVpcrStudentDraft,
  readVpcrAuthoringDraft,
  readVpcrStudentDraft,
  saveVpcrAuthoringDraft,
  saveVpcrStudentDraft,
  vpcrAuthoringDraftKey,
  vpcrStudentDraftKey,
} from './review-challenge-drafts.store';

const studentDraft: VpcrStudentDraft = {
  schemaVersion: 1,
  contentVersionId: 'version-1',
  comments: [
    {
      targetType: 'FILE',
      filePath: 'src/Main.java',
      side: 'NEW',
      startLine: 3,
      endLine: 3,
      prPart: 'GENERAL',
      branchRole: null,
      severity: 'MAJOR',
      body: 'Check this branch.',
      suggestedFix: '',
    },
  ],
  decision: 'REQUEST_CHANGES',
  summary: 'Please address the finding.',
  activeFile: 'src/Main.java',
  updatedAt: new Date().toISOString(),
};

const authoringDraft: VpcrAuthoringDraft = {
  schemaVersion: 1,
  contentVersionId: null,
  language: 'JAVA',
  title: 'Review challenge',
  statement: 'Review the code.',
  conventionsText: 'Keep methods small.',
  prNumber: '12',
  prTitle: 'Improve parsing',
  prDescription: '',
  prAuthor: '',
  prState: 'OPEN',
  headBranch: 'feature/parsing',
  baseBranch: 'develop',
  files: [{ path: 'src/Main.java', originalContent: 'old', modifiedContent: 'new' }],
  findings: [
    {
      id: 'finding-1',
      title: 'Missing validation',
      severity: 'MAJOR',
      filePath: 'src/Main.java',
      explanation: 'The value is not checked.',
      anchors: [
        {
          side: 'NEW',
          startLine: 1,
          endLine: 1,
          diffHash: 'diff-hash',
          fingerprint: 'fingerprint',
        },
      ],
    },
  ],
  activeFile: 'src/Main.java',
  activeFindingId: 'finding-1',
  anchorSide: 'NEW',
  anchorSelection: {
    filePath: 'src/Main.java',
    side: 'NEW',
    startLine: 1,
    endLine: 1,
  },
  updatedAt: new Date().toISOString(),
};

describe('VPCR local draft storage', () => {
  beforeEach(() => localStorage.clear());

  it('uses the required attempt and content-version key', () => {
    expect(vpcrStudentDraftKey('attempt-1', 'version-1')).toBe('vpcr:attempt:attempt-1:version-1');
  });

  it('saves and reads a student draft', () => {
    const key = vpcrStudentDraftKey('attempt-1', studentDraft.contentVersionId);

    expect(saveVpcrStudentDraft(key, studentDraft)).toBe(true);
    expect(readVpcrStudentDraft(key)).toEqual({ kind: 'draft', value: studentDraft });
  });

  it('keeps student drafts containing OLD-side comments readable', () => {
    const key = vpcrStudentDraftKey('attempt-1', studentDraft.contentVersionId);
    const oldSideDraft = {
      ...studentDraft,
      comments: studentDraft.comments.map(comment => ({ ...comment, side: 'OLD' as const })),
    };
    localStorage.setItem(key, JSON.stringify(oldSideDraft));

    expect(readVpcrStudentDraft(key)).toEqual({ kind: 'draft', value: oldSideDraft });
  });

  it('reads a student draft saved before a decision was picked', () => {
    const key = vpcrStudentDraftKey('attempt-1', studentDraft.contentVersionId);
    const undecided = { ...studentDraft, decision: null };
    localStorage.setItem(key, JSON.stringify(undecided));

    expect(readVpcrStudentDraft(key)).toEqual({ kind: 'draft', value: undecided });
  });

  it('saves and reads an authoring draft under its challenge and version', () => {
    const key = vpcrAuthoringDraftKey('challenge-1', null);

    expect(key).toBe('vpcr:authoring:challenge-1:draft');
    expect(saveVpcrAuthoringDraft(key, authoringDraft)).toBe(true);
    expect(readVpcrAuthoringDraft(key)).toEqual({ kind: 'draft', value: authoringDraft });
  });

  it('keeps legacy Java authoring drafts readable when they have no language field', () => {
    const key = vpcrAuthoringDraftKey('challenge-1', null);
    const legacyDraft = { ...authoringDraft };
    delete legacyDraft.language;
    localStorage.setItem(key, JSON.stringify(legacyDraft));

    expect(readVpcrAuthoringDraft(key)).toEqual({ kind: 'draft', value: legacyDraft });
  });

  it('discards authoring drafts with an unsupported programming language', () => {
    const key = vpcrAuthoringDraftKey('challenge-1', null);
    localStorage.setItem(key, JSON.stringify({ ...authoringDraft, language: 'PYTHON' }));

    expect(readVpcrAuthoringDraft(key)).toEqual({ kind: 'invalid' });
    expect(localStorage.getItem(key)).toBeNull();
  });

  it('removes an invalid serialized authoring draft instead of returning an unsafe value', () => {
    const key = vpcrAuthoringDraftKey('challenge-1', null);
    localStorage.setItem(key, '{');

    expect(readVpcrAuthoringDraft(key)).toEqual({ kind: 'invalid' });
    expect(localStorage.getItem(key)).toBeNull();
  });

  it('clears student and authoring drafts after their corresponding actions', () => {
    const studentKey = vpcrStudentDraftKey('attempt-1', studentDraft.contentVersionId);
    const authoringKey = vpcrAuthoringDraftKey('challenge-1', null);
    saveVpcrStudentDraft(studentKey, studentDraft);
    saveVpcrAuthoringDraft(authoringKey, authoringDraft);

    expect(clearVpcrStudentDraft(studentKey)).toBe(true);
    expect(clearVpcrAuthoringDraft(authoringKey)).toBe(true);
    expect(readVpcrStudentDraft(studentKey)).toEqual({ kind: 'empty' });
    expect(readVpcrAuthoringDraft(authoringKey)).toEqual({ kind: 'empty' });
  });
});
