import { HttpResourceRef } from '@angular/common/http';
import { Injectable, ResourceStatus, computed, inject } from '@angular/core';

import { API } from '../../../../../core/config/api.config';
import { HttpGenericService, withSkipErrorToast } from '../../../../../core/http';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { RequestLike } from '../../../../../core/utils/block-state';

import { WhitelistRequestPageResponse } from '../../../data-access/admin-users.model';
import { ALERTS_ENDPOINT, Alert, AlertPage } from '../../14-alerts/data-access/alerts.models';
import { sourceNeedsAttention } from '../../06-ingestion-monitor/data-access/ingestion-guidance';
import {
  ALL_HISTORY_FROM,
  IngestionOverview,
  IngestionSourceOverview,
} from '../../06-ingestion-monitor/data-access/ingestion-monitor.model';
import { buildOverviewRequest } from '../../06-ingestion-monitor/data-access/ingestion-monitor.service';
import { LoadedRequest, lastLoaded, sessionScope } from './when-allowed';

/** Most open alerts one request carries: the backend caps a page at 100. */
const ACTIVE_ALERTS_PAGE_SIZE = 100;

/** Pages read after the first one; with it the banner reads up to 1000 open alerts. */
const ACTIVE_ALERTS_EXTRA_PAGES = 9;

const activeAlertsUrl = (page: number): string =>
  `${ALERTS_ENDPOINT}/paged?status=ACTIVE&page=${page}&size=${ACTIVE_ALERTS_PAGE_SIZE}`;

/** What the overview needs from the open alerts, whatever number of pages they come in. */
export interface ActiveAlertsRequest extends RequestLike, LoadedRequest<AlertPage<Alert>> {
  status(): ResourceStatus;
  reload(): boolean;
}

/**
 * Platform health signals the Backoffice shows twice: as counters in its navigation and as the
 * blocks of the overview. It is provided by the shell, so both read one request instead of two.
 *
 * The overview reads them again every minute, so a failed reload is routine: the last data that
 * loaded fine stays on screen (and in the counters) until a later read succeeds.
 *
 * The alerts counter reads the open alerts of the organization, which Backoffice answers only to
 * the organization-wide view (`editGlobalConfig`): anyone else gets a 403 without a course, so for
 * them there is no counter. The sources need `backoffice.ingestion.read`: they are the ingestion
 * overview the data monitor opens on (the whole history), so the overview, the navigation counter
 * and the monitor show the same states and flag the same sources.
 *
 * Both permissions follow the capability snapshot, which arrives after the shell is built and can
 * change while it is open. So the requests exist from the start and stay idle while their
 * permission does not hold: a grant that arrives later starts them, a revoked one stops them and
 * drops what they had loaded, and a new account or organization starts over.
 */
@Injectable()
export class BackofficeStatusService {
  private readonly http = inject(HttpGenericService);
  private readonly permissions = inject(PermissionsService);
  private readonly session = sessionScope(inject(TokenStoreService));

  private readonly canReadHealth = computed(
    () => this.permissions.can('viewAlerts') && this.permissions.can('editGlobalConfig'),
  );
  private readonly canReadFreshness = computed(() =>
    this.permissions.can('followSourcesFreshness'),
  );

  /** First page of the open alerts; its total says how many more pages the rest needs. */
  private readonly firstAlertsPage: HttpResourceRef<AlertPage<Alert> | undefined> =
    this.http.resource<AlertPage<Alert>>(() => {
      this.session();
      // A background read: the banner keeps the last known state when it fails, so no toast.
      return this.canReadHealth() ? withSkipErrorToast(activeAlertsUrl(0)) : undefined;
    });

  /** How many pages after the first one the open alerts need, as far as the first page says. */
  private readonly extraAlertPages = computed(() => {
    if (!this.firstAlertsPage.hasValue()) return 0;
    const pages = Math.ceil(this.firstAlertsPage.value().totalElements / ACTIVE_ALERTS_PAGE_SIZE);
    return Math.min(Math.max(pages - 1, 0), ACTIVE_ALERTS_EXTRA_PAGES);
  });

  /** The pages after the first one: each stays idle until the first page says it is needed. */
  private readonly nextAlertsPages: HttpResourceRef<AlertPage<Alert> | undefined>[] = Array.from(
    { length: ACTIVE_ALERTS_EXTRA_PAGES },
    (_, index) =>
      this.http.resource<AlertPage<Alert>>(() => {
        this.session();
        return this.canReadHealth() && index < this.extraAlertPages()
          ? withSkipErrorToast(activeAlertsUrl(index + 1))
          : undefined;
      }),
  );

  /** Every page the open alerts need right now, the first one included. */
  private readonly alertPages = computed(() => [
    this.firstAlertsPage,
    ...this.nextAlertsPages.slice(0, this.extraAlertPages()),
  ]);

  /**
   * Whether every page the open alerts need has settled in the same round: it has a value and is
   * not being read again. A resource keeps its previous value while it reloads, so `hasValue()`
   * alone would let the pages that already answered mix with the ones of the last round that have
   * not, and a list shifted by a new alert would lose the ones that moved between pages.
   */
  private readonly allAlertPagesLoaded = computed(() =>
    this.alertPages().every(page => page.hasValue() && !page.isLoading()),
  );

