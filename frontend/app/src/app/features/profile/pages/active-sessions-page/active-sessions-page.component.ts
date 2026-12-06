import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { Router } from '@angular/router';
import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericConfirmModal,
  GenericSearchField,
  GenericSkeleton,
  GenericTable,
  GenericTableAction,
  GenericTableCell,
  GenericTableColumn,
  GenericTablePaginationLabels,
  GenericTableRow,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { RegionalFormatService } from '../../../../core/format';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { ActiveSession } from '../../data-access/active-sessions.models';
import { ActiveSessionsService } from '../../data-access/active-sessions.service';
import { formatRelativeTime } from '../../../../core/format/relative-time';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { PROFILE_HELP_TOPICS } from '../../help-topics';

/** Back to the profile where the user came from: the security tab, scrolled to the sessions card. */
export const PROFILE_RETURN_URL = '/profile?tab=security&section=sessions';

/** Displays and manages the signed-in user's active sessions. */
@Component({
  selector: 'app-active-sessions-page',
  standalone: true,
  imports: [
    BackLinkComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericConfirmModal,
    GenericSearchField,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    GenericTitle,
    HelpHintComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './active-sessions-page.component.html',
  styleUrl: './active-sessions-page.component.css',
})
export class ActiveSessionsPageComponent {
  private readonly sessionsService = inject(ActiveSessionsService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly heading = viewChild<unknown, ElementRef<HTMLElement>>('heading', {
    read: ElementRef,
  });

  /** The `(i)` next to the page title explains the sessions; the one on the current row, that one. */
  protected readonly help = PROFILE_HELP_TOPICS;
  private readonly table = viewChild(GenericTable);

  protected readonly sessionsResource = this.sessionsService.activeSessionsResource();
  /** What is typed in the search field above the table; the table filters on the same text. */
  protected readonly search = signal('');
  /** Rows of the placeholder shown on the first load, in place of the table of other sessions. */
  protected readonly skeletonRows = [1, 2, 3, 4, 5];
  protected readonly closeConfirmOpen = signal(false);
  protected readonly selectedSession = signal<ActiveSession | null>(null);
  protected readonly closeAllRequested = signal(false);
  protected readonly closing = signal(false);

  protected readonly sessions = computed(() =>
    this.sessionsResource.hasValue() ? (this.sessionsResource.value() ?? []) : [],
  );
  protected readonly currentSession = computed(() =>
    this.sessions().find(session => session.current),
  );
  /** Everything but this device, most recently used first. */
  protected readonly otherSessions = computed(() =>
    this.sessions()
      .filter(session => !session.current)
      .sort((a, b) => Date.parse(b.lastUsedAt) - Date.parse(a.lastUsedAt)),
  );

  protected readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  /** The security tab of the profile, where the sessions are listed from. */
  protected readonly backTree = computed(() => this.router.parseUrl(PROFILE_RETURN_URL));
  private readonly headers = {
    device: this.i18n.translate('profile.sessions.device'),
    location: this.i18n.translate('profile.sessions.location'),
    lastUsed: this.i18n.translate('profile.sessions.lastUsedAt'),
  };

  /**
   * Dates go in the rows as ISO strings, which sort chronologically; the cell templates show
   * them formatted. Location is left out when no session has one: a column of "not available"
   * says nothing.
   */
  protected readonly columns = computed<GenericTableColumn[]>(() => {
    const withLocation = this.otherSessions().some(session =>
      [session.city, session.country].some(Boolean),
    );
    return [
      { key: 'device', header: this.headers.device(), width: '41%' },
      ...(withLocation ? [{ key: 'location', header: this.headers.location(), width: '27%' }] : []),
      { key: 'lastUsed', header: this.headers.lastUsed(), width: '19%' },
    ];
  });

  /** Closing a session sits in the ⋮ menu of each row, not as a button of its own. */
  protected readonly rowActions = computed<GenericTableAction[]>(() => [
    { id: 'close', label: this.i18n.t('profile.sessions.close'), danger: true },
  ]);

  protected readonly actionsHeader = this.i18n.translate('profile.sessions.actions');

  /** Texts of the built-in pager in the active language. */
  protected readonly paginationLabels = computed<GenericTablePaginationLabels>(() => {
    this.i18n.lang();
    const t = (key: string): string => this.i18n.t(`common.pagination.${key}`);
    return {
      noun: this.i18n.t('profile.sessions.noun'),
      showingLabel: t('showing'),
      ofLabel: t('of'),
      pageSizeLabel: t('pageSize'),
      navLabel: t('nav'),
      previousLabel: t('previous'),
      nextLabel: t('next'),
      pageLabel: t('page'),
    };
  });

  protected readonly rows = computed<GenericTableRow[]>(() => {
    const locale = this.i18n.locale();
    const now = Date.now();
    return this.otherSessions().map(session => ({
      id: session.id,
      device: this.sessionLabel(session),
      location: this.locationLabel(session),
      lastUsed: session.lastUsedAt,
      lastUsedRelative: formatRelativeTime(new Date(session.lastUsedAt), { locale, now }),
      lastUsedExact: this.formatDateTime(session.lastUsedAt),
    }));
  });

  protected sessionLabel(session: ActiveSession): string {
    return `${session.device} · ${session.browser}`;
  }

  protected locationLabel(session: ActiveSession): string {
    return (
      [session.city, session.country].filter(Boolean).join(', ') ||
      this.i18n.t('profile.sessions.locationUnavailable')
    );
  }

  protected formatDateTime(value: string | null | undefined): string {
    if (!value) return this.i18n.t('profile.sessions.noData');
    const date = new Date(value);
    if (date.getTime() <= 0 || Number.isNaN(date.getTime())) {
      return this.i18n.t('profile.sessions.noData');
    }
    return this.format.dateTime(value);
  }

  protected readonly closeDialogTitle = computed(() =>
    this.i18n.t(
      this.closeAllRequested()
        ? 'profile.sessions.confirmAllTitle'
        : 'profile.sessions.confirmOneTitle',
    ),
  );

  protected readonly closeDialogMessage = computed(() => {
    const selected = this.selectedSession();
    return selected
      ? this.i18n.t('profile.sessions.confirmOne', { device: this.sessionLabel(selected) })
      : this.i18n.t('profile.sessions.confirmAllDescription');
  });

  protected requestClose(session: ActiveSession): void {
    if (session.current || this.closing()) return;
    this.selectedSession.set(session);
    this.closeAllRequested.set(false);
    this.closeConfirmOpen.set(true);
  }

  protected onSearch(query: string): void {
    this.search.set(query);
    this.table()?.query.set(query);
  }

  protected onRowAction(event: { row: GenericTableRow; action: GenericTableAction }): void {
    if (event.action.id === 'close') this.requestCloseById(event.row['id']);
  }

  protected requestCloseById(id: unknown): void {
    const session = this.otherSessions().find(other => other.id === id);
    if (session) this.requestClose(session);
  }

  protected requestCloseOthers(): void {
    if (!this.otherSessions().length || this.closing()) return;
    this.selectedSession.set(null);
    this.closeAllRequested.set(true);
    this.closeConfirmOpen.set(true);
  }

  protected cancelClose(): void {
    if (this.closing()) return;
    this.closeConfirmOpen.set(false);
    this.selectedSession.set(null);
    this.closeAllRequested.set(false);
  }

  protected confirmClose(): void {
    if (this.closing()) return;
    const selected = this.selectedSession();
    if (!selected && !this.closeAllRequested()) return;

    this.closing.set(true);
    const request = selected
      ? this.sessionsService.closeSession(selected.id)
      : this.sessionsService.closeOtherSessions();
    request.subscribe({
      next: () => {
        this.closeConfirmOpen.set(false);
        this.selectedSession.set(null);
        this.closeAllRequested.set(false);
        this.closing.set(false);
        this.sessionsResource.reload();
        afterNextRender(() => this.heading()?.nativeElement.focus(), { injector: this.injector });
        this.toast.success(
          this.i18n.t(
            selected ? 'profile.sessions.closedOneTitle' : 'profile.sessions.closedAllTitle',
          ),
          selected
            ? this.i18n.t('profile.sessions.closedOneDescription')
            : this.i18n.t('profile.sessions.closedAllDescription'),
        );
      },
      error: (error: unknown) => {
        this.selectedSession.set(null);
        this.closeAllRequested.set(false);
        this.closing.set(false);
        // A 404 means the session was already closed (from another device or by expiring).
        const gone = error instanceof ApiError && error.problem.status === 404;
        if (gone) this.sessionsResource.reload();
        this.toast.error(
          this.i18n.t('profile.sessions.closeErrorTitle'),
          this.i18n.t(
            gone ? 'profile.sessions.closeErrorGone' : 'profile.sessions.closeErrorDescription',
          ),
        );
      },
    });
  }
}
