import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { Router } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericIcon,
  GenericIconButton,
  GenericPopover,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { scopeOrganizationPath } from '../../../../core/organization/organization-route.util';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { CountBubbleDirective } from '../../../../shared/ui/count-bubble/count-bubble.directive';
import { ChatPeopleNamesService } from '../../../chat/data-access/chat-people-names.service';
import { bellNotices } from '../../data-access/bell-notices';
import { isPlaceholderPersonName } from '../../../chat/data-access/person-name';
import { ChatPanelStateService } from '../../../chat/data-access/chat-panel-state.service';
import { NotificationNavigatorService } from '../../data-access/notification-navigator.service';
import { chatNotificationAuthorId } from '../../data-access/chat-bell-title';
import {
  resolveNotificationBody,
  resolveNotificationTitle,
} from '../../data-access/notification-localization';
import { type UserNotification } from '../../data-access/models/notification.model';
import { ChatNoticeDetails } from '../../data-access/chat-notice-details';
import { filterTabLabel } from '../../data-access/notification-category-label';
import { categoryAccent } from '../../data-access/notification-filter-tabs';
import { presentedCategory } from '../../data-access/notification-presentation';
import {
  EMPTY_NOTIFICATION_FILTERS,
  hasActiveFilters,
  type NotificationFilters,
} from '../../data-access/notification-filters';
import { relativeTime } from '../../data-access/notification-time';
import { ExternalInvitationsService } from '../../data-access/services/external-invitations.service';
import { NotificationsService } from '../../data-access/services/notifications.service';
import { NotificationFiltersComponent } from '../notification-filters/notification-filters.component';
import { NotificationIconComponent } from '../notification-icon/notification-icon.component';

/** The panel shows the latest notices only; the rest are in the history page. */
export const PANEL_PAGE_SIZE = 10;
const HISTORY_ROUTE = '/notifications';
/** Query parameter of the history page that opens its channel settings tab. */
const CHANNELS_TAB_QUERY = { tab: 'channels' } as const;
/** Query parameter of the history page that opens the invitation centre. */
const INVITATIONS_TAB_QUERY = { tab: 'invitations' } as const;

/** Item texts the panel clamps to two lines. */
const CLAMPED_TEXT = '.bell-clamp';

/** Whether a rendered item has a title or body cut by the two-line clamp. */
export function isClamped(item: Element): boolean {
  return [...item.querySelectorAll<HTMLElement>(CLAMPED_TEXT)].some(
    text => text.scrollHeight > text.clientHeight + 1,
  );
}

/** Items in the lower half of the panel open their full card upwards, so it stays visible. */
function opensAbove(item: Element): boolean {
  const panel = item.closest('.bell-panel');
  if (!panel) return false;
  const itemBox = item.getBoundingClientRect();
  const panelBox = panel.getBoundingClientRect();
  return itemBox.top - panelBox.top > panelBox.bottom - itemBox.bottom;
}

/** Focus that came from the keyboard; a mouse click already shows the card through hover. */
function isKeyboardFocus(element: Element): boolean {
  try {
    return element.matches(':focus-visible');
  } catch {
    return true;
  }
}

/** Item whose full text floats over the list, and whether it opens upwards. */
interface PeekState {
  readonly id: string;
  readonly above: boolean;
}

/**
 * Bell trigger and floating panel with the latest notices and the compact filters. The kit
 * GenericPopover anchors the panel and handles Escape, outside clicks and the focus return to
 * the bell. The bell and the chat panel never stay open together: opening one closes the other.
 * Mount it from the shell when the navbar is allowed to change.
 */