  /**
   * Open alerts, newest first, read from the paged route (`GET /backoffice/reports/alerts/paged
   * ?status=ACTIVE`) a page of 100 at a time; idle while the person may not read them. The route
   * has the same permission as the flat list it replaces, which the backend deprecated
   * (tpi-backoffice#381).
   *
   * The pages after the first one start together once its total says they are needed. The request
   * only has a value when all of them have settled in the same round, so while one is still being
   * read, or if one fails, the last complete list stays on screen instead of a cut or mixed one.
   * `status()` is the one of the first page.
   *
   * shortcut: at most `ACTIVE_ALERTS_EXTRA_PAGES + 1` pages (1000 alerts); past that the list
   * keeps the newest ones and `activeAlertOverflow` says how many are missing. Nothing on the
   * backend bounds the open alerts more tightly than thresholds times courses.
   */
  readonly activeAlerts: ActiveAlertsRequest = {
    status: () => this.firstAlertsPage.status(),
    error: () =>
      this.alertPages()
        .find(page => page.error())
        ?.error(),
    isLoading: () => this.alertPages().some(page => page.isLoading()),
    hasValue: () => this.allAlertPagesLoaded(),
    value: () => {
      if (!this.allAlertPagesLoaded()) return undefined;
      const first = this.firstAlertsPage.value();
      const content = this.alertPages().flatMap(page => page.value()?.content ?? []);
      // The backend orders by date only, so an alert can show up on two pages if the list moved.
      const unique = new Map(content.map((alert): [string, Alert] => [alert.id, alert]));
      return first && { ...first, content: [...unique.values()] };
    },
    reload: () => {
      this.nextAlertsPages.forEach(page => page.reload());
      return this.firstAlertsPage.reload();
    },
  };

  /**
   * The ingestion overview of the whole history (`GET /ingestion/overview?all=true`), the period the
   * data monitor opens on; idle while the person may not read it.
   */
  readonly freshness: HttpResourceRef<IngestionOverview | undefined> =
    this.http.resource<IngestionOverview>(() => {
      this.session();
      return this.canReadFreshness()
        ? withSkipErrorToast(buildOverviewRequest(ALL_HISTORY_FROM))
        : undefined;
    });

  private readonly canReadWhitelist = computed(() => this.permissions.can('manageWhitelist'));

  /** First page of the pending access requests, only to read their total; idle without permission. */
  readonly pendingWhitelist: HttpResourceRef<WhitelistRequestPageResponse | undefined> =
    this.http.resource<WhitelistRequestPageResponse>(() => {
      this.session();
      return this.canReadWhitelist()
        ? withSkipErrorToast(`${API.whitelistRequestsPaged}?status=PENDING&page=0&size=1`)
        : undefined;
    });

  private readonly lastPendingWhitelist = lastLoaded(
    () => this.pendingWhitelist,
    () => (this.canReadWhitelist() ? this.session() : null),
  );

  private readonly lastAlerts = lastLoaded(
    () => this.activeAlerts,
    () => (this.canReadHealth() ? this.session() : null),
  );

  private readonly lastSources = lastLoaded(
    () => this.freshness,
    () => (this.canReadFreshness() ? this.session() : null),
  );

  /** Whether the alerts loaded at least once (a later failed reload keeps them). */
  readonly hasAlerts = computed(() => this.lastAlerts() !== undefined);

  /** Whether the sources loaded at least once (a later failed reload keeps them). */
  readonly hasSources = computed(() => this.lastSources() !== undefined);

  /**
   * Open alerts of the last read that worked, newest first; empty until the first one does. It is
   * all of them up to 1000, and the newest ones past that (see `activeAlertOverflow`).
   */
  readonly alerts = computed<Alert[]>(() => this.lastAlerts()?.content ?? []);

  /** Sources of the last read that worked, as the monitor lists them; empty until one does. */
  readonly sources = computed<IngestionSourceOverview[]>(() => this.lastSources()?.sources ?? []);

  /** Sources the Backoffice ingests: a disabled one is off on purpose and is not counted. */
  readonly watchedSourceCount = computed(
    () => this.sources().filter(source => source.status !== 'DISABLED').length,
  );

  /** Number of open alerts: the total the backend counts, not how many of them were read. */
  readonly activeAlertCount = computed(() => this.lastAlerts()?.totalElements ?? 0);

  /** Open alerts the banner could not read, the oldest ones: 0 unless there are more than 1000. */
  readonly activeAlertOverflow = computed(() =>
    Math.max(0, this.activeAlertCount() - this.alerts().length),
  );

  /** Sources the data monitor flags: failing or disconnected (`sourceNeedsAttention`). */
  readonly sourcesNeedingAttention = computed(
    () => this.sources().filter(sourceNeedsAttention).length,
  );

  /** Number of access requests waiting for review, from the last read that worked. */
  readonly pendingWhitelistCount = computed(() => this.lastPendingWhitelist()?.totalElements ?? 0);

  /** Whether any of the requests is in flight. */
  readonly loading = computed(() => this.activeAlerts.isLoading() || this.freshness.isLoading());

  /** Whether any of the requests failed. */
  readonly failed = computed(
    () => Boolean(this.activeAlerts.error()) || Boolean(this.freshness.error()),
  );

  /** Whether a reload failed while older data stays on screen. */
  readonly refreshFailed = computed(
    () =>
      (this.hasAlerts() && Boolean(this.activeAlerts.error())) ||
      (this.canReadFreshness() && this.hasSources() && Boolean(this.freshness.error())),
  );

  /** Reloads only the alerts used by the attention queue. */
  reloadAlerts(): void {
    this.activeAlerts.reload();
  }

  /** Reloads the pending access requests counter, e.g. after one is approved or rejected. */
  reloadPendingWhitelist(): void {
    this.pendingWhitelist.reload();
  }

  /** Reloads every signal; a request still in flight ignores it, so reads never pile up. */
  reload(): void {
    this.reloadAlerts();
    this.freshness.reload();
    this.reloadPendingWhitelist();
  }
}
