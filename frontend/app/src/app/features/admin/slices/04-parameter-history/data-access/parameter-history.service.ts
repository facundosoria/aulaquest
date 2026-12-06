import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { skipCaseConversion } from '../../../../../core/interceptors/case-converter.interceptor';

import { ParameterHistoryEntry } from './parameter-history.model';

/** Builds the history endpoint of a parameter, or `undefined` when there is no key yet. */
export function buildHistoryUrl(key: string): string | undefined {
  return key ? `/backoffice/parameters/${encodeURIComponent(key)}/history` : undefined;
}

/**
 * A history entry as Backoffice `ParameterHistoryResponseDto` sends it, read without the case
 * converter: `previous_value`, `changed_by` and `changed_at` are snake_case, the rest camelCase.
 * A new snake_case field of the DTO must be added here and mapped in `toHistoryEntry`.
 */
interface WireHistoryEntry {
  version: number;
  value: unknown;
  previous_value: unknown;
  reason: string;
  changed_by: string;
  changed_at: string;
}

function toHistoryEntry(entry: WireHistoryEntry): ParameterHistoryEntry {
  return {
    version: entry.version,
    value: entry.value,
    previousValue: entry.previous_value,
    reason: entry.reason,
    changedBy: entry.changed_by,
    changedAt: entry.changed_at,
  };
}

/**
 * Data-access service for the change history of a parameter (Slice 04, HU01).
 *
 * The endpoint returns a plain JSON array (no `ApiResponse` envelope). The names of the authors
 * are not read here: the page resolves them one id at a time with `UserLookupService`.
 * Resources must be created from an injection context.
 */
@Injectable({ providedIn: 'root' })
export class ParameterHistoryService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Reactive query for the history of a parameter. Re-fetches whenever `key`
   * changes and stays idle while it is empty.
   *
   * Skips the case converter like the catalog does, so `value` and `previousValue` keep their
   * keys as stored (PAR-12 `initial_lives`) and match what the catalog and the update use.
   */
  historyResource(key: () => string): HttpResourceRef<ParameterHistoryEntry[] | undefined> {
    return this.httpService.resource<ParameterHistoryEntry[]>(
      () => {
        const url = buildHistoryUrl(key());
        // Both screens that read it tell a failure themselves, so no global toast repeats it.
        return url ? { url, context: skipCaseConversion().set(SKIP_ERROR_TOAST, true) } : undefined;
      },
      { parse: raw => (Array.isArray(raw) ? (raw as WireHistoryEntry[]).map(toHistoryEntry) : []) },
    );
  }
}
