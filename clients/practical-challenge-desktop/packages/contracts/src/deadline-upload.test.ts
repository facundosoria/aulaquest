import { describe, expect, it } from 'vitest';
import { fixtures } from '../../../mock-server/fixtures';
import {
  DEADLINE_UPLOAD_SIGNED_PREFIX,
  commitShaSchema,
  deadlineUploadClaimSchema,
  deadlineUploadPath,
  deadlineUploadRequestSchema,
  deadlineUploadSigningText,
} from './deadline-upload';
import { exchangeRequestSchema, sessionLifecycleStatusSchema } from './pairing';
import {
  deadlineUploadClaimFromWire,
  deadlineUploadClaimToWire,
  deadlineUploadRequestFromWire,
  deadlineUploadRequestToWire,
  exchangeRequestFromWire,
  exchangeRequestToWire,
  sessionLifecycleStatusFromWire,
} from './wire';

const SHA = '3f2a9c1d5e7b8a0c4d6e1f2a3b4c5d6e7f8a9b0c';
const SESSION = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';
const SIGNED_AT = '2026-11-02T13:31:05.000Z';
const SIGNATURE = `${'A'.repeat(86)}==`;

const requestWire = {
  session_id: SESSION,
  commit_sha: SHA,
  signed_at: SIGNED_AT,
  signature: SIGNATURE,
};

describe('deadline upload route', () => {
  it('builds the private path of the attempt and encodes the id', () => {
    expect(deadlineUploadPath('1001')).toBe(
      '/api/practical-challenge/assessment/attempts/1001/deadline-upload',
    );
    expect(deadlineUploadPath('a/b')).toBe(
      '/api/practical-challenge/assessment/attempts/a%2Fb/deadline-upload',
    );
  });
});

describe('deadline upload signing text', () => {
  it('names the route, the attempt, the session, the commit and the signed instant', () => {
    const text = deadlineUploadSigningText('1001', SESSION, SHA, SIGNED_AT);

    expect(DEADLINE_UPLOAD_SIGNED_PREFIX).toBe('tpi-assessment-deadline-upload\n');
    expect(text).toBe(`tpi-assessment-deadline-upload\n1001\n${SESSION}\n${SHA}\n${SIGNED_AT}`);
    expect(text.split('\n')).toEqual([
      'tpi-assessment-deadline-upload',
      '1001',
      SESSION,
      SHA,
      SIGNED_AT,
    ]);
  });

  it('changes with the attempt, the session, the commit and the instant', () => {
    const text = deadlineUploadSigningText('1001', SESSION, SHA, SIGNED_AT);
    expect(text).not.toBe(deadlineUploadSigningText('1002', SESSION, SHA, SIGNED_AT));
    expect(text).not.toBe(deadlineUploadSigningText('1001', 'another-session', SHA, SIGNED_AT));
    expect(text).not.toBe(deadlineUploadSigningText('1001', SESSION, 'b'.repeat(40), SIGNED_AT));
    expect(text).not.toBe(deadlineUploadSigningText('1001', SESSION, SHA, '2026-11-02T13:31:06Z'));
    // Domains are separate: a signature for this route is not a manual submit signature.
    expect(text.startsWith('tpi-assessment-submit\n')).toBe(false);
  });
});

describe('deadline upload request', () => {
  it('reads the snake_case body and maps it to camelCase', () => {
    const parsed = deadlineUploadRequestSchema.parse(deadlineUploadRequestFromWire(requestWire));

    expect(parsed).toEqual({
      sessionId: SESSION,
      commitSha: SHA,
      signedAt: SIGNED_AT,
      signature: SIGNATURE,
    });
    expect(deadlineUploadRequestToWire(parsed)).toEqual(requestWire);
  });

  it('requires a full lowercase commit sha', () => {
    expect(commitShaSchema.safeParse(SHA).success).toBe(true);
    expect(commitShaSchema.safeParse(SHA.toUpperCase()).success).toBe(false);
    expect(commitShaSchema.safeParse(SHA.slice(0, 7)).success).toBe(false);
  });

  it.each([
    ['a body that is not an object', 'nope'],
    ['no session', { ...requestWire, session_id: undefined }],
    ['no commit', { ...requestWire, commit_sha: undefined }],
    ['a commit that is not a full sha', { ...requestWire, commit_sha: 'abc1234' }],
    ['a session that is not a guid', { ...requestWire, session_id: 'att-1' }],
    ['no signed instant', { ...requestWire, signed_at: undefined }],
    ['a signed_at that is not an instant', { ...requestWire, signed_at: 'yesterday' }],
    ['a signature that is not 64 bytes in base64', { ...requestWire, signature: 'sig' }],
    ['camelCase members (the wire is snake_case)', { sessionId: SESSION, commitSha: SHA }],
  ])('refuses %s', (_name, wire) => {
    expect(deadlineUploadRequestSchema.safeParse(deadlineUploadRequestFromWire(wire)).success).toBe(
      false,
    );
  });
});

describe('deadline upload claim', () => {
  const claimWire = { upload_id: 'up-1', upload_until: '2026-11-02T13:34:05Z' };

  it('reads the window the server grants', () => {
    const parsed = deadlineUploadClaimSchema.parse(deadlineUploadClaimFromWire(claimWire));

    expect(parsed).toEqual({ uploadId: 'up-1', uploadUntil: '2026-11-02T13:34:05Z' });
    expect(deadlineUploadClaimToWire(parsed)).toEqual(claimWire);
  });

  it.each([
    ['no upload id', { upload_until: claimWire.upload_until }],
    ['no window end', { upload_id: claimWire.upload_id }],
    ['a window end that is not an instant', { upload_id: 'up-1', upload_until: 'later' }],
    ['camelCase members (the wire is snake_case)', { uploadId: 'up-1', uploadUntil: 'later' }],
  ])('refuses %s', (_name, wire) => {
    expect(deadlineUploadClaimSchema.safeParse(deadlineUploadClaimFromWire(wire)).success).toBe(
      false,
    );
  });
});

