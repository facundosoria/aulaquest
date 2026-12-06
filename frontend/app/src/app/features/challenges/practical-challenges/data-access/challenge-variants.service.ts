import { HttpContext } from '@angular/common/http';
import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';

import { Observable, Subscription, catchError, map, of, switchMap, timer } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import {
  ChallengeProvisioningStatusResponse,
  PracticalChallengeResponse,
} from './challenge-authoring.models';
import {
  provisioningRetryEndpoint,
  provisioningStatusEndpoint,
} from './challenge-authoring.service';
import { challengeEndpoint } from './practical-challenges.service';
import {
  ChallengeVariant,
  ChallengeVariantRow,
  VariantErrorKind,
  VariantProvisioningDetail,
  VariantsLoadState,
} from './challenge-variants.models';
import {
  buildVariantRows,
  effectiveStatus,
  normalizeVariantName,
  PROVISIONING_MAX_POLLS,
  provisioningPollDelayMs,
  toProvisioningDetail,
  variantErrorKind,
} from './challenge-variants.rules';

/**
 * Endpoint of the variant pool of a practical challenge. It answers for any row of the pool: the
 * base first, then the variants in creation order. Adding a variant (POST) uses the same path.
 * @param challengeId id of a row of the pool
 * @returns the pool endpoint
 */
