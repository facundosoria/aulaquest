import { Injectable, inject } from '@angular/core';
import { HttpContext, HttpResourceRef, HttpResourceRequest } from '@angular/common/http';

import { EMPTY, Observable, expand, last, map, of } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { skipCaseConversion } from '../../../../../core/interceptors/case-converter.interceptor';

import {
  AUDIT_EXPORT_PAGE_SIZE,
  AUDIT_PAGE_SIZE,
  AuditEntry,
  AuditExport,
  AuditFilters,
  AuditPage,
  AuditQuery,
  MAX_EXPORT_ROWS,
} from './admin-audit.models';
import { toAuditPage } from './audit-wire';
import { ReportExportAuditFilters } from '../../07-admin-dashboard-shell/services/report-export.models';

/**
 * Backoffice endpoint of the administrative audit history (PR BE #37).
 * Relative to `environment.apiUrl`: `HttpGenericService` resolves it to
 * `/api/backoffice/audit`, the Gateway route of backoffice-service.
 */
export const AUDIT_URL = '/backoffice/audit';

/** A `datetime-local` value has minute precision: `to` covers its whole minute. */
const LAST_MILLISECOND_OF_MINUTE = 59_999;

/** Records read so far by an export, and where the next page starts. */
interface ExportProgress {
  entries: AuditEntry[];
  /** Offset of the next page; `null` once the history ended. */
  nextOffset: number | null;
}

/**
 * Data-access service of the administrative audit screen (S2, HU03).
 *
 * The endpoint returns `{ items, total, next_offset }` without an `ApiResponse`
 * envelope. The resource must be created from an injection context, e.g. a
 * component field initializer.
 *
 * Why `skipCaseConversion()` stays here: the endpoint IS snake_case-native, so
 * this is not the camelCase-native opt-out that `snake-case-wire-angular` asks
 * to remove. It is the other case that skill keeps: `payload`, `old_value` and
 * `new_value` are stored data (`max_lives`, `initialLives`, `param_key`), and
 * an audit trail must show their keys as they were stored (S3-17). The global
 * interceptor would camelize them, and its `preserveChildKeysFor` keeps only
 * the direct children of an object, not nested JSON. So both reads opt out,
 * visibly and per call, and `toAuditPage` maps the structural wire names
 * (`event_id`, `next_offset`, `entity_type`…) one by one.
 *
 * Skipping the converter also leaves the error body in snake_case: today
 * `describeAuditError` reads only `status`, but a compound field of the error
 * (e.g. `retry_after`) has to be read by its wire name.
 */
@Injectable({ providedIn: 'root' })
export class AdminAuditService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Reactive query of one page; re-fetches whenever the filters or the offset change. Without a
   * query (the filters are not known yet) it asks nothing.
   */
  auditResource(query: () => AuditQuery | undefined): HttpResourceRef<AuditPage | undefined> {
    return this.httpService.resource<AuditPage>(
      (): HttpResourceRequest | undefined => {
        const current = query();
        return current && buildAuditRequest(current);
      },
      { parse: toAuditPage },
    );
  }

  /**
   * Reads every record that matches the filters, page by page, for an export
   * (FX-02). It stops at {@link MAX_EXPORT_ROWS} records, or when the backend
   * offers no further page or a next offset that does not move forward.
   *
   * @param filters filters the ADMIN applied on the screen
   * @param sort order the ADMIN picked on a header, so the file keeps the order on screen
   * @returns the records in that order (newest first without one), and whether the cap cut them short
   */
  fetchForExport(filters: AuditFilters, sort?: string): Observable<AuditExport> {
    const start: ExportProgress = { entries: [], nextOffset: 0 };
    return of(start).pipe(
      expand(progress =>
        progress.nextOffset === null || progress.entries.length >= MAX_EXPORT_ROWS
          ? EMPTY
          : this.readExportPage(filters, progress, sort),
      ),
      last(),
      map(progress => ({
        entries: progress.entries.slice(0, MAX_EXPORT_ROWS),
        truncated: progress.entries.length > MAX_EXPORT_ROWS || progress.nextOffset !== null,
      })),
    );
  }

  /** Reads the next page of an export and adds it to the progress. */
  private readExportPage(
    filters: AuditFilters,
    progress: ExportProgress,
    sort?: string,
  ): Observable<ExportProgress> {
    const offset = progress.nextOffset ?? 0;
    return this.httpService
      .get<unknown>(AUDIT_URL, {
        params: buildAuditParams({ filters, offset, sort }, AUDIT_EXPORT_PAGE_SIZE),
        context: auditContext(),
      })
      .pipe(
        map(toAuditPage),
        map(page => {
          const next = page.nextOffset ?? null;
          return {
            entries: [...progress.entries, ...(page.items ?? [])],
            // A next offset that does not move forward would loop forever: treat it as the end.
            nextOffset: next !== null && next > offset ? next : null,
          };
        }),
      );
  }
}

