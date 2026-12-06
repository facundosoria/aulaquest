import { Injectable, ResourceRef, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { map, type Observable } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../../core/http';
import { ACCOUNTING_ENDPOINTS } from '../../../../accounting/data-access/accounting-http/accounting-endpoints';
import type { BackendCoinsMovement } from '../../../../accounting/data-access/accounting-http/backend-accounting.dto';
import type {
  CoinGrantEntriesPage,
  CoinGrantEntryDto,
  CoinGrantOrganizationPolicy,
  CoinGrantVoidRequest,
  CoinGrantsAuditQuery,
} from './coin-grants-audit.models';

/**
 * Reads the manual coin adjustments of the organization for the audit tab. Quiet: the tab tells a
 * failure in its own region, with the filters still in reach.
 */
@Injectable({ providedIn: 'root' })
export class CoinGrantsAuditService {
  private readonly http = inject(HttpGenericService);

  /** One page of entries, newest first; asks again whenever the query changes. */
  entriesResource(
    query: () => CoinGrantsAuditQuery | undefined,
  ): ResourceRef<CoinGrantEntriesPage | undefined> {
    return rxResource({
      params: query,
      stream: ({ params }) =>
        this.http.get<CoinGrantEntriesPage>(ACCOUNTING_ENDPOINTS.organizationCoinGrantEntries(), {
          params: wireParams(params),
          context: skipErrorToast(),
        }),
    });
  }

  /**
   * What the ADMIN may adjust in the organization and whether they may void. Read once per tab.
   */
  organizationPolicyResource(): ResourceRef<CoinGrantOrganizationPolicy | undefined> {
    return rxResource({
      stream: () =>
        // error-toast-exempt: the policy only decides whether the buttons show; without it, they hide.
        this.http.get<CoinGrantOrganizationPolicy>(
          ACCOUNTING_ENDPOINTS.organizationCoinGrantPolicy(),
          { context: skipErrorToast() },
        ),
    });
  }

  /**
   * What the person who voided an entry wrote. Accounting keeps it as the description of the
   * compensating entry, which the history of the student (ADMIN) gives in full; it is found by its
   * id in a window around the moment of the void. Null when that entry is not there; nothing is
   * asked for an entry in force. Quiet: the detail says the reason could not be read.
   */
  voidReasonResource(
    entry: () => CoinGrantEntryDto | null,
  ): ResourceRef<string | null | undefined> {
    return rxResource({
      params: () => {
        const current = entry();
        return current?.voided && current.voidEntryId && current.voidedDatetime
          ? {
              courseId: current.courseId,
              studentId: current.studentId,
              voidEntryId: current.voidEntryId,
              at: new Date(current.voidedDatetime).getTime(),
            }
          : undefined;
      },
      stream: ({ params }) =>
        this.http
          .get<{ content: BackendCoinsMovement[] }>(
            ACCOUNTING_ENDPOINTS.studentCoinsMovements(params.courseId, params.studentId),
            {
              params: {
                page: 0,
                size: 100,
                from: new Date(params.at - VOID_LOOKUP_MARGIN_MS).toISOString(),
                to: new Date(params.at + VOID_LOOKUP_MARGIN_MS).toISOString(),
              },
              context: skipErrorToast(),
            },
          )
          .pipe(
            map(
              page =>
                page.content.find(movement => movement.id === params.voidEntryId)?.description ??
                null,
            ),
          ),
    });
  }

  /**
   * Voids one entry of a manual adjustment: Accounting writes a compensating entry and answers the
   * entry marked as voided. `201` the first time, `200` for a retry with the same void id. Quiet:
   * the detail tells every failure next to the entry.
   */
  voidEntry(
    entry: CoinGrantEntryDto,
    request: CoinGrantVoidRequest,
  ): Observable<CoinGrantEntryDto> {
    return this.http.post<CoinGrantEntryDto, CoinGrantVoidRequest>(
      ACCOUNTING_ENDPOINTS.voidCoinGrantEntry(entry.courseId, entry.ledgerEntryId),
      request,
      { context: skipErrorToast() },
    );
  }
}

/** How far around the void the history is read to find its entry: the clocks round differently. */
const VOID_LOOKUP_MARGIN_MS = 1000;

/** Query params in snake_case (the interceptor converts bodies, not params); empty ones left out. */
function wireParams(query: CoinGrantsAuditQuery): Record<string, string | number> {
  const params: Record<string, string | number> = { page: query.page, size: query.pageSize };
  const optional: [string, string][] = [
    ['course_id', query.courseId],
    ['requested_by', query.requestedBy],
    ['student_id', query.studentId],
    ['from', query.from],
    ['to', query.to],
  ];
  for (const [key, value] of optional) {
    if (value) params[key] = value;
  }
  return params;
}
