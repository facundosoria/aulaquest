/**
 * Body of GET /api/community/cohorts/{cohortId}/moderation-audit exactly as tpi-community
 * serializes it (`ModerationAuditPageResponse` / `ModerationAuditItemResponse`, commit b5ec44a):
 * snake_case keys, the platform role in `moderator_system_role` and the action codes of
 * `ModerationAuditLogEntity.ACTION_*`. One row per action the backend records.
 */
export const MODERATION_AUDIT_BACKEND_PAGE = {
  items: [
    ['EDIT_TAGS', 'PROFESSOR', false],
    ['EDIT_TITLE', 'STUDENT', true],
    ['EDIT_BODY', 'ADMIN', false],
    ['HIDE_CONTENT', 'GESTOR', false],
    ['RESTORE_CONTENT', 'PROFESSOR_READ_ONLY', false],
    ['MARK_DUPLICATE', 'PROFESSOR', false],
    ['FEATURE_POST', 'PROFESSOR', false],
    ['CLOSE_POST', 'PROFESSOR', false],
    ['REOPEN_POST', 'PROFESSOR', false],
    ['LOCK_POST', 'PROFESSOR', false],
    ['UNLOCK_POST', 'PROFESSOR', false],
    [
      'DISMISS_REPORT',
      'STUDENT',
      true,
      {
        target_type: 'ANSWER',
        reason: 'The answer follows the community rules',
        details: {
          before: { report_id: '3c8a1f5e-6b2d-4f7a-8e9c-0a1b2c3d4e5f', status: 'PENDING' },
          after: {
            status: 'DISMISSED',
            closed_report_ids: ['3c8a1f5e-6b2d-4f7a-8e9c-0a1b2c3d4e5f'],
          },
        },
      },
    ],
  ].map(([action, role, delegation, overrides], index) => ({
    id: `0b4f6a8e-0000-4000-8000-00000000000${index.toString(16)}`,
    moderator_user_id: '5d1c7b52-3a8e-4c1f-9d2a-7f0e6b4c9a11',
    moderator_system_role: role,
    is_cohort_moderator_delegation: delegation,
    action,
    target_type: 'POST',
    target_id: '9e2d4c6a-8b1f-4e3d-a5c7-1f2e3d4c5b6a',
    reason: 'Off-topic question',
    details: { before: { status: 'OPEN' }, after: { status: 'CLOSED' } },
    created_at: '2026-10-25T14:30:00Z',
    ...(overrides as object | undefined),
  })),
  page: 0,
  size: 20,
  total: 12,
};
