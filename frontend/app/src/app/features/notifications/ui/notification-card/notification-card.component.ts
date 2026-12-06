import {
  ChangeDetectionStrategy,
  Component,
  computed,
  HostListener,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDropdown,
  GenericIcon,
  type GenericMenuItem,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  resolveNotificationBody,
  resolveNotificationTitle,
} from '../../data-access/notification-localization';
import {
  getAlertTone,
  isRetentionAlert,
  UserNotificationItem,
} from '../../data-access/notifications.models';
import { categoryAccent } from '../../data-access/notification-filter-tabs';
import { presentedCategory } from '../../data-access/notification-presentation';
import { absoluteTime, relativeTime } from '../../data-access/notification-time';
import { NotificationsService } from '../../data-access/services/notifications.service';
import { NotificationIconComponent } from '../notification-icon/notification-icon.component';
import { NotificationMuteComponent } from '../notification-mute/notification-mute.component';

/** Ids of the entries of the card menu. */
const MENU_MARK_READ = 'mark-read';
const MENU_OPEN = 'open';

/**
 * Notification card of the history page, as the design draws it: category icon, title, text,
 * category tag and relative time, the unread dot and edge, and a menu of actions.
 * Keeps the urgent styling of the data retention alerts (FE-01, FE-02), WCAG keyboard
 * activation and the mobile warning of those alerts.
 */
