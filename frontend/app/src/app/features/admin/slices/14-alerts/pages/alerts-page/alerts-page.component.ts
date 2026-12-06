import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericSkeleton,
  GenericTabItem,
  GenericTabs,
  GenericTitle,
  GenericSubtitle,
} from '@2026-p4-fe/ui';

import { PAGE_SIZE, persistedPageSize } from '../../../../../../core/pagination';
import { valueOr } from '../../../../../../core/http';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { pollEvery } from '../../../../../../core/utils/poll-every';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import { generateIdempotencyKey } from '../../../02-parameter-mutation/data-access/idempotency-key';
import {
  Alert,
  AlertPage,
  AlertPageQuery,
  AlertNotificationRequest,
  AlertStatus,
  AlertThreshold,
  AlertThresholdRequest,
  CourseStudent,
  CARDS_DEFAULT_PAGE_SIZE,
  DEFAULT_PAGE_SIZE,
  ManualAlert,
  ManualAlertRequest,
} from '../../data-access/alerts.models';
import { backofficeErrorStatus, backofficeErrorText } from '../../../08-resilience-error-api';
import { AlertsService } from '../../data-access/alerts.service';
import { ActiveAlertsListComponent } from '../../ui/active-alerts-list/active-alerts-list.component';
import { AlertNotifyModalComponent } from '../../ui/alert-notify-modal/alert-notify-modal.component';
import { AlertThresholdModalComponent } from '../../ui/alert-threshold-modal/alert-threshold-modal.component';
import { AlertThresholdTableComponent } from '../../ui/alert-threshold-table/alert-threshold-table.component';
import { ManualAlertDrawerComponent } from '../../ui/manual-alert-drawer/manual-alert-drawer.component';
import { ManualAlertsListComponent } from '../../ui/manual-alerts-list/manual-alerts-list.component';
import { ALERTS_HELP_TOPICS } from '../../help-topics';

/** How often the alerts page silently reads the visible window and counters (5 minutes). */
export const ALERTS_POLL_INTERVAL_MS = 5 * 60 * 1000;

/**
 * Smart Container page component for managing alert thresholds and monitoring
 * active alerts in the Backoffice (HU14, Task 14-T3). Restricted to ADMIN.
 */
@Component({
  selector: 'app-alerts-page',
  standalone: true,
  imports: [
    GenericSubtitle,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericSkeleton,
    GenericTabs,
    GenericTitle,
    HelpHintComponent,
    ActiveAlertsListComponent,
    AlertNotifyModalComponent,
    AlertThresholdModalComponent,
    AlertThresholdTableComponent,
    ManualAlertDrawerComponent,
    ManualAlertsListComponent,
    TPipe,
  ],
  templateUrl: './alerts-page.component.html',
  styleUrl: './alerts-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  // The page owns the lookups, so the names it has read live as long as the page does.
  providers: [CourseLookupService, UserLookupService],
})
export class AlertsPageComponent {
  private readonly destroyRef = inject(DestroyRef);
  private readonly alertsList = viewChild(ActiveAlertsListComponent);
  private readonly manualList = viewChild(ManualAlertsListComponent);
  readonly alertToDelete = signal<Alert | null>(null);
  readonly isDeleteAlertOpen = signal(false);
  readonly isDeletingAlert = signal(false);
  private readonly alertsService = inject(AlertsService);
  private readonly i18n = inject(I18nPort);
  private readonly userLookup = inject(UserLookupService);

  /**
   * Whether the account may see the thresholds. Backoffice answers even their list only with
   * `backoffice.alerts.write`, so without it the thresholds tab is not offered and never read.
   */
  readonly canManageThresholds = inject(PermissionsService).can('manageAlertThresholds');

  /** Names the courses of the thresholds and the alerts, which come with ids only. */
  protected readonly courses = inject(CourseLookupService);

  protected readonly help = ALERTS_HELP_TOPICS;