@Component({
  selector: 'app-notification-bell',
  imports: [
    GenericIcon,
    GenericIconButton,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericPopover,
    GenericSkeleton,
    NgTemplateOutlet,
    CountBubbleDirective,
    NotificationFiltersComponent,
    NotificationIconComponent,
    TPipe,
  ],
  templateUrl: './notification-bell.component.html',
  styleUrl: './notification-bell.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotificationBellComponent {
  readonly service = inject(NotificationsService);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly names = inject(ChatPeopleNamesService);
  private readonly notices = inject(ChatNoticeDetails);
  private readonly router = inject(Router);
  private readonly chatPanel = inject(ChatPanelStateService);
  private readonly navigator = inject(NotificationNavigatorService);
  private readonly tokens = inject(TokenStoreService);
  private readonly invitationsApi = inject(ExternalInvitationsService);
  readonly routePrefix = input('');

  private readonly isStudent = computed(() => this.tokens.roles().includes('STUDENT'));
  private readonly pendingInvitations = this.invitationsApi.pending(computed(() => false));
  /** Pending course-group invites, shown on the invitations shortcut. */
  protected readonly invitationCount = computed(() => 0);

  /**
   * Chat messages and mentions are on the chat button, never here. Requests and invitations stay
   * for a role that has the chat panel; anyone else would have nowhere to open them.
   */
  protected readonly visibleNotifications = computed(() =>
    bellNotices(this.service.notifications(), this.chatPanel.available()),
  );

  /**
   * Full card of a clamped item, shown over the list while the pointer is on the item or the
   * item has keyboard focus.
   */
  protected readonly peek = signal<PeekState | null>(null);

  /** Moment the relative times are counted from; refreshed every time the panel opens. */
  private readonly now = signal(new Date());

  /** The panel shows a list narrowed by the user, so "empty" means "nothing matches". */
  protected readonly isFiltered = computed(() => hasActiveFilters(this.service.filters()));

  protected readonly triggerLabel = computed(() => {
    this.i18n.lang();
    return this.service.unreadCount() === 0
      ? this.i18n.t('notifications.bell.trigger')
      : this.i18n.t('notifications.bell.triggerWithUnread', { count: this.service.badgeLabel() });
  });

  constructor() {
    effect(() => {
      const items = this.service.notifications();
      const ids = items
        .map(item => chatNotificationAuthorId(item.title))
        .filter((id): id is string => id !== null);
      this.names.request(ids);
      untracked(() => this.notices.prepare(items));
    });
    // The chat panel opening (from its own button) closes the bell.
    effect(() => {
      if (this.chatPanel.isOpen() && untracked(() => this.service.isPanelOpen())) {
        this.service.closePanel();
      }
    });
    this.service.fetchUnreadCount();
    this.service.connectStream();
    inject(DestroyRef).onDestroy(() => {
      this.service.disconnectStream();
    });
  }

  isPanelOpen(): boolean {
    return this.service.isPanelOpen();
  }

  /**
   * Follows the popover: opening loads the first page and the categories; closing (the bell,
   * Escape or a click outside, which also returns the focus to the bell) closes the panel.
   */
  onOpenChange(open: boolean): void {
    this.peek.set(null);
    if (!open) {
      this.service.closePanel();
      return;
    }
    if (this.service.isPanelOpen()) return;
    this.chatPanel.close();
    this.now.set(new Date());
    this.service.openPanel();
    this.service.fetchNotifications(0, PANEL_PAGE_SIZE);
    this.service.fetchCategories();
  }

  /** Asks again for the first page after a failed load. */
  retry(): void {
    this.service.fetchNotifications(0, PANEL_PAGE_SIZE);
  }

  /** The close button of the panel; the focus goes back to the bell like with Escape. */
  close(): void {
    this.peek.set(null);
    this.service.closePanel();
  }

  applyFilters(filters: NotificationFilters): void {
    this.service.setFilters(filters, PANEL_PAGE_SIZE);
  }

  clearFilters(): void {
    this.applyFilters(EMPTY_NOTIFICATION_FILTERS);
  }

  /** Leaves the panel for the full history page. */
  openHistory(): void {
    this.service.closePanel();
    void this.router.navigateByUrl(scopeOrganizationPath(this.routePrefix(), HISTORY_ROUTE));
  }

  itemBody(item: UserNotification): string {
    return resolveNotificationBody(item, this.i18n, this.notices.messageOf(item));
  }

  itemTitle(item: UserNotification): string {
    const authorId = chatNotificationAuthorId(item.title);
    const lookedUp = this.names.nameOf(authorId);
    const name = this.notices.nameFor(authorId) ?? lookedUp;
    const title = resolveNotificationTitle(item, this.i18n, name);
    if (name && isPlaceholderPersonName(title)) return name;
    return isPlaceholderPersonName(title) ? this.i18n.t('notifications.untitled') : title;
  }

  /** Colour of the category, the same one as its filter and the preference dot. */
  itemAccent(item: UserNotification): string {
    return categoryAccent(presentedCategory(item));
  }

  /** Category the icon wears: alerts stay red even when the server filed them with grades. */
  itemIcon(item: UserNotification): string | null {
    return presentedCategory(item);
  }

  /** Category name of an item, one of the seven short labels (Mensajes included). */
  itemCategory(item: UserNotification): string | null {
    const code = presentedCategory(item);
    return code ? filterTabLabel(this.i18n, code) : null;
  }

  /** Shows the full card of an item whose title or body is cut. */
  showPeek(item: UserNotification, event: Event): void {
    const element = event.currentTarget;
    if (!(element instanceof Element)) return;
    if (event.type === 'focus' && !isKeyboardFocus(element)) return;
    if (!isClamped(element)) {
      this.peek.set(null);
      return;
    }
    this.peek.set({ id: item.id, above: opensAbove(element) });
  }

  hidePeek(item: UserNotification): void {
    if (this.peek()?.id === item.id) {
      this.peek.set(null);
    }
  }

  openItem(item: UserNotification): void {
    this.peek.set(null);
    this.service.markAsRead(item.id);
    this.service.closePanel();
    this.navigator.navigate(item, this.routePrefix());
  }

  /** Leaves the panel for the channel settings tab of the history page. */
  openChannels(): void {
    this.service.closePanel();
    void this.router.navigate([scopeOrganizationPath(this.routePrefix(), HISTORY_ROUTE)], {
      queryParams: CHANNELS_TAB_QUERY,
    });
  }

  /** Leaves the panel for the invitation centre. */
  openInvitations(): void {
    this.service.closePanel();
    void this.router.navigate([scopeOrganizationPath(this.routePrefix(), HISTORY_ROUTE)], {
      queryParams: INVITATIONS_TAB_QUERY,
    });
  }

  /** How long ago the notice arrived, abbreviated: "Hace 4 min". */
  itemTime(item: UserNotification): string {
    return relativeTime(item.createdAt, this.now(), this.i18n.locale(), this.format, 'short');
  }
}