@Component({
  selector: 'app-notification-card',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDropdown,
    GenericIcon,
    NotificationIconComponent,
    NotificationMuteComponent,
    TPipe,
  ],
  template: `
    <article
      class="notification-card"
      [class.urgent]="isUrgent()"
      [class.unread]="!item().isRead"
      [style.--notice-accent]="accent()"
      tabindex="0"
      role="article"
      [attr.aria-label]="ariaLabel()"
      (click)="onClick($event)"
      (keydown.enter)="onKeyAction($event)"
      (keydown.space)="onKeyAction($event)"
    >
      @if (isUrgent()) {
        <span class="card-icon urgent-icon-wrapper" aria-hidden="true">
          <generic-icon [name]="isFinalExpiration() ? 'fire' : 'clock'" [size]="20" />
        </span>
      } @else {
        <app-notification-icon
          class="card-icon"
          size="md"
          [category]="iconCategory()"
          [notificationType]="item().notificationType"
          [params]="item().params"
        />
      }

      <div class="card-content">
        <div class="card-title-row">
          <h3 class="card-title">{{ visibleTitle() }}</h3>
          @if (item().category; as category) {
            <app-notification-mute [category]="category" />
          }
        </div>
        <p class="card-body">{{ visibleBody() }}</p>

        <div class="card-meta">
          @if (isUrgent()) {
            <generic-badge [tone]="alertTone()" appearance="solid" size="sm">
              {{ alertLabel() }}
            </generic-badge>
          }
          @if (category(); as categoryName) {
            <generic-badge class="category-badge" [tone]="badgeTone()" size="sm">
              {{ categoryName }}
            </generic-badge>
          }
          <time class="timestamp" [attr.datetime]="item().createdAt">{{ relativeTime() }}</time>
          <span class="tpi-sr-only">{{ absoluteTime() }}</span>
        </div>

        @if (isUrgent() && isMobile() && item().targetUrl) {
          <div class="mobile-warning-wrapper">
            <generic-callout tone="warning" [title]="'notifications.card.desktopTitle' | t">
              <p>{{ 'notifications.card.desktopBody' | t }}</p>
            </generic-callout>
          </div>
        }

        @if (isUrgent() && item().targetUrl) {
          <footer class="card-footer">
            <generic-button variant="ghost" size="sm" type="button" (click)="onActionClick($event)">
              {{ 'notifications.card.manageRetention' | t }}
            </generic-button>
          </footer>
        }
      </div>

      @if (!item().isRead) {
        <span class="unread-dot" aria-hidden="true"></span>
      }

      @if (menuItems().length > 0) {
        <div class="card-menu">
          <generic-dropdown
            iconOnly
            align="right"
            [label]="'notifications.card.menu' | t"
            [items]="menuItems()"
            (itemSelect)="onMenuSelect($event)"
          />
        </div>
      }
    </article>
  `,
  styles: [
    `
      :host {
        display: block;
      }

      .notification-card {
        position: relative;
        display: grid;
        grid-template-columns: auto minmax(0, 1fr) auto auto;
        align-items: start;
        column-gap: var(--space-4);
        box-sizing: border-box;
        padding: var(--space-4) var(--space-5);
        border: 2px solid var(--notice-accent, var(--border-subtle));
        padding-inline-start: calc(var(--space-5) + 4px);
        border-radius: var(--radius-card);
        background: var(--bg-surface);
        color: var(--tpi-text);
        cursor: pointer;
        transition:
          border-color 0.2s ease,
          background-color 0.2s ease;
        outline: none;
      }

      .notification-card::before {
        content: '';
        position: absolute;
        inset-inline-start: 0;
        inset-block: 0;
        width: 4px;
        background: var(--notice-accent, var(--tpi-primary));
        border-start-start-radius: inherit;
        border-end-start-radius: inherit;
        pointer-events: none;
      }

      .notification-card:hover {
        border-color: var(--notice-accent, var(--tpi-border));
      }

      .notification-card:focus-visible {
        outline: 2px solid var(--accent-primary);
        outline-offset: 2px;
      }

      /* Unread notices keep the category colour on the left edge. */
      .notification-card.unread {
        border-inline-start-color: var(--notice-accent, var(--accent-primary));
        background: color-mix(
          in srgb,
          var(--notice-accent, var(--accent-primary)) 8%,
          var(--bg-surface)
        );
      }

      .notification-card.urgent {
        border: 2px solid var(--tpi-danger);
        background: linear-gradient(
          180deg,
          color-mix(in srgb, var(--tpi-danger) 8%, transparent) 0%,
          var(--bg-surface) 100%
        );
      }

      .notification-card.urgent:focus-visible {
        outline: 2px solid var(--tpi-danger);
        outline-offset: 2px;
      }

      .urgent-icon-wrapper {
        display: inline-grid;
        place-items: center;
        width: 3rem;
        height: 3rem;
        border-radius: var(--radius-control);
        background: color-mix(in srgb, var(--tpi-danger) 14%, transparent);
        color: var(--tpi-danger);
      }

      .card-content {
        display: grid;
        gap: var(--space-1);
        min-width: 0;
      }

      .card-title-row {
        display: flex;
        align-items: flex-start;
        justify-content: space-between;
        gap: var(--space-2);
        min-width: 0;
      }

      .card-title {
        margin: 0;
        font-size: var(--fs-ui);
        font-weight: 700;
        color: var(--tpi-text);
        overflow-wrap: anywhere;
      }

      .card-body {
        margin: 0;
        font-size: var(--fs-small);
        line-height: 1.4;
        color: var(--tpi-text-secondary);
        overflow-wrap: anywhere;
      }

      .card-meta {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-3);
        margin-top: var(--space-1);
      }

      .timestamp {
        font-size: var(--fs-micro);
        color: var(--tpi-text-secondary);
      }

      .unread-dot {
        width: 0.5rem;
        height: 0.5rem;
        margin-top: var(--space-2);
        border-radius: 50%;
        background: var(--notice-accent, var(--accent-primary));
      }

      .card-menu {
        grid-column: 4;
        align-self: center;
      }

      .mobile-warning-wrapper {
        margin: var(--space-2) 0;
      }

      .card-footer {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2);
        margin-top: var(--space-2);
      }

      @media (width <= 30rem) {
        .notification-card {
          column-gap: var(--space-3);
          padding: var(--space-3);
        }
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotificationCardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly notificationsService = inject(NotificationsService);

  /** Notification data item to render. */
  readonly item = input.required<UserNotificationItem>();
  /** Left edge colour. Alerts stay red even when the server filed them with grades. */
  protected readonly accent = computed(() => categoryAccent(presentedCategory(this.item())));
  /** Icon category, same split as the edge colour. */
  protected readonly iconCategory = computed(() => presentedCategory(this.item()));
  /** The tag keeps its usual colour, except an alert, which wears its own red. */
  protected readonly badgeTone = computed(() =>
    presentedCategory(this.item()) === 'ALERTS' ? 'danger' : 'primary',
  );
  /** Category name in the active language, shown as a tag when known. */
  readonly category = input<string | null>(null);

  /** Emits when the user navigates or activates the notification. */
  readonly actionSelected = output<UserNotificationItem>();

  /** Detects mobile screen size for WCAG responsive handling. */
  readonly isMobile = signal<boolean>(
    typeof window !== 'undefined' ? window.innerWidth < 768 : false,
  );

  /** Moment the relative time is counted from; the page passes one for the whole list. */
  readonly now = input<Date>(new Date());

  /** Resolved person name for a chat title, when the page already looked it up. */
  readonly senderName = input<string | null>(null);
  /** Message text the page read from the chat, when the notice itself has none. */
  readonly detail = input<string | null>(null);

  /** The title as a sentence; a title that was only an id still gets a readable label. */
  readonly visibleTitle = computed(() => {
    this.i18n.lang();
    const title = resolveNotificationTitle(this.item(), this.i18n, this.senderName());
    return title.length > 0 ? title : this.i18n.t('notifications.untitled');
  });

  readonly visibleBody = computed(() => {
    return resolveNotificationBody(this.item(), this.i18n, this.detail());
  });

  /** How long ago it arrived: "Hace 4 minutos". */
  readonly relativeTime = computed(() =>
    relativeTime(this.item().createdAt, this.now(), this.i18n.locale(), this.format),
  );

  /** Full date and time, read after the relative one by screen readers. */
  readonly absoluteTime = computed(() => absoluteTime(this.item().createdAt, this.format));

  /** Entries of the card menu: mark as read while unread, and open when it has a target. */
  readonly menuItems = computed<GenericMenuItem[]>(() => {
    const item = this.item();
    const entries: GenericMenuItem[] = [];
    if (!item.isRead) {
      entries.push({ id: MENU_MARK_READ, label: this.i18n.t('notifications.card.markRead') });
    }
    if (item.targetUrl) {
      entries.push({ id: MENU_OPEN, label: this.i18n.t('notifications.card.open') });
    }
    return entries;
  });

  /** Whether the notification is an urgent data retention alert. */
  readonly isUrgent = computed(() => isRetentionAlert(this.item()));

  /** Visual tone for urgent badge. */
  readonly alertTone = computed(() => getAlertTone(this.item()));

  /** True if the notification is a final 5-year expiration notice. */
  readonly isFinalExpiration = computed(() => {
    const type = (this.item().notificationType ?? '').toUpperCase();
    if (type.includes('PREAVISO') || type.includes('90D') || type.includes('90_D')) {
      return false;
    }
    if (
      type.includes('VENCIMIENTO') ||
      type.includes('5A') ||
      type.includes('5Y') ||
      type.includes('EXPIR')
    ) {
      return true;
    }
    const text = (this.item().title + ' ' + this.item().body).toLowerCase();
    // If it's a 90-day preaviso, it is an early warning, not final expiration
    if (
      text.includes('preaviso') ||
      text.includes('90 d') ||
      text.includes('90d') ||
      text.includes('90 day')
    ) {
      return false;
    }
    return (
      text.includes('vencimiento') ||
      text.includes('5 años') ||
      text.includes('5a') ||
      text.includes('5 years') ||
      text.includes('5y') ||
      text.includes('expiration')
    );
  });

  /** Text label for the urgent badge. */
  readonly alertLabel = computed(() => {
    return this.i18n.t(
      this.isFinalExpiration()
        ? 'notifications.card.finalExpiration'
        : 'notifications.card.retentionAlert',
    );
  });

  /** Accessible label for screen readers. */
  readonly ariaLabel = computed(() => {
    const item = this.item();
    const status = this.i18n.t(item.isRead ? 'notifications.card.read' : 'notifications.unread');
    const label = this.i18n.t('notifications.card.ariaLabel', {
      title: this.visibleTitle(),
      body: this.visibleBody(),
      status,
    });
    return this.isUrgent() ? `${this.i18n.t('notifications.card.urgentPrefix')} ${label}` : label;
  });

  @HostListener('window:resize')
  onWindowResize(): void {
    if (typeof window !== 'undefined') {
      this.isMobile.set(window.innerWidth < 768);
    }
  }

  /**
   * Click handler on the notification card. Clicks on its menu stay in the menu.
   */
  onClick(event?: Event): void {
    if (isInsideMenu(event) || isInsideAction(event)) return;
    this.handleAction();
  }

  /**
   * Keyboard accessibility: Enter or Space triggers the action, except on the menu button.
   */
  onKeyAction(event: Event): void {
    if (isInsideMenu(event) || isInsideAction(event)) return;
    event.preventDefault();
    this.handleAction();
  }

  /** Runs the entry picked in the card menu. */
  onMenuSelect(entry: GenericMenuItem): void {
    if (entry.id === MENU_MARK_READ) {
      this.notificationsService.markAsRead(this.item().id);
      return;
    }
    if (entry.id === MENU_OPEN) {
      this.handleAction();
    }
  }

  /**
   * Action button click inside footer.
   */
  onActionClick(event: MouseEvent): void {
    event.stopPropagation();
    this.handleAction();
  }

  private handleAction(): void {
    this.actionSelected.emit(this.item());
  }
}

/** Whether an event started on the card menu, which handles its own clicks and keys. */
function isInsideMenu(event: Event | undefined): boolean {
  const target = event?.target;
  return target instanceof Element && target.closest('.card-menu, app-notification-mute') !== null;
}

/** The action button lives in the footer. A click there must not also open the notice. */
function isInsideAction(event: Event | undefined): boolean {
  const target = event?.target;
  return target instanceof Element && target.closest('.card-footer') !== null;
}