  /**
   * Tab asked by the link (`?tab=alerts`), so the overview's "Alertas abiertas" and its attention
   * queue open the list of alerts instead of the thresholds the page opens on for an ADMIN.
   */
  readonly tab = input<string | undefined>(undefined);

  /**
   * Active tab: thresholds, threshold alerts or manual alerts. It starts on the tab of the link
   * when it is one this account may open, otherwise on thresholds (or alerts without them).
   */
  readonly activeTab = linkedSignal<string | undefined, 'thresholds' | 'alerts' | 'manual'>({
    source: this.tab,
    computation: asked => {
      if (asked === 'alerts' || asked === 'manual') {
        return asked;
      }
      return this.canManageThresholds ? 'thresholds' : 'alerts';
    },
  });

  /**
   * Tabs of the page. The alerts tab lists every alert, the inactive ones too, so it is not called
   * "active alerts"; its count is the alerts that are still active.
   */
  readonly tabs = computed<GenericTabItem[]>(() => {
    // t() does not read the language signal: reading it here re-labels the tabs on a switch.
    this.i18n.lang();
    const tabs: GenericTabItem[] = [
      {
        id: 'thresholds',
        label: this.i18n.t('admin.alerts.tabs.thresholds'),
        count: this.thresholds().length,
      },
      {
        id: 'alerts',
        label: this.i18n.t('admin.alerts.tabs.alerts'),
        count: this.activeAlertsCount(),
      },
      {
        id: 'manual',
        label: this.i18n.t('admin.alerts.manual.list.tab'),
        count: this.summary()?.manualAlerts,
      },
    ];
    return this.canManageThresholds ? tabs : tabs.filter(tab => tab.id !== 'thresholds');
  });

  /** Filter by alert status (null = all). */
  readonly statusFilter = signal<AlertStatus | null>(null);

  /**
   * The thresholds are read the first time their tab opens and stay read: turning the resource off
   * again would leave it idle, drop its value and show 0 in the tab count.
   */
  private readonly thresholdsOpened = linkedSignal<boolean, boolean>({
    source: () => this.activeTab() === 'thresholds',
    computation: (isOpen, previous) => isOpen || (previous?.value ?? false),
  });

  /** Reactive resources. The course filter of the alerts tab narrows the list on the client. */
  readonly thresholdsResource = this.alertsService.thresholdsResource(
    undefined,
    computed(() => this.canManageThresholds && this.thresholdsOpened()),
  );
  readonly alertQuery = signal<AlertPageQuery>(
    { page: 0, size: CARDS_DEFAULT_PAGE_SIZE, status: 'ACTIVE' },
    {
      equal: (a, b) =>
        a.page === b.page &&
        a.size === b.size &&
        a.status === b.status &&
        a.indicator === b.indicator &&
        a.sort === b.sort &&
        a.courseId === b.courseId &&
        Boolean(a.platform) === Boolean(b.platform) &&
        (a.q ?? '') === (b.q ?? '') &&
        Boolean(a.globalMatch) === Boolean(b.globalMatch) &&
        (a.indicators?.length ?? 0) === (b.indicators?.length ?? 0) &&
        (a.courses?.length ?? 0) === (b.courses?.length ?? 0),
    },
  );
  readonly activeCardsPageSize = signal<number>(CARDS_DEFAULT_PAGE_SIZE);
  readonly activeListPageSize = signal<number>(DEFAULT_PAGE_SIZE);
  readonly manualPage = signal(0);
  readonly manualPageSize = persistedPageSize(PAGE_SIZE.list, 'admin.alerts.manual');
  /**
   * Backend order of the manual history picked with a column arrow; none is newest first. It
   * starts over with the tab: the table is rebuilt when the tab comes back, and the kit cannot draw
   * an arrow it was not given.
   */
  readonly manualSort = linkedSignal<string, string | undefined>({
    source: this.activeTab,
    computation: () => undefined,
  });
  readonly alertsResource = this.alertsService.alertsPage(
    this.alertQuery,
    computed(() => this.activeTab() === 'alerts'),
  );
  readonly manualQuery = computed<AlertPageQuery>(() => ({
    page: this.manualPage(),
    size: this.manualPageSize(),
    sort: this.manualSort(),
  }));
  readonly manualAlertsResource = this.alertsService.manualAlertsPage(
    this.manualQuery,
    computed(() => this.activeTab() === 'manual'),
  );
  readonly summaryResource = this.alertsService.summaryResource();
  readonly summary = computed(() =>
    this.summaryResource.hasValue() ? this.summaryResource.value() : undefined,
  );

