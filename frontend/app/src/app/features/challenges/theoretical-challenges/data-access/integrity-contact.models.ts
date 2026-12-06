/** HU117: the longest message the professor can send to the student, the same cap as the back. */
export const INTEGRITY_CONTACT_MAX_LENGTH = 500;

/** Local query state, independent of whether a contact mutation succeeded. */
export interface IntegrityContactHistoryState {
  readonly status: 'idle' | 'loading' | 'loaded' | 'error';
  readonly items: readonly IntegrityContactHistoryItem[];
  readonly hasSnapshot: boolean;
}

/** The states an integrity alert can be in (HU113, HU117). */
export type IntegrityContactFlagStatus = 'OPEN' | 'CONTACTED' | 'DISMISSED' | 'CONFIRMED';

/**
 * The part of an integrity alert this flow needs: its id and the state the back last reported. The status
 * is a plain string, as the review list sends it; the form only compares it with DISMISSED and CONFIRMED.
 */
export interface IntegrityContactFlag {
  flagId: string;
  status: string;
}

/** One contact in the history of an alert, oldest first (HU117). The history does not say if the notification left. */
export interface IntegrityContactHistoryItem {
  contactId: string;
  actorId: string;
  message: string;
  contactedAt: string;
}

/** The body the professor sends (HU117). The back reads `message` as the student's text. */
export interface IntegrityContactRequest {
  message: string;
}

/**
 * The acknowledgement of a contact (HU117). `notified` is false when the contact was recorded but the
 * notification did not leave (the notices are switched off, or the student id is not valid).
 */
export interface IntegrityContactResponse {
  contactId: string;
  flagStatus: IntegrityContactFlagStatus;
  notified: boolean;
}
