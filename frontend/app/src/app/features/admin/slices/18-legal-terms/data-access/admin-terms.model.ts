import { LangCode } from '../../../../../core/i18n';
import { Role } from '../../../../../core/models/auth.model';

/** Content in every locale the admin filled in; only the fallback locale is mandatory. */
export type LocalizedText = Partial<Record<LangCode, string>>;

export type AdminTermsVersionStatus = 'DRAFT' | 'SCHEDULED' | 'ACTIVE' | 'RETIRED';

export type AdminTermsSections = Record<Role, LocalizedText>;

/** One terms version as the admin endpoints see it: every locale and role at once. */
export interface AdminTermsVersion {
  id: string;
  versionCode?: string;
  status: AdminTermsVersionStatus;
  sections: AdminTermsSections;
  changeSummary: LocalizedText;
  effectiveFrom: string | null;
  enforcementDate: string | null;
  createdAt?: string;
  /** When it last changed: its content, or its schedule. Equal to `createdAt` until then. */
  updatedAt?: string;
  retiredAt?: string | null;
}

/** Body of `POST`/`PATCH /admin/legal/terms-versions(/{id})`. */
export interface AdminTermsVersionRequest {
  /** Optional public identifier on POST (a draft can get it when it is scheduled); absent on PATCH. */
  versionCode?: string;
  sections: AdminTermsSections;
  changeSummary: LocalizedText;
}

/** Body of `POST /admin/legal/terms-versions/{id}/schedule`. */
export interface ScheduleTermsVersionRequest {
  /** ISO instant (UTC) — converted from the admin's local date/time at the edge. */
  effectiveFrom: string;
  /** ISO instant (UTC), or null/omitted when this version should never block. */
  enforcementDate?: string | null;
  /** The code the version goes out under; needed when the draft has none yet. */
  versionCode?: string;
}

export interface LegalSettings {
  minDaysBetweenVersions: number;
  fallbackLocale: LangCode;
}

/** `409` of `.../schedule` when the cooldown (DEC-T05) has not elapsed yet. */
export interface ScheduleCooldownError {
  nextAllowedDate: string;
}

/** Builds an empty per-role section map, one empty `LocalizedText` per role. */
export function emptySections(): AdminTermsSections {
  return { STUDENT: {}, PROFESSOR: {}, GESTOR: {}, ADMIN: {} };
}

/** What a row of the terms audit log says happened (versions are the admins', acceptances the people's). */
export type TermsAuditAction =
  | 'VERSION_DRAFT_CREATED'
  | 'VERSION_DRAFT_EDITED'
  | 'VERSION_DRAFT_DELETED'
  | 'VERSION_SCHEDULED'
  | 'VERSION_SCHEDULE_CANCELLED'
  | 'VERSION_ACTIVATED'
  | 'VERSION_RETIRED'
  | 'ACCEPTED'
  | 'ACCEPTED_EARLY'
  | 'REVOKED'
  | 'EARLY_ACCEPTANCE_WITHDRAWN'
  | 'EARLY_ACCEPTANCE_VOIDED'
  | 'REJECTED';

/** Every action, in the order the filter offers them. */
export const TERMS_AUDIT_ACTIONS: readonly TermsAuditAction[] = [
  'VERSION_DRAFT_CREATED',
  'VERSION_DRAFT_EDITED',
  'VERSION_DRAFT_DELETED',
  'VERSION_SCHEDULED',
  'VERSION_SCHEDULE_CANCELLED',
  'VERSION_ACTIVATED',
  'VERSION_RETIRED',
  'ACCEPTED',
  'ACCEPTED_EARLY',
  'REVOKED',
  'EARLY_ACCEPTANCE_WITHDRAWN',
  'EARLY_ACCEPTANCE_VOIDED',
  'REJECTED',
];

/** Who is behind a row: an admin, a person acting on their own acceptance, or the platform. */
export type TermsAuditActorType = 'ADMIN' | 'USER' | 'SYSTEM';

/** A person named in the audit log; name and email are missing once the account is gone. */
export interface TermsAuditPerson {
  id: string;
  name: string | null;
  email: string | null;
}

/** One row of `GET /admin/legal/terms-audit`. Read-only: the log cannot be changed from anywhere. */
export interface TermsAuditEntry {
  id: string;
  occurredAt: string;
  action: TermsAuditAction;
  actorType: TermsAuditActorType;
  actor: TermsAuditPerson | null;
  /** The account the event is about, for acceptances. */
  user: TermsAuditPerson | null;
  versionId: string | null;
  versionCode: string | null;
  details: string | null;
}

export interface TermsAuditPage {
  content: TermsAuditEntry[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** What the admin typed in the audit filters; an empty text means "no filter on that". */
export interface TermsAuditFilters {
  action: TermsAuditAction | '';
  version: string;
  user: string;
  /** Rows that concern someone who has this role today. */
  role: Role | '';
  /** `YYYY-MM-DD`, from the start of that day (local time, the day the date field shows). */
  from: string;
  /** `YYYY-MM-DD`, up to the end of that day (local time, the day the date field shows). */
  to: string;
}

export const NO_AUDIT_FILTERS: TermsAuditFilters = {
  action: '',
  version: '',
  user: '',
  role: '',
  from: '',
  to: '',
};
