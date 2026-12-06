import { describe, expect, it } from 'vitest';

import { FakeI18nPort } from '../../../../core/i18n/i18n-testing';
import { vpcrCommentLocation, VpcrCommentLocationSource } from './vpcr-comment-location';

// Without a dictionary the fake answers with the key, so the spec reads the shape of the sentence.
const i18n = new FakeI18nPort();

function fileComment(
  overrides: Partial<VpcrCommentLocationSource> = {},
): VpcrCommentLocationSource {
  return {
    targetType: 'FILE',
    filePath: 'src/Main.java',
    startLine: 4,
    endLine: 9,
    prPart: null,
    branchRole: null,
    ...overrides,
  };
}

describe('vpcrCommentLocation', () => {
  it('names the file and the range it covers', () => {
    expect(vpcrCommentLocation(i18n, fileComment())).toBe('src/Main.java · vpcr.commentRange');
  });

  it('says only the line when the comment sits on one', () => {
    expect(vpcrCommentLocation(i18n, fileComment({ startLine: 4, endLine: 4 }))).toBe(
      'src/Main.java · vpcr.commentLine',
    );
  });

  it('names the part of the pull request a message comment talks about', () => {
    const comment = fileComment({
      targetType: 'PR_MESSAGE',
      filePath: null,
      startLine: null,
      endLine: null,
      prPart: 'BRANCH',
      branchRole: 'SOURCE',
    });

    expect(vpcrCommentLocation(i18n, comment)).toBe('vpcr.prPartBranch / vpcr.branchRoleSource');
  });

  it('falls back to the pull request itself when the message names no part', () => {
    const comment = fileComment({
      targetType: 'PR_MESSAGE',
      filePath: null,
      startLine: null,
      endLine: null,
    });

    expect(vpcrCommentLocation(i18n, comment)).toBe('vpcr.pullRequest');
  });

  it('keeps the file when the range is missing', () => {
    expect(vpcrCommentLocation(i18n, fileComment({ startLine: null, endLine: null }))).toBe(
      'src/Main.java',
    );
  });
});
