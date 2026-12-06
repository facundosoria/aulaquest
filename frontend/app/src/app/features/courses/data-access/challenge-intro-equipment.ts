import type { BackendEquipSelectionItem } from '../../accounting/data-access/accounting-http/backend-accounting.dto';

/** Equipment the intro backpack asks the page to store. */
export interface EquipmentSaveRequest {
  /** Matches the request with its answer. */
  id: number;
  courseId: string;
  items: readonly BackendEquipSelectionItem[];
}

/** What the page answers once the equipment was stored, partly refused or failed. */
export interface EquipmentSaveResult {
  id: number;
  courseId: string;
  /** Whether every item was accepted. */
  accepted: boolean;
  /** Translation key of the refusal or the failure; absent when the save went through. */
  errorKey: string | null;
}
