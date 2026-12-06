import { describe, expect, it } from 'vitest';

import { MemoryDraftStorage } from './workspace-draft.store';
import {
  PRACTICAL_AUTHORING_TRACKING_VERSION,
  clearPracticalAuthoringTracking,
  practicalAuthoringTrackingKey,
  readPracticalAuthoringTracking,
  writePracticalAuthoringTracking,
} from './practical-authoring-recovery.store';

describe('practical authoring recovery store', () => {
  it('keeps only the non-secret operation id scoped by user and challenge', () => {
    const storage = new MemoryDraftStorage();

    writePracticalAuthoringTracking(storage, 'user-1', 'challenge-1', 'operation-1');

    expect(readPracticalAuthoringTracking(storage, 'user-1', 'challenge-1')).toEqual({
      version: PRACTICAL_AUTHORING_TRACKING_VERSION,
      challengeId: 'challenge-1',
      operationId: 'operation-1',
    });
    expect(readPracticalAuthoringTracking(storage, 'user-2', 'challenge-1')).toBeNull();
    expect(readPracticalAuthoringTracking(storage, 'user-1', 'challenge-2')).toBeNull();

    const raw = storage.getItem(practicalAuthoringTrackingKey('user-1', 'challenge-1')) ?? '';
    expect(raw).not.toContain('instruction');
    expect(raw).not.toContain('content');
    expect(raw).not.toContain('token');
  });

  it('discards malformed, outdated and cross-challenge records', () => {
    const storage = new MemoryDraftStorage();
    const key = practicalAuthoringTrackingKey(null, 'challenge-1');

    storage.setItem(key, 'not json');
    expect(readPracticalAuthoringTracking(storage, null, 'challenge-1')).toBeNull();

    storage.setItem(
      key,
      JSON.stringify({
        version: PRACTICAL_AUTHORING_TRACKING_VERSION + 1,
        challengeId: 'challenge-1',
        operationId: 'operation-1',
      }),
    );
    expect(readPracticalAuthoringTracking(storage, null, 'challenge-1')).toBeNull();

    storage.setItem(
      key,
      JSON.stringify({
        version: PRACTICAL_AUTHORING_TRACKING_VERSION,
        challengeId: 'challenge-2',
        operationId: 'operation-1',
      }),
    );
    expect(readPracticalAuthoringTracking(storage, null, 'challenge-1')).toBeNull();

    storage.setItem(
      key,
      JSON.stringify({
        version: PRACTICAL_AUTHORING_TRACKING_VERSION,
        challengeId: 'challenge-1',
        operationId: '',
      }),
    );
    expect(readPracticalAuthoringTracking(storage, null, 'challenge-1')).toBeNull();
  });

  it('clears one user record without touching another user or challenge', () => {
    const storage = new MemoryDraftStorage();
    writePracticalAuthoringTracking(storage, 'user-1', 'challenge-1', 'operation-1');
    writePracticalAuthoringTracking(storage, 'user-2', 'challenge-1', 'operation-2');
    writePracticalAuthoringTracking(storage, 'user-1', 'challenge-2', 'operation-3');

    clearPracticalAuthoringTracking(storage, 'user-1', 'challenge-1');

    expect(readPracticalAuthoringTracking(storage, 'user-1', 'challenge-1')).toBeNull();
    expect(readPracticalAuthoringTracking(storage, 'user-2', 'challenge-1')?.operationId).toBe(
      'operation-2',
    );
    expect(readPracticalAuthoringTracking(storage, 'user-1', 'challenge-2')?.operationId).toBe(
      'operation-3',
    );
  });
});
