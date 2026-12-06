import type { HelpSources } from '../../core/ui/help-hint/help-hint.models';

/** Backend rules the moderators help rests on, at the commit they were checked against. */
const PERMISSIONS =
  'tpi-community@c5b5acd:src/main/java/ar/edu/utn/frc/tup/p4/community/cohorts/security/CohortPermissions.java';

/** Moderation services the reports and audit helps rest on. */
const MODERATION =
  'tpi-community@e9661cba:src/main/java/ar/edu/utn/frc/tup/p4/community/moderation';

/** The definitions were written and approved by the owner of the topic. */
const OWNER = 'defined by the module team, 2026-10-21';

/**
 * Evidence behind the text of the helps added with sources. Only the spec and the documentation
 * read this file, so nothing here travels in the bundle. The `community` topic predates it and
 * belongs to another team, so the type asks for an entry only for the topics listed here.
 */
export const COMMUNITY_HELP_SOURCES: Readonly<
  Record<
    'reports' | 'audit' | 'moderators' | 'firstResponse' | 'forums' | 'validation',
    HelpSources
  >
> = {
  reports: [
    `${MODERATION}/services/ReportModerationService.java (resolves a pending report as RESOLVED or DISMISSED)`,
    `${MODERATION}/services/ModerationActionApplier.java (L113 recordAudit; L150-151 HIDE and RESTORE are audited)`,
    `${PERMISSIONS} (canManageReports: staff, admin and student moderators)`,
    '2026-PIV-TPI-FE: src/app/features/community/ui/moderation-table/moderation-table.component.ts (expandToggle and genericTableRowDetail: excerpt, description, status, content state, author, reviewer, reviewed at, decision; actionsFor: view, hide, dismiss, restore)',
  ],
  audit: [
    `${MODERATION}/entities/ModerationAuditLogEntity.java (ACTION_* codes: hide, restore, close, reopen, lock, unlock, duplicate, feature, edits)`,
    `${MODERATION}/dtos/ModerationAuditItemResponse.java (moderator, system role, delegation, action, target, reason)`,
    `${PERMISSIONS} (canViewAudit = staffOrAdmin || readOnlyTeacher; student moderators do not see it)`,
  ],
  moderators: [
    `${PERMISSIONS} (L62, role STUDENT_MODERATOR; only a student can be moderator, Taiga HU-C1.3 ref 9574)`,
    `${PERMISSIONS} (L66-72: canEditTagsAndTitles, canCloseQuestions, canMarkDuplicates, canHideContent "hide and restore", canManageReports "list and resolve")`,
    `${PERMISSIONS} (L73-76: validate officially, lock, feature and assign moderators are staff/admin only)`,
    'tpi-community@c5b5acd:.../entities/CohortModeratorAssignmentEntity.java (L70-71, isActiveAt)',
    '2026-PIV-TPI-FE@21d20dc78:src/app/features/community/data-access/cohort-moderators.store.ts (L227-231, statusOf: revoked, expired, active)',
    OWNER,
  ],
  firstResponse: ['defined by the module team, 2026-11-04'],
  forums: [
    'tpi-community@c9db6df0:src/main/java/ar/edu/utn/frc/tup/p4/community/forums',
    '2026-PIV-TPI-FE:src/app/features/community/pages/feed-page/feed-page.component.html (forum list actions: + Nuevo foro, Ordenar foros, archivar, restaurar, eliminar)',
    'defined by the module team, 2026-11-08',
  ],
  validation: [
    `${PERMISSIONS} (canValidateOfficially: staff/admin only)`,
    '2026-PIV-TPI-FE:src/app/features/community/pages/thread-page/thread-page.component.html (button Validar / Quitar validación, badge Validada por el docente)',
    'defined by the module team, 2026-11-08',
  ],
};