  /**
   * What the alerts on screen belong to: the tab, the page size and the filters, never the order
   * or the window. A string, so a header sort or a page leaves it equal and only a filter changes it.
   */
  private readonly alertsScope = computed<string | undefined>(() => {
    if (this.activeTab() !== 'alerts') return undefined;
    const { status, courseId, platform, q, indicator } = this.alertQuery();
    return JSON.stringify([status, courseId, Boolean(platform), q ?? '', indicator]);
  });

  /**
   * The last page read of each history, kept for the tab on screen. A new query (a header sort, a
   * page) resets the resource's value while it loads; showing nothing then would rebuild the
   * table, and with it the sorted header and the focus. The tab leaving drops it, and so does a
   * filter (or the page size): the rows of another filter, with their notify and delete actions,
   * never sit under the new one.
   */
  private readonly lastAlertsRead = signal<
    { readonly scope: string; readonly page: AlertPage<Alert> } | undefined
  >(undefined);
  private readonly lastManualPage = linkedSignal<boolean, AlertPage<ManualAlert> | undefined>({
    source: () => this.activeTab() === 'manual',
    computation: () => undefined,
  });

  /**
   * The page to show: the one just read, or the last one while the next is on its way. After a
   * failure nothing is held, so the old rows never pass for the current ones.
   */
  private readonly alertsPage = computed<AlertPage<Alert> | undefined>(() => {
    if (this.alertsResource.hasValue()) return this.alertsResource.value();
    if (!this.alertsResource.isLoading()) return undefined;
    const last = this.lastAlertsRead();
    return last?.scope === this.alertsScope() ? last?.page : undefined;
  });
  private readonly manualPageRead = computed<AlertPage<ManualAlert> | undefined>(() => {
    if (this.manualAlertsResource.hasValue()) return this.manualAlertsResource.value();
    return this.manualAlertsResource.isLoading() ? this.lastManualPage() : undefined;
  });

  readonly alertsTotal = computed(() => this.alertsPage()?.totalElements ?? 0);
  readonly manualTotal = computed(() => this.manualPageRead()?.totalElements ?? 0);

  /** Thresholds list */
  // value() throws while a resource is in error (Angular 22): read it only when there is one.
  readonly thresholds = computed<AlertThreshold[]>(() =>
    this.thresholdsResource.hasValue() ? this.thresholdsResource.value() : [],
  );

  /** Alerts list */
  readonly alerts = computed<Alert[]>(() => this.alertsPage()?.content ?? []);

  /** Manual alerts already sent (#11865), newest first. */
  readonly manualAlerts = computed<ManualAlert[]>(() => this.manualPageRead()?.content ?? []);

  /** Who wrote each manual alert, by user id: the list never shows the id. */
  readonly manualAlertAuthors = computed<ReadonlyMap<string, string>>(() => {
    const users = this.userLookup.users();
    const names = new Map<string, string>();
    for (const alert of this.manualAlerts()) {
      const user = users.get(alert.createdBy);
      const name = user ? `${user.firstNames} ${user.lastNames}`.trim() : '';
      if (name) {
        names.set(alert.createdBy, name);
      }
    }
    return names;
  });

