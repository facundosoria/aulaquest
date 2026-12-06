export interface ParameterHistoryEntry {
  version: number;
  value: unknown;
  previousValue: unknown;
  reason: string;
  changedBy: string;
  changedAt: string;
}

/** Name and email of an account, as the history shows them. */
export interface HistoryUser {
  fullName: string;
  /** Null when users-service does not show the email of that account to the caller. */
  email: string | null;
}

export interface HistoryAuthorInfo {
  displayName: string;
  email?: string;
  /** Job of a write made by the platform itself (`SYSTEM_ALIGN`); never the id of an account. */
  tooltip?: string;
}

/** A version of the history with its author already resolved for display. */
export interface HistoryVersionView extends ParameterHistoryEntry {
  author: HistoryAuthorInfo;
}
