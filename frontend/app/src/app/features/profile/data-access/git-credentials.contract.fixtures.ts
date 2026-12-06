/**
 * Exact wire fixtures of contract v1 (snake_case). They document the contract and
 * are reused by the service specs; a runtime fallback must never use them.
 */

export const ACTIVE_CREDENTIAL_WIRE = {
  authorization_id: '11111111-1111-4111-8111-111111111111',
  device_label: 'Notebook personal',
  token_prefix: 'abcdef',
  challenge_id: '1dcfc0d2-aa38-4962-a1a3-dcafb626e219',
  challenge_title: 'Practical example',
  challenge_accessible: true,
  group: {
    group_id: '22222222-2222-4222-8222-222222222222',
    name: 'Notebook',
    deleted: false,
  },
  access_mode: 'READ_WRITE',
  status: 'ACTIVE',
  created_at: '2026-11-01T14:00:00Z',
  last_used_at: null,
  expires_at: '2027-04-30T14:00:00Z',
  revoked_at: null,
  history_complete: true,
} as const;

/** Legacy row: no prefix, no reconstructed history, and an exact legacy deadline. */
export const LEGACY_CREDENTIAL_WIRE = {
  authorization_id: '44444444-4444-4444-8444-444444444444',
  device_label: 'PC escritorio',
  token_prefix: null,
  challenge_id: '1dcfc0d2-aa38-4962-a1a3-dcafb626e219',
  challenge_title: null,
  challenge_accessible: false,
  group: null,
  access_mode: 'READ_ONLY',
  status: 'EXPIRED',
  created_at: '2025-01-01T10:00:00Z',
  last_used_at: '2025-06-01T08:00:00Z',
  expires_at: '2025-07-01T10:00:00Z',
  revoked_at: null,
  history_complete: false,
} as const;

/** Revoked row attached to a deleted group; `expires_at` null means no expiration. */
export const REVOKED_CREDENTIAL_WIRE = {
  authorization_id: '55555555-5555-4555-8555-555555555555',
  device_label: 'Notebook viejo',
  token_prefix: 'fedcba',
  challenge_id: '1dcfc0d2-aa38-4962-a1a3-dcafb626e219',
  challenge_title: 'Practical example',
  challenge_accessible: true,
  group: {
    group_id: '66666666-6666-4666-8666-666666666666',
    name: 'Viejos',
    deleted: true,
  },
  access_mode: 'READ_WRITE',
  status: 'REVOKED',
  created_at: '2026-02-01T10:00:00Z',
  last_used_at: null,
  expires_at: null,
  revoked_at: '2026-03-01T09:00:00Z',
  history_complete: true,
} as const;

export const CREDENTIALS_PAGE_WIRE = {
  data: [ACTIVE_CREDENTIAL_WIRE, LEGACY_CREDENTIAL_WIRE],
  pagination: { page: 0, page_size: 8, total_items: 2, total_pages: 1 },
  success: true,
  timestamp: '2026-11-01T15:00:00Z',
} as const;

export const CREDENTIAL_SINGLE_WIRE = {
  data: ACTIVE_CREDENTIAL_WIRE,
  success: true,
  timestamp: '2026-11-01T15:00:00Z',
} as const;

export const SUMMARY_WIRE = {
  data: {
    total_count: 3,
    active_count: 2,
    expired_count: 1,
    revoked_count: 0,
    group_count: 1,
    pending_bootstrap_count: 0,
  },
  success: true,
  timestamp: '2026-11-01T15:00:00Z',
} as const;

export const GROUP_WIRE = {
  group_id: '22222222-2222-4222-8222-222222222222',
  name: 'Notebook',
  created_at: '2026-11-01T13:00:00Z',
  updated_at: '2026-11-01T13:00:00Z',
  credential_count: 3,
  active_count: 2,
  expired_count: 1,
  revoked_count: 0,
  pending_bootstrap_count: 0,
} as const;

export const GROUPS_PAGE_WIRE = {
  data: [GROUP_WIRE],
  pagination: { page: 0, page_size: 8, total_items: 1, total_pages: 1 },
  success: true,
  timestamp: '2026-11-01T15:00:00Z',
} as const;

export const ACTIVITY_WIRE = {
  event_id: '33333333-3333-4333-8333-333333333333',
  occurred_at: '2026-11-01T15:00:00Z',
  authorization_id: '11111111-1111-4111-8111-111111111111',
  device_label: 'Notebook personal',
  challenge_id: '1dcfc0d2-aa38-4962-a1a3-dcafb626e219',
  group_id: '22222222-2222-4222-8222-222222222222',
  group_name: 'Notebook',
  action: 'GIT_WRITE',
  outcome: 'REJECTED',
  reason_code: 'READ_ONLY',
  changes: [],
} as const;

/** Group-level lifecycle event: null credential fields, group fields set. */
export const GROUP_ACTIVITY_WIRE = {
  event_id: '77777777-7777-4777-8777-777777777777',
  occurred_at: '2026-11-01T14:00:00Z',
  authorization_id: null,
  device_label: null,
  challenge_id: null,
  group_id: '22222222-2222-4222-8222-222222222222',
  group_name: 'Notebook',
  action: 'GROUP_RENAMED',
  outcome: 'SUCCEEDED',
  reason_code: null,
  changes: [{ field: 'name', old_value: 'Pc', new_value: 'Notebook' }],
} as const;

export const ACTIVITY_PAGE_WIRE = {
  data: [ACTIVITY_WIRE, GROUP_ACTIVITY_WIRE],
  pagination: { page: 0, page_size: 8, total_items: 2, total_pages: 1 },
  success: true,
  timestamp: '2026-11-01T15:00:00Z',
} as const;

export const REVOCATION_RESULT_WIRE = {
  data: { revoked_count: 2, cancelled_bootstrap_count: 1 },
  success: true,
  timestamp: '2026-11-01T15:00:00Z',
} as const;