  /**
   * Whether the page has nothing to show yet. A read that runs again over data already on screen
   * (the 5-second refresh, a reload after saving) does not count: the tab stays as it is, and so
   * does an open form.
   */
  readonly isLoading = computed(
    () =>
      this.activeTab() === 'thresholds' &&
      this.thresholdsResource.isLoading() &&
      !this.thresholdsResource.hasValue(),
  );

  /** Mutation in progress */
  readonly isMutating = signal<boolean>(false);

  /** Modal control */
  readonly isModalOpen = signal<boolean>(false);
  readonly selectedThreshold = signal<AlertThreshold | null>(null);

  /** Delete confirmation modal control */
  readonly isDeleteModalOpen = signal<boolean>(false);
  readonly thresholdToDelete = signal<AlertThreshold | null>(null);

  /** Student notification modal control (HU23 / S3-30) */
  readonly isNotifyModalOpen = signal<boolean>(false);
  readonly alertToNotify = signal<Alert | null>(null);
  readonly isNotifying = signal<boolean>(false);

  /** Error feedback */
  readonly feedbackError = signal<string | null>(null);

  /** Success feedback */
  readonly feedbackSuccess = signal<string | null>(null);

  /** Manual alert deletion: the confirmation and the request in flight. */
  readonly manualAlertToDelete = signal<ManualAlert | null>(null);
  readonly isDeleteManualAlertOpen = signal(false);
  readonly isDeletingManualAlert = signal(false);

  /** Manual alert drawer (#11865). */
  readonly isManualAlertOpen = signal(false);
  readonly isSendingManualAlert = signal(false);
  readonly manualAlertError = signal<string | null>(null);
  /** Course picked in the drawer; its students load as soon as it changes. */
  readonly manualAlertCourse = signal('');
  /** One key per drawer session: a retry of the same alert is a replay, not a second send. */
  private manualAlertKey = '';

  readonly courseStudentsResource = this.alertsService.courseStudentsResource(
    this.manualAlertCourse,
  );
  /**
   * The students the read returned; none while it failed. The drawer is always mounted and
   * value() throws then, which would keep its "Reintentar" from showing.
   */
  private readonly courseStudents = computed(
    () => valueOr(this.courseStudentsResource, undefined)?.students ?? [],
  );

  /** Students of the picked course by name, in alphabetical order; never by id. */
  readonly manualAlertStudents = computed<CourseStudent[]>(() => {
    const users = this.userLookup.users();
    const unnamed = this.i18n.t('admin.alerts.manual.unnamedStudent');
    return this.courseStudents()
      .map(student => {
        const user = users.get(student.studentId);
        const name = user ? `${user.firstNames} ${user.lastNames}`.trim() : '';
        return { id: student.studentId, name: name || unnamed };
      })
      .sort((a, b) => a.name.localeCompare(b.name));
  });

  /** Total active alerts count */
  readonly activeAlertsCount = computed(() => this.summary()?.activeAlerts);