export const variantsEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/variants`;

const quietContext = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/**
 * The variant pool of the selected base challenge: the rows, adding a variant, retrying a FAILED
 * one, and following the provisioning of every row that is still being created.
 *
 * Pool reads and writes are local to this service, not to the editor's challenge. Polling reads the
 * status of each variant id on its own, so the editor's selected challenge and its poller are not
 * touched. Each poll is a bounded loop (1 s, backing off to 3 s) that stops on READY or FAILED, or
 * when the selection changes or the page calls {@link select} with no id.
 */
@Injectable({ providedIn: 'root' })
export class ChallengeVariantsService {
  private readonly httpService = inject(HttpGenericService);
  private readonly challengeId = signal<string | undefined>(undefined);
  private readonly details = signal<ReadonlyMap<string, VariantProvisioningDetail>>(new Map());
  private readonly createdRows = signal<readonly ChallengeVariant[]>([]);
  private readonly watches = new Map<string, Subscription>();

  /** True while the add request is in flight. */
  readonly creating = signal(false);
  /** Id of the variant whose retry is in flight. */
  readonly retryingId = signal<string | null>(null);
  /** Id of the variant whose removal is in flight. */
  readonly removingId = signal<string | null>(null);
  /** Kind of the last failed add or retry, shown by the panel. */
  readonly actionError = signal<VariantErrorKind | null>(null);
  /** Id of the row an add just created: the panel moves focus to it once. */
  readonly focusRowId = signal<string | null>(null);

  /** The pool rows of the selected challenge, as the backend lists them. */
  readonly list = this.httpService.resource<ChallengeVariant[]>(() => {
    const id = this.challengeId();
    return id ? { url: variantsEndpoint(id), context: quietContext() } : undefined;
  });

  /** Rows the panel shows: the listed ones, then any row added in this session that the list lacks. */
  readonly rows = computed<ChallengeVariantRow[]>(() => {
    if (!this.challengeId()) return [];
    const listed = this.list.hasValue() ? (this.list.value() ?? []) : [];
    const known = new Set(listed.map(row => row.id));
    const added = this.createdRows().filter(row => !known.has(row.id));
    return buildVariantRows([...listed, ...added], this.details());
  });

  /** The base row, or undefined while the pool is not loaded. */
  readonly baseRow = computed(() => this.rows().find(row => row.isBase));

  /**
   * Whether the selected challenge is the base of its pool. A variant's own editor reads the same
   * pool, but its id is not the base row, so the variants tab stays hidden there.
   */
  readonly isBaseSelected = computed(() => {
    const base = this.baseRow();
    return base !== undefined && base.id === this.challengeId();
  });

  /**
   * Whether the selected challenge is a variant of another one: the pool is loaded and its base row
   * is a different challenge. False while the pool loads, so nothing is hidden before it is known.
   */
  readonly isVariantSelected = computed(() => {
    const base = this.baseRow();
    return base !== undefined && base.id !== this.challengeId();
  });

  /** Load state of the pool list for the panel. */
  readonly loadState = computed<VariantsLoadState>(() => {
    if (!this.challengeId()) return 'idle';
    const error = this.list.error();
    if (error) return httpStatusOf(error) === 404 ? 'not-found' : 'error';
    return this.list.hasValue() ? 'ready' : 'loading';
  });

  /** Follows the rows the list reports: each PROVISIONING row is polled, each FAILED one is read once. */
  private readonly followListedRows = effect(() => {
    if (!this.list.hasValue()) return;
    const listed = this.list.value() ?? [];
    untracked(() => this.followRows(listed));
  });

  /**
   * Selects the base challenge whose pool is shown, or none. Changing it stops every poll of the
   * previous selection.
   * @param challengeId id of the base challenge, or undefined to stop following
   */
  select(challengeId: string | undefined): void {
    if (challengeId === this.challengeId()) return;
    this.stopWatches();
    this.challengeId.set(challengeId);
    this.details.set(new Map());
    this.createdRows.set([]);
    this.creating.set(false);
    this.retryingId.set(null);
    this.actionError.set(null);
    this.focusRowId.set(null);
  }

  /** Reads the pool again. */
  reload(): void {
    this.list.reload();
  }

  /**
   * Adds a variant to the selected base. The backend answers 201 with the new variant still
   * PROVISIONING; the row appears at once and its status is polled until it settles.
   * @param name optional name to identify the variant; no body is sent without one
   */
  createVariant(name?: string): void {
    const baseId = this.challengeId();
    if (!baseId || this.creating()) return;
    this.creating.set(true);
    this.actionError.set(null);
    const variantName = normalizeVariantName(name);
    this.httpService
      .post<PracticalChallengeResponse, { name: string } | null>(
        variantsEndpoint(baseId),
        variantName ? { name: variantName } : null,
        { context: quietContext() },
      )
      .subscribe({
        next: created => {
          if (baseId !== this.challengeId()) return;
          this.creating.set(false);
          this.createdRows.update(rows => [
            ...rows,
            {
              id: created.id,
              challengeId: baseId,
              provisioningStatus: 'PROVISIONING',
              name: variantName,
              creationDatetime: new Date().toISOString(),
            },
          ]);
          this.recordDetail(created.id, {
            status: 'PROVISIONING',
            retryable: false,
            errorCode: null,
          });
          this.focusRowId.set(created.id);
          this.watchProvisioning(created.id);
        },
        error: (error: unknown) => {
          if (baseId !== this.challengeId()) return;
          this.creating.set(false);
          this.actionError.set(variantErrorKind(error));
        },
      });
  }

  /**
   * Asks the backend to retry the repository creation of a FAILED variant. Only offered when the
   * status read said it is retryable.
   * @param variantId id of the variant row
   */
  retryVariant(variantId: string): void {
    const baseId = this.challengeId();
    if (!baseId || this.retryingId()) return;
    this.retryingId.set(variantId);
    this.actionError.set(null);
    this.httpService
      .post<ChallengeProvisioningStatusResponse, null>(provisioningRetryEndpoint(variantId), null, {
        context: quietContext(),
      })
      .subscribe({
        next: response => {
          if (baseId !== this.challengeId()) return;
          this.retryingId.set(null);
          const detail = toProvisioningDetail(response);
          this.recordDetail(variantId, detail);
          this.followStatus(variantId, detail.status);
        },
        error: (error: unknown) => {
          if (baseId !== this.challengeId()) return;
          this.retryingId.set(null);
          // 409: the row already moved on (no longer FAILED), so the real state is read again.
          if (httpStatusOf(error) === 409) {
            this.watchProvisioning(variantId);
            return;
          }
          this.actionError.set(variantErrorKind(error));
        },
      });
  }

  /**
   * Logically removes a FAILED variant from the pool and reloads the list. The row stays on the
   * backend for audit; the pool stops listing it.
   * @param variantId id of the variant row
   */
  removeVariant(variantId: string): void {
    const baseId = this.challengeId();
    if (!baseId || this.removingId()) return;
    this.removingId.set(variantId);
    this.actionError.set(null);
    this.httpService
      .delete<void>(`${variantsEndpoint(baseId)}/${encodeURIComponent(variantId)}`, {
        context: quietContext(),
      })
      .subscribe({
        next: () => {
          if (baseId !== this.challengeId()) return;
          this.removingId.set(null);
          this.createdRows.update(rows => rows.filter(row => row.id !== variantId));
          this.list.reload();
        },
        error: (error: unknown) => {
          if (baseId !== this.challengeId()) return;
          this.removingId.set(null);
          this.actionError.set(variantErrorKind(error));
        },
      });
  }

  private followRows(listed: readonly ChallengeVariant[]): void {
    for (const row of listed) {
      const known = this.details().get(row.id);
      const status = known?.status ?? effectiveStatus(row.provisioningStatus);
      if (status === 'PROVISIONING') {
        this.watchProvisioning(row.id);
      } else if (status === 'FAILED' && !known) {
        this.readOnce(row.id);
      }
    }
  }

  private followStatus(variantId: string, status: VariantProvisioningDetail['status']): void {
    if (status === 'PROVISIONING') {
      this.watchProvisioning(variantId);
    } else if (status === 'READY') {
      this.list.reload();
    }
  }

  /**
   * Polls the status of one variant until it is READY or FAILED. A transient failure keeps the poll
   * going with the same backoff; a 404 or 403 ends it as FAILED, since the row cannot be read.
   * @param variantId id of the variant row
   */
  private watchProvisioning(variantId: string): void {
    if (this.watches.has(variantId)) return;
    const watch = new Subscription();
    this.watches.set(variantId, watch);
    const poll = (attempt: number): void => {
      if (attempt >= PROVISIONING_MAX_POLLS) {
        // Gives up quietly: the row stays as it is and a pool reload follows it again.
        this.watches.delete(variantId);
        return;
      }
      watch.add(
        timer(provisioningPollDelayMs(attempt))
          .pipe(switchMap(() => this.readStatus(variantId)))
          .subscribe(detail => {
            if (detail === null || detail.status === 'PROVISIONING') {
              if (detail) this.recordDetail(variantId, detail);
              poll(attempt + 1);
              return;
            }
            this.recordDetail(variantId, detail);
            this.watches.delete(variantId);
            if (detail.status === 'READY') this.list.reload();
          }),
      );
    };
    poll(0);
  }

  private readOnce(variantId: string): void {
    this.readStatus(variantId).subscribe(detail => {
      if (detail) this.recordDetail(variantId, detail);
    });
  }

  /**
   * One read of a variant's provisioning status. Emits null for a transient failure, so the caller
   * keeps waiting; a 404 or 403 becomes a FAILED detail that cannot be retried.
   * @param variantId id of the variant row
   * @returns the detail, or null when the read failed transiently
   */
  private readStatus(variantId: string): Observable<VariantProvisioningDetail | null> {
    return this.httpService
      .get<ChallengeProvisioningStatusResponse>(provisioningStatusEndpoint(variantId), {
        context: quietContext(),
      })
      .pipe(
        map((response): VariantProvisioningDetail | null => toProvisioningDetail(response)),
        catchError((error: unknown) => {
          const status = httpStatusOf(error);
          if (status === 404 || status === 403) {
            return of<VariantProvisioningDetail | null>({
              status: 'FAILED',
              retryable: false,
              errorCode: status === 404 ? 'not-found' : 'access-denied',
            });
          }
          return of<VariantProvisioningDetail | null>(null);
        }),
      );
  }

  private recordDetail(variantId: string, detail: VariantProvisioningDetail): void {
    this.details.update(current => new Map(current).set(variantId, detail));
  }

  private stopWatches(): void {
    for (const watch of this.watches.values()) {
      watch.unsubscribe();
    }
    this.watches.clear();
  }
}
