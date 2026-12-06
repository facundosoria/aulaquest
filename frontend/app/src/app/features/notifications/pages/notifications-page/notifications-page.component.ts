import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { Location } from '@angular/common';
import { ActivatedRoute, Router } from '@angular/router';

import type { Observable } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericConfirmModal,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
  GenericPagination,
  GenericSkeleton,
  GenericTabs,
  GenericTitle,
  GenericTooltip,
  type GenericTabItem,
} from '@2026-p4-fe/ui';

import type { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { valueOr } from '../../../../core/http';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { ChatPeopleNamesService } from '../../../chat/data-access/chat-people-names.service';
import { bellNotices } from '../../data-access/bell-notices';
import { organizationPathPrefix } from '../../../../core/organization/organization-route.util';
import { ChatPanelStateService } from '../../../chat/data-access/chat-panel-state.service';
import { NotificationNavigatorService } from '../../data-access/notification-navigator.service';
import { chatNotificationAuthorId } from '../../data-access/chat-bell-title';
import { ChatNoticeDetails } from '../../data-access/chat-notice-details';
import { presentedCategory } from '../../data-access/notification-presentation';
import type { UserNotification } from '../../data-access/models/notification.model';
import { filterTabLabel } from '../../data-access/notification-category-label';
import {
  EMPTY_NOTIFICATION_FILTERS,
  filtersFromQuery,
  filtersToQuery,
  hasActiveFilters,
  type NotificationFilters,
} from '../../data-access/notification-filters';
import {
  type ExternalInvitation,
  invitationKey,
} from '../../data-access/models/external-invitations.model';
import { groupByDay } from '../../data-access/notification-time';
import { ExternalInvitationsService } from '../../data-access/services/external-invitations.service';
import { NotificationsService } from '../../data-access/services/notifications.service';
import { NotificationCardComponent } from '../../ui/notification-card/notification-card.component';
import { NotificationChannelsComponent } from '../../ui/notification-channels/notification-channels.component';
import { NotificationFiltersComponent } from '../../ui/notification-filters/notification-filters.component';
import { InvitationListComponent } from '../../ui/invitation-list/invitation-list.component';
import { InvitationManagerComponent } from '../../ui/invitation-manager/invitation-manager.component';
import { NotificationGuideDrawerComponent } from '../../ui/notification-guide-drawer/notification-guide-drawer.component';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';

/** Items per page, as agreed for this screen. */
export const HISTORY_PAGE_SIZE = PAGE_SIZE.list;

/** Tabs of the page: the history, the channel settings and the invitation centre. */
export type NotificationsTab = 'history' | 'channels' | 'invitations';

const TABS: readonly NotificationsTab[] = ['history', 'channels', 'invitations'];

/**
 * Query parameter that keeps the open tab in the URL. The bell links to `?tab=channels`, and the
 * notice of a new group invite to `?tab=invitations`.
 */
export const TAB_QUERY_PARAM = 'tab';

const TABS_ID_PREFIX = 'notifications';

/**
 * Notification centre for `/notifications`: the history and the channel settings, in two tabs.
 *
 * Filters, page and tab live in the URL, so a link or a reload reopens the same view; the page
 * owns its own feed, so filtering here does not filter the bell. The history is grouped by day
 * and paginated by ten, and grows with the page: it has no scroll of its own.
 */
@Component({
  selector: 'app-notifications-page',
  imports: [
    AnnouncePaginationDirective,
    ErrorStateComponent,
    GenericButton,
    GenericButtonStyle,
    GenericConfirmModal,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    GenericPagination,
    GenericSkeleton,
    GenericTabs,
    GenericTitle,
    GenericTooltip,
    NotificationCardComponent,
    NotificationChannelsComponent,
    NotificationFiltersComponent,
    InvitationListComponent,
    InvitationManagerComponent,
    NotificationGuideDrawerComponent,
    TPipe,
  ],
  templateUrl: './notifications-page.component.html',
  styleUrl: './notifications-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotificationsPageComponent implements LeaveConfirmable {
  readonly service = inject(NotificationsService);
  private readonly names = inject(ChatPeopleNamesService);
  private readonly notices = inject(ChatNoticeDetails);
  private readonly chatPanel = inject(ChatPanelStateService);
  private readonly router = inject(Router);
  private readonly navigator = inject(NotificationNavigatorService);
  private readonly location = inject(Location);
  private readonly route = inject(ActivatedRoute);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly listHeading = viewChild<ElementRef<HTMLElement>>('listHeading');
  private readonly tabsRef = viewChild(GenericTabs);
  /** The channels tab, while it is open: its matrix keeps changes until they are saved. */
  private readonly channels = viewChild(NotificationChannelsComponent);

  /** True while the "leave without saving?" confirmation of the channels tab is up. */
  readonly confirmLeave = signal(false);
  private leaveDecision?: Promise<boolean>;
  private leaveResolver?: (leave: boolean) => void;
  private readonly tokens = inject(TokenStoreService);
  private readonly invitationsApi = inject(ExternalInvitationsService);
  private readonly toast = inject(ToastService);

  /** Professors manage the invites of their courses; students answer them. */
  protected readonly isProfessor = computed(() => this.tokens.roles().includes('PROFESSOR'));
  protected readonly invitationGuideOpen = signal(false);
  protected readonly isStudent = computed(() => this.tokens.roles().includes('STUDENT'));
  /** Invitaciones a grupos externos desactivadas para priorizar notificaciones 1:1. */
  protected readonly hasInvitations = computed(() => false);

  /** Pending invitations of a student, for the list and the count on the tab. */
  readonly invitations = this.invitationsApi.pending(this.hasInvitations);
  /** Invitations answered in this visit, hidden at once while the list reloads. */
  private readonly answered = signal<ReadonlySet<string>>(new Set());
  protected readonly pendingInvitations = computed(() =>
    (valueOr(this.invitations, undefined) ?? []).filter(
      item => !this.answered().has(invitationKey(item)),
    ),
  );
  /** Invitation whose answer is on its way. */
  protected readonly answering = signal<string | null>(null);

  /** This page's own view of the history. */
  readonly feed = this.service.createFeed();
  protected readonly pageSize = persistedPageSize(HISTORY_PAGE_SIZE);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  protected readonly placeholders = [0, 1, 2, 3];
  /** Moment the relative times are counted from; refreshed with every page load. */
  protected readonly now = signal(new Date());

  private readonly query = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });
  private readonly state = computed(() => filtersFromQuery(name => this.query().get(name)));

  readonly filters = computed(() => this.state().filters);
  readonly page = computed(() => this.state().page);
  readonly tab = computed<NotificationsTab>(() => {
    const asked = this.query().get(TAB_QUERY_PARAM);
    const tab = TABS.find(candidate => candidate === asked) ?? 'history';
    return tab === 'invitations' && !this.hasInvitations() ? 'history' : tab;
  });
  protected readonly isFiltered = computed(() => hasActiveFilters(this.filters()));

  /** The history tab shows the unread count, as in the design. */
  protected readonly tabItems = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    const unread = this.service.unreadCount();
    const items: GenericTabItem[] = [
      {
        id: 'history',
        label: this.i18n.t('notifications.page.tabs.history'),
        icon: 'bell',
        ...(unread > 0 ? { count: unread } : {}),
      },
      { id: 'channels', label: this.i18n.t('notifications.page.tabs.channels'), icon: 'sliders' },
    ];
    if (this.hasInvitations()) {
      const pending = this.isStudent() ? this.pendingInvitations().length : 0;
      items.push({
        id: 'invitations',
        label: this.i18n.t('notifications.page.tabs.invitations'),
        icon: 'users',
        ...(pending > 0 ? { count: pending } : {}),
      });
    }
    return items;
  });
  /** Total shown in the header chip; null while the page is loading. */
  protected readonly resultCount = computed(() =>
    this.feed.isLoading() ? null : this.feed.total(),
  );

  /**
   * Chat messages and mentions are on the chat button, never here. Requests and invitations are
   * listed only when this role can open them in the panel.
   */
  protected readonly visibleItems = computed(() =>
    bellNotices(this.feed.items(), this.chatPanel.available()),
  );

  /** The page of notices split by calendar day, newest first. */
  protected readonly dayGroups = computed(() =>
    groupByDay(this.visibleItems(), this.now(), this.i18n.locale(), this.format),
  );

  constructor() {
    effect(() => {
      const { filters, page } = this.state();
      const size = this.pageSize();
      untracked(() => {
        this.now.set(new Date());
        this.feed.showPage(filters, page, size);
      });
    });
    effect(() => {
      const items = this.visibleItems();
      const ids = items
        .map(item => chatNotificationAuthorId(item.title))
        .filter((id): id is string => id !== null);
      untracked(() => {
        this.names.request(ids);
        this.notices.prepare(items);
      });
    });
    this.service.fetchCategories();
    this.service.connectStream();
    inject(DestroyRef).onDestroy(() => {
      this.service.disconnectStream();
      this.service.releaseFeed(this.feed);
    });
  }

  /** New filters always start again from the first page. */
  applyFilters(filters: NotificationFilters): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: filtersToQuery(filters, 0),
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  back(): void {
    this.location.back();
  }

  clearFilters(): void {
    this.applyFilters(EMPTY_NOTIFICATION_FILTERS);
  }

  /** Marks every notice as read. */
  markAllRead(): void {
    this.service.markAllAsRead();
  }

  /** Moves to another page and takes focus back to the top of the list. */
  setPage(page: number): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: filtersToQuery(this.filters(), page),
      queryParamsHandling: 'merge',
    });
    this.listHeading()?.nativeElement.focus();
  }

  /** A new size always goes back to the first page. */
  setPageSize(size: number): void {
    this.pageSize.set(size);
    this.setPage(0);
  }

  reload(): void {
    this.feed.showPage(this.filters(), this.page(), this.pageSize());
  }

  /**
   * Asked by the route guard, and before switching tabs: unsaved changes of the channels matrix are
   * only dropped after the person confirms it.
   */
  canLeave(): boolean | Promise<boolean> {
    if (!this.channels()?.isDirty()) return true;
    this.confirmLeave.set(true);
    this.leaveDecision ??= new Promise<boolean>(resolve => {
      this.leaveResolver = resolve;
    });
    return this.leaveDecision;
  }

  resolveLeave(leave: boolean): void {
    this.confirmLeave.set(false);
    this.leaveResolver?.(leave);
    this.leaveResolver = undefined;
    this.leaveDecision = undefined;
  }

  /**
   * Opens a tab and keeps it in the URL; the history keeps its filters meanwhile. Leaving the
   * channels tab with unsaved changes asks first; staying puts the tab bar back on channels.
   */
  selectTab(id: string): void {
    const decision = id === 'channels' ? true : this.canLeave();
    if (typeof decision === 'boolean') {
      if (decision) this.openTab(id);
      return;
    }
    void decision.then(leave => {
      if (leave) {
        this.openTab(id);
      } else {
        this.tabsRef()?.activeId.set(this.tab());
      }
    });
  }

  private openTab(id: string): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { [TAB_QUERY_PARAM]: id === 'channels' || id === 'invitations' ? id : null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  /**
   * Accepts an invitation: opens the group in a new tab right away, inside the click, so the
   * browser does not block it, then records the answer.
   */
  acceptInvitation(invitation: ExternalInvitation): void {
    window.open(invitation.invite_url, '_blank', 'noopener,noreferrer');
    this.answer(invitation, this.invitationsApi.accept(invitation.course_id, invitation.channel));
  }

  declineInvitation(invitation: ExternalInvitation): void {
    this.answer(invitation, this.invitationsApi.decline(invitation.course_id, invitation.channel));
  }

  protected panelId(tab: NotificationsTab): string {
    return `${TABS_ID_PREFIX}-panel-${tab}`;
  }

  protected tabId(tab: NotificationsTab): string {
    return `${TABS_ID_PREFIX}-tab-${tab}`;
  }

  cardSenderName(item: UserNotification): string | null {
    const authorId = chatNotificationAuthorId(item.title);
    const fromRoster = this.notices.nameFor(authorId);
    if (fromRoster) return fromRoster;
    return this.names.nameOf(authorId);
  }

  cardDetail(item: UserNotification): string {
    return this.notices.messageOf(item);
  }

  itemCategory(item: UserNotification): string | null {
    const code = presentedCategory(item);
    return code ? filterTabLabel(this.i18n, code) : null;
  }

  onNotificationSelected(item: UserNotification): void {
    if (!item.isRead) {
      this.service.markAsRead(item.id);
    }
    this.navigator.navigate(item, organizationPathPrefix(this.router.url));
  }

  private answer(invitation: ExternalInvitation, request: Observable<unknown>): void {
    const key = invitationKey(invitation);
    this.answering.set(key);
    request.subscribe({
      next: () => {
        this.answering.set(null);
        this.answered.update(keys => new Set(keys).add(key));
        this.invitations.reload();
      },
      error: () => {
        this.answering.set(null);
        this.toast.error(this.i18n.t('notifications.invitations.answerError'));
        this.invitations.reload();
      },
    });
  }
}