/**
 * Builds the request for `GET /backoffice/audit`: empty filters are omitted
 * and local dates are sent as ISO-8601 instants in UTC, as the backend expects.
 */
export function buildAuditRequest(query: AuditQuery): HttpResourceRequest {
  return {
    url: AUDIT_URL,
    params: buildAuditParams(query, query.pageSize ?? AUDIT_PAGE_SIZE),
    context: auditContext(),
  };
}

/**
 * Context of every audit read: no case conversion (see `AdminAuditService`) and no global toast,
 * because the screen tells the failure itself, with `describeAuditError`.
 */
function auditContext(): HttpContext {
  return skipCaseConversion().set(SKIP_ERROR_TOAST, true);
}

/**
 * Query parameters of `GET /backoffice/audit` for one page of the given size.
 *
 * @param query applied filters and page offset
 * @param limit page size, between 1 and 100
 */
export function buildAuditParams(
  { filters, offset, sort }: AuditQuery,
  limit: number,
): Record<string, string | number> {
  const params: Record<string, string | number> = { limit, offset };
  addText(params, 'resource', filters.resource);
  addText(params, 'q', filters.q ?? '');
  addText(params, 'sort', sort ?? '');
  addText(params, 'actorId', filters.actorId);
  addText(params, 'eventType', filters.eventType);
  addText(params, 'entityType', filters.entityType ?? '');
  addText(params, 'courseId', filters.courseId ?? '');
  addInstant(params, 'from', toIsoInstant(filters.from));
  // "Hasta 23:59" means the whole minute: without this, events between
  // 23:59:00.001 and 23:59:59.999 were silently left out.
  addInstant(params, 'to', toIsoInstant(filters.to, true));
  return params;
}

/**
 * Filters of the PDF export job (#11866), from the filters applied on screen: the same bounds the
 * query sends, so the file holds the rows of the table. An empty filter is left out.
 *
 * @param filters filters the ADMIN applied on the screen
 * @param sort order the ADMIN picked, when set
 * @returns the filters of the export request
 */
export function toExportFilters(filters: AuditFilters, sort?: string): ReportExportAuditFilters {
  const exportFilters: ReportExportAuditFilters = {};
  const entityType = (filters.entityType ?? '')
    .split(',')
    .map(type => type.trim())
    .filter(type => type !== '');
  const courseId = filters.courseId?.trim();
  const q = filters.q?.trim();
  const order = sort?.trim();
  if (entityType.length > 0) {
    exportFilters.entity_type = entityType;
  }
  if (courseId) {
    exportFilters.course_id = courseId;
  }
  if (q) {
    exportFilters.q = q;
  }
  if (order) {
    exportFilters.sort = order;
  }
  const resource = filters.resource.trim();
  const actorId = filters.actorId.trim();
  const eventType = filters.eventType
    .split(',')
    .map(type => type.trim())
    .filter(type => type !== '');
  const from = toIsoInstant(filters.from);
  const to = toIsoInstant(filters.to, true);
  if (resource) {
    exportFilters.resource = resource;
  }
  if (actorId) {
    exportFilters.actorId = actorId;
  }
  if (eventType.length > 0) {
    exportFilters.eventType = eventType;
  }
  if (from) {
    exportFilters.from = from;
  }
  if (to) {
    exportFilters.to = to;
  }
  return exportFilters;
}

/**
 * Converts a `datetime-local` value (local time) into an ISO-8601 UTC instant.
 * With `endOfMinute`, it returns the last millisecond of that minute, so an
 * upper bound includes the whole minute the ADMIN picked.
 * Returns `null` for an empty or unparseable value.
 */
export function toIsoInstant(localDateTime: string, endOfMinute = false): string | null {
  if (localDateTime.trim() === '') {
    return null;
  }
  const date = new Date(localDateTime);
  if (Number.isNaN(date.getTime())) {
    return null;
  }
  if (endOfMinute) {
    date.setSeconds(0, 0);
    date.setTime(date.getTime() + LAST_MILLISECOND_OF_MINUTE);
  }
  return date.toISOString();
}

function addText(params: Record<string, string | number>, name: string, value: string): void {
  const trimmed = value.trim();
  if (trimmed !== '') {
    params[name] = trimmed;
  }
}

function addInstant(
  params: Record<string, string | number>,
  name: string,
  instant: string | null,
): void {
  if (instant !== null) {
    params[name] = instant;
  }
}