  constructor() {
    // A course is shown by its name: ask for the name of each one the page lists.
    effect(() => {
      const ids = [
        ...this.thresholds().map(threshold => threshold.courseId),
        ...this.alerts().map(alert => alert.courseId),
        ...this.manualAlerts().map(alert => alert.courseId),
      ].filter((id): id is string => !!id);
      this.courses.request(ids);
    });
    // The drawer lists the students by name: ask for the names of the picked course.
    effect(() => {
      this.userLookup.request(this.courseStudents().map(student => student.studentId));
    });
    // The manual alerts list names their authors.
    effect(() => this.userLookup.request(this.manualAlerts().map(alert => alert.createdBy)));
    // Remember the page of every successful read, for the loads that follow.
    effect(() => {
      const scope = this.alertsScope();
      if (scope === undefined) {
        this.lastAlertsRead.set(undefined);
      } else if (this.alertsResource.hasValue()) {
        this.lastAlertsRead.set({ scope, page: this.alertsResource.value() });
      }
    });
    effect(() => {
      if (this.manualAlertsResource.hasValue()) {
        this.lastManualPage.set(this.manualAlertsResource.value());
      }
    });
    // A failed read holds nothing: the next load (a retry, the poll, a sort reset) must not bring
    // back the page read before the failure as if it were the current one.
    effect(() => {
      if (this.alertsResource.error()) this.lastAlertsRead.set(undefined);
    });
    effect(() => {
      if (this.manualAlertsResource.error()) this.lastManualPage.set(undefined);
    });
    effect(() => {
      if (this.manualAlertsResource.hasValue()) {
        const last = Math.max(0, Math.ceil(this.manualTotal() / this.manualPageSize()) - 1);
        if (this.manualPage() > last) this.manualPage.set(last);
      }
    });
    // The backend evaluates the thresholds on its own schedule: the page only reads the result
    // again, silently, so what the admin sees is always current. No button, no message.
    pollEvery(() => this.refreshVisible(), {
      intervalMs: ALERTS_POLL_INTERVAL_MS,
      isBusy: () =>
        this.isDeletingAlert() ||
        this.isDeletingManualAlert() ||
        this.summaryResource.isLoading() ||
        this.alertsResource.isLoading() ||
        this.manualAlertsResource.isLoading(),
    });
  }

  /**
   * Switches the visible tab.
   *
   * @param id id of the tab picked in the tab list.
   */
  selectTab(id: string): void {
    if ((id === 'thresholds' && this.canManageThresholds) || id === 'alerts' || id === 'manual') {
      this.feedbackError.set(null);
      this.feedbackSuccess.set(null);
      this.activeTab.set(id);
      if (id === 'thresholds') this.thresholdsResource.reload();
    }
  }

  openCreateModal(): void {
    if (!this.canManageThresholds) return;
    // The form opens beside the thresholds table, so that tab must be the visible one.
    this.activeTab.set('thresholds');
    this.selectedThreshold.set(null);
    this.feedbackError.set(null);
    this.isModalOpen.set(true);
  }

  openEditModal(threshold: AlertThreshold): void {
    this.selectedThreshold.set(threshold);
    this.feedbackError.set(null);
    this.isModalOpen.set(true);
  }

  closeModal(): void {
    this.isModalOpen.set(false);
    this.selectedThreshold.set(null);
  }

  saveThreshold(request: AlertThresholdRequest): void {
    this.isMutating.set(true);
    this.feedbackError.set(null);
    this.feedbackSuccess.set(null);

    const threshold = this.selectedThreshold();
    const action$ = threshold
      ? this.alertsService.updateThreshold(threshold.id, request)
      : this.alertsService.createThreshold(request);

    action$.subscribe({
      next: () => {
        this.isMutating.set(false);
        this.closeModal();
        this.feedbackSuccess.set(
          this.i18n.t(
            `admin.alerts.feedback.${threshold ? 'thresholdUpdated' : 'thresholdCreated'}`,
          ),
        );
        this.thresholdsResource.reload();
      },
      error: (err: unknown) => {
        this.isMutating.set(false);
        // The auth interceptor hands an ApiError, so the status is read from either shape.
        if (backofficeErrorStatus(err) === 409) {
          this.feedbackError.set(this.i18n.t('admin.alerts.feedback.duplicate'));
        } else {
          this.feedbackError.set(
            this.i18n.t('admin.alerts.feedback.saveFailed', {
              reason: backofficeErrorText(err, this.i18n).message,
            }),
          );
        }
      },
    });
  }

  requestDeleteThreshold(threshold: AlertThreshold): void {
    this.thresholdToDelete.set(threshold);
    this.isDeleteModalOpen.set(true);
  }

  requestDeleteAlert(alert: Alert): void {
    if (this.isDeletingAlert()) return;
    this.feedbackError.set(null);
    this.feedbackSuccess.set(null);
    this.alertToDelete.set(alert);
    this.isDeleteAlertOpen.set(true);
  }