describe('exchange capability (supports_deadline_upload)', () => {
  const request = exchangeRequestSchema.parse(
    exchangeRequestFromWire(fixtures.exchangeRequest.valid),
  );

  it('advertises nothing unless the caller opts in', () => {
    expect(request).not.toHaveProperty('supportsDeadlineUpload');
    expect(exchangeRequestToWire(request)).not.toHaveProperty('supports_deadline_upload');
  });

  it('carries the explicit opt-in both ways', () => {
    expect(exchangeRequestToWire({ ...request, supportsDeadlineUpload: true })).toMatchObject({
      supports_deadline_upload: true,
    });
    const parsed = exchangeRequestSchema.parse(
      exchangeRequestFromWire({
        ...(fixtures.exchangeRequest.valid as Record<string, unknown>),
        supports_deadline_upload: true,
      }),
    );
    expect(parsed.supportsDeadlineUpload).toBe(true);
  });

  it('refuses a capability that is not a boolean', () => {
    const parsed = exchangeRequestSchema.safeParse(
      exchangeRequestFromWire({
        ...(fixtures.exchangeRequest.valid as Record<string, unknown>),
        supports_deadline_upload: 'yes',
      }),
    );
    expect(parsed.success).toBe(false);
  });
});

describe('lifecycle deadline upload members', () => {
  const base = {
    session_id: SESSION,
    attempt_id: 'att-1',
    session_state: 'ACTIVE',
    connection: 'ONLINE',
    last_signal_at: '2026-11-02T13:00:00Z',
    heartbeat_interval_sec: 20,
    token_expires_at: '2026-11-02T13:10:00Z',
    workspace_status: 'READY',
    workspace_ready_at: '2026-11-02T12:59:00Z',
    activation_supported: true,
    activation_required: true,
    activation_state: 'ACTIVE',
    activated_at: '2026-11-02T13:01:00Z',
    activation_deadline: '2026-11-02T13:31:00Z',
    deadline: '2026-11-02T13:31:00Z',
    preparation_deadline_at: '2026-11-02T12:58:00Z',
    technical_deadline_at: '2026-11-02T14:00:00Z',
    absolute_deadline_at: '2026-11-02T14:00:00Z',
    technical_aborted_at: null,
    technical_abort_reason: null,
    cleanup_state: 'NOT_REQUIRED',
    cleanup_reason: null,
    closed_at: null,
    close_reason: null,
    accepting_pending_activity_until: null,
  } as const;

  it('reads the end of the upload window the server offers', () => {
    const parsed = sessionLifecycleStatusSchema.parse(
      sessionLifecycleStatusFromWire({
        ...base,
        deadline_upload_until: '2026-11-02T13:34:00Z',
      }),
    );
    expect(parsed.deadlineUploadUntil).toBe('2026-11-02T13:34:00Z');
  });

  it('reads a terminal receipt, with or without a sha', () => {
    const withSha = sessionLifecycleStatusSchema.parse(
      sessionLifecycleStatusFromWire({
        ...base,
        submission: {
          attempt_id: 'att-1',
          submitted_sha: SHA,
          mode: 'AUTO_DEADLINE',
          frozen_at: '2026-11-02T13:31:20Z',
          already_frozen: true,
          dispatch_status: 'DISPATCHED',
          late: false,
        },
      }),
    );
    expect(withSha.submission).toEqual({
      mode: 'AUTO_DEADLINE',
      submittedSha: SHA,
      frozenAt: '2026-11-02T13:31:20Z',
      dispatchStatus: 'DISPATCHED',
    });

    // The terminal fallback (NO_COMMIT) freezes without a sha: the mode alone is the receipt.
    const withoutSha = sessionLifecycleStatusSchema.parse(
      sessionLifecycleStatusFromWire({ ...base, submission: { mode: 'AUTO_DEADLINE' } }),
    );
    expect(withoutSha.submission).toEqual({ mode: 'AUTO_DEADLINE' });
    expect(withoutSha.submission?.submittedSha).toBeUndefined();
  });

  it('an old server without the members still parses and leaves them unknown', () => {
    const parsed = sessionLifecycleStatusSchema.parse(sessionLifecycleStatusFromWire(base));
    expect(parsed.deadlineUploadUntil).toBeUndefined();
    expect(parsed.submission).toBeUndefined();
  });

  it('treats a null window end as no window and a null receipt as no receipt', () => {
    const parsed = sessionLifecycleStatusSchema.parse(
      sessionLifecycleStatusFromWire({
        ...base,
        deadline_upload_until: null,
        submission: null,
      }),
    );
    expect(parsed.deadlineUploadUntil).toBeNull();
    expect(parsed).not.toHaveProperty('submission');
  });

  it('refuses a receipt it cannot read instead of guessing a mode', () => {
    const parsed = sessionLifecycleStatusSchema.safeParse(
      sessionLifecycleStatusFromWire({
        ...base,
        submission: { submitted_sha: SHA },
      }),
    );
    expect(parsed.success).toBe(false);
  });
});
