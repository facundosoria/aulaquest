import { I18nPort } from '../../../../../core/i18n';
import { auditFieldLabel } from './audit-diff.labels';
import { csvSafe, personLabel } from './audit-entry.view';
import { UserAuditEntry } from './users-audit.models';
import { userAuditAction, userAuditOutcome, userAuditSubject } from './users-audit.view';

/** i18n prefix of the users and access texts. */
const USERS_KEYS = 'admin.backoffice.audit.users';

/** Columns whose code is named by an existing dictionary, by kind of record (or any kind). */
const CODE_KEYS: Readonly<Record<string, string>> = {
  account_status: 'admin.usersList.status',
  'STAFF_INVITATION:state': 'admin.whitelist.invitationStates',
  'WHITELIST_REQUEST:status': 'admin.whitelist.status',
};

/** Names read so far and whether more are on their way. */
export interface UserAuditNaming {
  names: ReadonlyMap<string, string>;
  resolving: boolean;
}

/** The module of a record ("Cuentas", "Lista blanca"); an unknown kind as it came. */
export function userAuditKindLabel(i18n: I18nPort, kind: string): string {
  const key = `${USERS_KEYS}.kinds.${kind}`;
  return i18n.has(key) ? i18n.t(key) : kind;
}

/** The record an entry is about; a settings row, which has no name, by its module. */
export function userAuditSubjectLabel(i18n: I18nPort, entry: UserAuditEntry): string {
  return userAuditSubject(entry) || userAuditKindLabel(i18n, entry.entityType);
}

/**
 * A stored code by the name the rest of the Backoffice gives it (`REVOKED` → "Revocada"), or null
 * when no dictionary names it.
 *
 * @param i18n translations
 * @param kind kind of record the column belongs to
 * @param field stored column name
 * @param code stored value
 */
export function userAuditCodeLabel(
  i18n: I18nPort,
  kind: string,
  field: string,
  code: string,
): string | null {
  const prefix = CODE_KEYS[`${kind}:${field}`] ?? CODE_KEYS[field];
  const key = `${prefix}.${code}`;
  return prefix !== undefined && i18n.has(key) ? i18n.t(key) : null;
}

/**
 * The type of event, with its concrete result when it is recorded: "Actualización de estado:
 * Revocada", "Creación: Enviada"; else the action alone ("Actualización de rol").
 *
 * @param i18n translations
 * @param entry audit entry
 */
export function userAuditActionLabel(i18n: I18nPort, entry: UserAuditEntry): string {
  const action = i18n.t(`${USERS_KEYS}.actions.${userAuditAction(entry)}`);
  const outcome = userAuditOutcome(entry);
  if (outcome === null) {
    return action;
  }
  const result =
    userAuditCodeLabel(i18n, entry.entityType, outcome.field, outcome.code) ?? outcome.code;
  return i18n.t(`${USERS_KEYS}.actionWithResult`, { action, result });
}

/**
 * Who wrote the state: the person by name (never the account id); a service, said to be one so an
 * automatic write is not read as a person or as an unknown author; else that it was not identified.
 *
 * @param i18n translations
 * @param entry audit entry
 * @param naming names read so far
 */
export function userAuditActorLabel(
  i18n: I18nPort,
  entry: UserAuditEntry,
  naming: UserAuditNaming,
): string {
  if (entry.actorUser) {
    return personLabel(entry.actorUser, naming.names, {
      unnamed: i18n.t('admin.backoffice.audit.table.unnamedPerson'),
      resolving: naming.resolving,
    });
  }
  return entry.actorService
    ? i18n.t(`${USERS_KEYS}.actor.service`, { name: entry.actorService })
    : i18n.t(`${USERS_KEYS}.actor.noActor`);
}

/** One users and access entry flattened for the CSV export: the texts the table shows. */
export type UserAuditExportRow = Record<string, unknown> & {
  changedAt: string;
  actor: string;
  action: string;
  kind: string;
  subject: string;
  /** Names of the columns that changed, e.g. "Rol, Estado de la cuenta". */
  changes: string;
};

/**
 * One row of the users and access CSV: when, who, what happened, module, record and the columns
 * that changed, every person named and every text made safe for a spreadsheet.
 *
 * @param i18n translations
 * @param entry audit entry
 * @param naming names read so far
 * @param changedAt the moment, already formatted as the table shows it
 */
export function toUserAuditExportRow(
  i18n: I18nPort,
  entry: UserAuditEntry,
  naming: UserAuditNaming,
  changedAt: string,
): UserAuditExportRow {
  const row = toUserAuditRowTexts(i18n, entry, naming, changedAt);
  const text = (value: string): string => csvSafe(value) as string;
  return {
    changedAt: row.changedAt,
    actor: text(row.actor),
    action: text(row.action),
    kind: text(row.kind),
    subject: text(row.subject),
    changes: text(row.changes),
  };
}

/**
 * The texts of one users and access entry as the table shows them, without the spreadsheet
 * escaping of the CSV: the rows the Backoffice prints in the PDF.
 *
 * @param i18n translations
 * @param entry audit entry
 * @param naming names read so far
 * @param changedAt the moment, already formatted as the table shows it
 */
export function toUserAuditRowTexts(
  i18n: I18nPort,
  entry: UserAuditEntry,
  naming: UserAuditNaming,
  changedAt: string,
): UserAuditExportRow {
  return {
    changedAt,
    actor: userAuditActorLabel(i18n, entry, naming),
    action: userAuditActionLabel(i18n, entry),
    kind: userAuditKindLabel(i18n, entry.entityType),
    subject: userAuditSubjectLabel(i18n, entry),
    changes: (entry.changedFields ?? []).map(field => auditFieldLabel(i18n, field)).join(', '),
  };
}