  cancelDeleteAlert(): void {
    this.isDeleteAlertOpen.set(false);
    this.alertToDelete.set(null);
  }

  confirmDeleteAlert(): void {
    const alert = this.alertToDelete();
    if (!alert || this.isDeletingAlert()) return;
    this.cancelDeleteAlert();
    this.isDeletingAlert.set(true);
    this.feedbackError.set(null);
    this.feedbackSuccess.set(null);
    this.alertsService
      .deleteAlert(alert.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.finishAlertDeletion(),
        error: (error: unknown) => {
          // Another administrator may have already removed the same alert.
          if (backofficeErrorStatus(error) === 404) {
            this.finishAlertDeletion();
            return;
          }
          this.isDeletingAlert.set(false);
          this.alertsList()?.focusResults();
          if (this.activeTab() === 'alerts') {
            this.feedbackError.set(this.i18n.t('admin.alerts.feedback.alertDeleteFailed'));
          }
        },
      });
  }

  private finishAlertDeletion(): void {
    this.isDeletingAlert.set(false);
    this.alertsList()?.focusResults();
    if (this.activeTab() === 'alerts') {
      this.feedbackSuccess.set(this.i18n.t('admin.alerts.feedback.alertDeleted'));
    }
    this.alertsResource.reload();
    this.summaryResource.reload();
  }

  /**
   * A column arrow of the manual alerts: the backend sorts the whole history by it, so the list
   * starts again on its first page.
   */
  setManualSort(sort: string): void {
    this.manualSort.set(sort);
    this.manualPage.set(0);
  }

  /**
   * "Reintentar" of the manual alerts. The failed read replaced the table with a callout, so the
   * table comes back without its sorted header: the order starts over with the new read.
   */
  retryManualAlerts(): void {
    if (this.manualSort() !== undefined) {
      // The query changes, so the resource reads again by itself.
      this.manualSort.set(undefined);
      return;
    }
    this.manualAlertsResource.reload();
  }

  requestDeleteManualAlert(alert: ManualAlert): void {
    if (this.isDeletingManualAlert()) return;
    this.feedbackError.set(null);
    this.feedbackSuccess.set(null);
    this.manualAlertToDelete.set(alert);
    this.isDeleteManualAlertOpen.set(true);
  }

  cancelDeleteManualAlert(): void {
    this.isDeleteManualAlertOpen.set(false);
    this.manualAlertToDelete.set(null);
  }

  confirmDeleteManualAlert(): void {
    const alert = this.manualAlertToDelete();
    if (!alert || this.isDeletingManualAlert()) return;
    this.cancelDeleteManualAlert();
    this.isDeletingManualAlert.set(true);
    this.feedbackError.set(null);
    this.feedbackSuccess.set(null);
    this.alertsService
      .deleteManualAlert(alert.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.finishManualAlertDeletion(),
        error: (error: unknown) => {
          // Another administrator may have already removed the same alert.
          if (backofficeErrorStatus(error) === 404) {
            this.finishManualAlertDeletion();
            return;
          }
          this.isDeletingManualAlert.set(false);
          this.manualList()?.focusResults();
          if (this.activeTab() === 'manual') {
            this.feedbackError.set(this.i18n.t('admin.alerts.manual.feedback.deleteFailed'));
          }
        },
      });
  }

  private finishManualAlertDeletion(): void {
    this.isDeletingManualAlert.set(false);
    this.manualList()?.focusResults();
    if (this.activeTab() === 'manual') {
      this.feedbackSuccess.set(this.i18n.t('admin.alerts.manual.feedback.deleted'));
    }
    // The page clamps itself when the removed alert was the only one of the last page.
    this.manualAlertsResource.reload();
    this.summaryResource.reload();
  }

  cancelDeleteThreshold(): void {
    this.isDeleteModalOpen.set(false);
    this.thresholdToDelete.set(null);
  }

  confirmDeleteThreshold(): void {
    const threshold = this.thresholdToDelete();
    if (!threshold) {
      return;
    }

    this.isMutating.set(true);
    this.feedbackError.set(null);
    this.feedbackSuccess.set(null);

    this.alertsService.deleteThreshold(threshold.id).subscribe({
      next: () => {
        this.isMutating.set(false);
        this.cancelDeleteThreshold();
        this.feedbackSuccess.set(this.i18n.t('admin.alerts.feedback.thresholdDeleted'));
        this.thresholdsResource.reload();
      },
      error: (err: unknown) => {
        this.isMutating.set(false);
        this.feedbackError.set(
          this.i18n.t('admin.alerts.feedback.deleteFailed', {
            reason: backofficeErrorText(err, this.i18n).message,
          }),
        );
      },
    });
  }

  openNotifyModal(alert: Alert): void {
    if (this.isDeletingAlert()) return;
    this.alertToNotify.set(alert);
    this.feedbackError.set(null);
    this.feedbackSuccess.set(null);
    this.isNotifyModalOpen.set(true);
  }

  closeNotifyModal(): void {
    this.isNotifyModalOpen.set(false);
    this.alertToNotify.set(null);
    // A failed send was told inside the modal: it does not outlive it on the page.
    this.feedbackError.set(null);
  }

  confirmNotification(request: AlertNotificationRequest): void {
    const alert = this.alertToNotify();
    if (!alert) {
      return;
    }

    this.isNotifying.set(true);
    this.feedbackError.set(null);
    this.feedbackSuccess.set(null);

    this.alertsService.notifyAlert(alert.id, request).subscribe({
      next: () => {
        this.isNotifying.set(false);
        this.closeNotifyModal();
        this.feedbackSuccess.set(this.i18n.t('admin.alerts.feedback.notifySent'));
        this.alertsResource.reload();
      },
      error: () => {
        this.isNotifying.set(false);
        this.feedbackError.set(this.i18n.t('admin.alerts.feedback.notifyFailed'));
      },
    });
  }

  openManualAlert(): void {
    this.manualAlertKey = generateIdempotencyKey();
    this.manualAlertCourse.set('');
    this.manualAlertError.set(null);
    this.feedbackSuccess.set(null);
    this.isManualAlertOpen.set(true);
  }

  closeManualAlert(): void {
    this.isManualAlertOpen.set(false);
    this.manualAlertError.set(null);
  }

  sendManualAlert(request: ManualAlertRequest): void {
    this.isSendingManualAlert.set(true);
    this.manualAlertError.set(null);

    this.alertsService.createManualAlert(request, this.manualAlertKey).subscribe({
      next: alert => {
        this.isSendingManualAlert.set(false);
        this.isManualAlertOpen.set(false);
        this.feedbackSuccess.set(
          this.i18n.t('admin.alerts.manual.sent', { count: alert.noticesCount }),
        );
        // The new alert is listed in its own tab: show it there.
        this.activeTab.set('manual');
        this.manualPage.set(0);
        this.manualAlertsResource.reload();
        this.summaryResource.reload();
      },
      error: (err: unknown) => {
        this.isSendingManualAlert.set(false);
        // The auth interceptor hands an ApiError, so the status is read from either shape.
        const forbidden = backofficeErrorStatus(err) === 403;
        this.manualAlertError.set(
          this.i18n.t(`admin.alerts.manual.errors.${forbidden ? 'forbidden' : 'send'}`),
        );
      },
    });
  }

  /** Poll counters and the visible window, never configuration or hidden histories. */
  refreshVisible(): void {
    this.summaryResource.reload();
    if (this.activeTab() === 'alerts') this.alertsResource.reload();
    if (this.activeTab() === 'manual') this.manualAlertsResource.reload();
  }
}
