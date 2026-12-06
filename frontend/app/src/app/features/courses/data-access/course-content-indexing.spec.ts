import { describe, expect, it } from 'vitest';

import {
  indexingOf,
  teacherNoticeOf,
  type ContentIndexing,
  type IndexingResourceKind,
} from './course-content-indexing';

const failed = (reason: string | null): ContentIndexing => ({ status: 'failed', reason });

const file: IndexingResourceKind = { kind: 'FILE' };
const link: IndexingResourceKind = { kind: 'LINK' };
const video: IndexingResourceKind = { kind: 'VIDEO' };
const repository: IndexingResourceKind = { kind: 'LINK', repository: true };

describe('teacherNoticeOf', () => {
  it('maps the 8 reason codes to their own reason key', () => {
    const keys = [
      ['INVALID_FILE', 'invalidFile'],
      ['HASH_MISMATCH', 'hashMismatch'],
      ['UNSUPPORTED_MEDIA_TYPE', 'unsupportedMediaType'],
      ['SIZE_LIMIT_EXCEEDED', 'sizeLimitExceeded'],
      ['QUALITY_CHECK_FAILED', 'qualityCheckFailed'],
      ['OBJECT_NOT_FOUND', 'objectNotFound'],
      ['OBJECT_ACCESS_DENIED', 'objectAccessDenied'],
      ['EMBEDDING_UNAVAILABLE', 'embeddingUnavailable'],
    ];
    for (const [code, key] of keys) {
      expect(teacherNoticeOf(failed(code), file)?.reasonKey).toBe(
        `roadmapNodes.indexing.reason.${key}`,
      );
    }
  });

  it('asks for a new upload when a file failed for a reason the teacher can fix', () => {
    for (const code of [
      'INVALID_FILE',
      'HASH_MISMATCH',
      'UNSUPPORTED_MEDIA_TYPE',
      'SIZE_LIMIT_EXCEEDED',
      'QUALITY_CHECK_FAILED',
      'OBJECT_NOT_FOUND',
    ]) {
      expect(teacherNoticeOf(failed(code), file)?.action).toBe('reupload');
    }
  });

  it('asks to change the link for a link or a video', () => {
    expect(teacherNoticeOf(failed('INVALID_FILE'), link)?.action).toBe('changeLink');
    expect(teacherNoticeOf(failed('OBJECT_NOT_FOUND'), video)?.action).toBe('changeLink');
  });

  it('asks to change the file selection for a repository', () => {
    for (const code of ['INVALID_FILE', 'SIZE_LIMIT_EXCEEDED', 'OBJECT_NOT_FOUND']) {
      expect(teacherNoticeOf(failed(code), repository)?.action).toBe('changeRepositorySelection');
    }
  });

  it('sends the platform reasons to support for any kind of resource', () => {
    for (const code of ['OBJECT_ACCESS_DENIED', 'EMBEDDING_UNAVAILABLE']) {
      for (const resource of [file, link, video, repository]) {
        expect(teacherNoticeOf(failed(code), resource)?.action).toBe('contactSupport');
      }
    }
  });

  it('falls back to the generic message for an unknown code', () => {
    expect(teacherNoticeOf(failed('SOMETHING_NEW'), file)).toEqual({
      reasonKey: 'roadmapNodes.indexing.reason.unknown',
      action: 'generic',
    });
  });

  it('falls back to the generic message when it failed without a reason', () => {
    expect(teacherNoticeOf(failed(null), file)?.action).toBe('generic');
    expect(teacherNoticeOf(failed(''), repository)?.reasonKey).toBe(
      'roadmapNodes.indexing.reason.unknown',
    );
  });

  it('tells the reason of a rich content page like any other file', () => {
    const page = { kind: 'FILE', richContentFormat: 'html' } as const;
    expect(teacherNoticeOf(failed('SIZE_LIMIT_EXCEEDED'), page)).toEqual({
      reasonKey: 'roadmapNodes.indexing.reason.sizeLimitExceeded',
      action: 'reupload',
    });
    expect(teacherNoticeOf(failed('EMBEDDING_UNAVAILABLE'), page)?.action).toBe('contactSupport');
  });

  it('tells the teacher nothing while the material is being prepared', () => {
    expect(teacherNoticeOf({ status: 'pending', reason: null }, file)).toBeNull();
  });

  it('gives nothing when the resource is not announced', () => {
    expect(teacherNoticeOf(undefined, file)).toBeNull();
    expect(teacherNoticeOf(null, file)).toBeNull();
  });
});

describe('indexingOf', () => {
  it('maps PENDING without a reason', () => {
    expect(indexingOf({ indexingStatus: 'PENDING', indexingFailureReason: 'IGNORED' })).toEqual({
      status: 'pending',
      reason: null,
    });
  });

  it('maps FAILED with its reason, or null when it has none', () => {
    expect(indexingOf({ indexingStatus: 'FAILED', indexingFailureReason: 'INVALID_FILE' })).toEqual(
      { status: 'failed', reason: 'INVALID_FILE' },
    );
    expect(indexingOf({ indexingStatus: 'FAILED' })).toEqual({ status: 'failed', reason: null });
  });

  it('maps nothing for INDEXED, null, absent or an unknown status', () => {
    expect(indexingOf({ indexingStatus: 'INDEXED' })).toBeUndefined();
    expect(indexingOf({ indexingStatus: null })).toBeUndefined();
    expect(indexingOf({})).toBeUndefined();
    expect(indexingOf({ indexingStatus: 'SOMETHING_NEW' as never })).toBeUndefined();
  });
});
