import { describe, expect, it } from 'vitest';

import {
  VPCR_MAX_FILE_BYTES,
  VPCR_MAX_FILE_LINES,
  VpcrCommentDraft,
  VpcrFileInput,
  isSafeVpcrPath,
  isVpcrFileChanged,
  isVpcrSeverity,
  isVpcrSide,
  toVpcrCommentInput,
  vpcrCommentProblems,
  vpcrFileProblems,
  vpcrReadyProblems,
} from './review-challenge.models';

const file: VpcrFileInput = {
  path: 'src/Main.java',
  originalContent: 'old',
  modifiedContent: 'new',
};

const limits = {
  maxComments: 50,
  maxBodyChars: 2000,
  maxSuggestedFixChars: 2000,
  maxSummaryChars: 1000,
};

const fileComment: VpcrCommentDraft = {
  targetType: 'FILE',
  filePath: 'src/Main.java',
  side: 'NEW',
  startLine: 1,
  endLine: 2,
  prPart: 'GENERAL',
  branchRole: null,
  severity: 'MAJOR',
  body: 'Body',
  suggestedFix: '',
};

describe('VPCR models', () => {
  it('treats unknown enum values as unknown', () => {
    expect(isVpcrSeverity('UNKNOWN')).toBe(false);
    expect(isVpcrSide('BOTH')).toBe(false);
  });
  it('accepts safe paths with extensions for the selected language', () => {
    expect(isSafeVpcrPath('src/Main.java')).toBe(true);
    expect(isSafeVpcrPath('src/discount-service.mjs', 'JAVASCRIPT')).toBe(true);
    expect(isSafeVpcrPath('src/discount-widget.jsx', 'JAVASCRIPT')).toBe(true);
    expect(isSafeVpcrPath('src/discount-policy.ts', 'TYPESCRIPT')).toBe(true);
    expect(isSafeVpcrPath('src/discount-widget.tsx', 'TYPESCRIPT')).toBe(true);
    expect(isSafeVpcrPath('src/DiscountService.cs', 'CSHARP')).toBe(true);
    expect(isSafeVpcrPath('src/Main.java', 'TYPESCRIPT')).toBe(false);
    expect(isSafeVpcrPath('/tmp/Main.java')).toBe(false);
    expect(isSafeVpcrPath('../Main.java')).toBe(false);
    expect(isSafeVpcrPath('src/Main.txt')).toBe(false);
  });

  it('validates files against the selected language extension', () => {
    expect(
      vpcrFileProblems(
        [{ path: 'src/discount-policy.ts', originalContent: null, modifiedContent: 'export {};' }],
        'TYPESCRIPT',
      ),
    ).toEqual([]);
    expect(
      vpcrFileProblems(
        [
          {
            path: 'src/discount-policy.java',
            originalContent: null,
            modifiedContent: 'class X {}',
          },
        ],
        'TYPESCRIPT',
      ).map(problem => problem.message),
    ).toContain('vpcr.validation.invalidFileExtension');
  });

  it('detects changed files with normalized line endings', () => {
    expect(isVpcrFileChanged(file)).toBe(true);
    expect(isVpcrFileChanged({ ...file, originalContent: 'a\nb', modifiedContent: 'a\r\nb' })).toBe(
      false,
    );
  });

  it('reports file limits', () => {
    expect(vpcrFileProblems([]).map(problem => problem.message)).toContain(
      'vpcr.validation.filesRequired',
    );
    expect(
      vpcrFileProblems([
        { path: 'src/A.java', originalContent: 'a', modifiedContent: 'b' },
        { path: 'src/A.java', originalContent: 'a', modifiedContent: 'b' },
      ]).map(problem => problem.message),
    ).toContain('vpcr.validation.duplicatePath');
    expect(
      vpcrFileProblems([
        {
          path: 'src/A.java',
          originalContent: 'a'.repeat(VPCR_MAX_FILE_BYTES + 1),
          modifiedContent: 'b',
        },
      ]).map(problem => problem.message),
    ).toContain('vpcr.validation.fileBytes');
    expect(
      vpcrFileProblems([
        {
          path: 'src/A.java',
          originalContent: Array.from({ length: VPCR_MAX_FILE_LINES + 1 }, () => 'a').join('\n'),
          modifiedContent: 'b',
        },
      ]).map(problem => problem.message),
    ).toContain('vpcr.validation.fileLines');
  });

  it('requires a current preview, a change and a valid anchored finding for READY', () => {
    const problems = vpcrReadyProblems(
      [{ path: 'src/A.java', originalContent: 'same', modifiedContent: 'same' }],
      [],
      false,
    );
    expect(problems).toEqual(
      expect.arrayContaining([
        'vpcr.validation.fileChangeRequired',
        'vpcr.validation.previewRequired',
        'vpcr.validation.findingRequired',
      ]),
    );
  });

  it('normalizes FILE comments and drops the PR-only fields', () => {
    expect(toVpcrCommentInput(fileComment)).toEqual({
      targetType: 'FILE',
      filePath: 'src/Main.java',
      side: 'NEW',
      startLine: 1,
      endLine: 2,
      prPart: null,
      branchRole: null,
      severity: 'MAJOR',
      body: 'Body',
      suggestedFix: null,
    });
  });

  it('normalizes PR comments and requires the branch role only for BRANCH', () => {
    const branchComment: VpcrCommentDraft = {
      ...fileComment,
      targetType: 'PR_MESSAGE',
      filePath: '',
      startLine: 0,
      endLine: 0,
      prPart: 'BRANCH',
      branchRole: 'SOURCE',
    };
    expect(toVpcrCommentInput(branchComment)).toMatchObject({
      targetType: 'PR_MESSAGE',
      filePath: null,
      startLine: null,
      endLine: null,
      prPart: 'BRANCH',
      branchRole: 'SOURCE',
    });
    expect(vpcrCommentProblems({ ...branchComment, branchRole: null }, limits)).toContain(
      'vpcr.validation.branchRoleRequired',
    );
    expect(
      vpcrCommentProblems({ ...branchComment, prPart: 'TITLE', branchRole: 'SOURCE' }, limits),
    ).not.toContain('vpcr.validation.branchRoleRequired');
  });

  it('enforces the advertised comment limits', () => {
    expect(
      vpcrCommentProblems({ ...fileComment, body: 'x'.repeat(limits.maxBodyChars + 1) }, limits),
    ).toContain('vpcr.validation.commentBodyLimit');
    expect(
      vpcrCommentProblems(
        { ...fileComment, suggestedFix: 'x'.repeat(limits.maxSuggestedFixChars + 1) },
        limits,
      ),
    ).toContain('vpcr.validation.suggestedFixLimit');
  });
});
