import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericIcon,
  GenericInput,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { AdminSupportService } from '../../data-access/admin-support.service';
import { ADMIN_SEARCH_MIN_LENGTH, DirectoryUser } from '../../data-access/admin-support.models';

const REASON_MAX_LENGTH = 100;

/**
 * Admin support console (HU3/5 T08): the admin types a query, the service searches
 * the platform directory server-side (tpi-notifications `GET /api/chat/admin/users`),
 * then the admin writes a reason and opens the support conversation.
 *
 * Search fires only when the query is at least {@link ADMIN_SEARCH_MIN_LENGTH} characters
 * long, preventing a full-table scan on each keystroke.
 */
@Component({
  selector: 'app-admin-support-page',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericIcon,
    GenericInput,
    GenericSpinner,
    TPipe,
  ],
  template: `
    <section class="support">
      <header class="support__header">
        <h2 class="support__title">{{ 'chat.adminSupport.title' | t }}</h2>
        <p class="support__lead">{{ 'chat.adminSupport.lead' | t }}</p>
      </header>

      <generic-input
        [label]="'chat.adminSupport.searchLabel' | t"
        [placeholder]="'chat.adminSupport.searchPlaceholder' | t"
        [value]="service.search()"
        (valueChange)="onSearchChange($event)"
      />

      @if (service.directory.isLoading()) {
        <generic-spinner [label]="'chat.adminSupport.loadingDirectory' | t" />
      } @else if (service.directory.error()) {
        <generic-callout tone="danger" [title]="'chat.adminSupport.errorTitle' | t">
          <p>{{ 'chat.adminSupport.loadError' | t }}</p>
          <generic-button
            variant="ghost"
            size="sm"
            type="button"
            (click)="service.directory.reload()"
          >
            {{ 'chat.adminSupport.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else if (searchTooShort()) {
        <p class="support__hint">{{ 'chat.adminSupport.searchHint' | t }}</p>
      } @else if (service.users().length === 0) {
        <generic-empty-state
          [title]="'chat.adminSupport.noUsersTitle' | t"
          [description]="'chat.adminSupport.noUsersDescription' | t"
        />
      } @else {
        <ul class="support__users">
          @for (user of service.users(); track user.id) {
            <li>
              <button
                type="button"
                class="support__user"
                [class.support__user--selected]="user.id === selectedUserId()"
                [attr.aria-pressed]="user.id === selectedUserId()"
                (click)="selectUser(user.id)"
              >
                <span class="support__user-name">
                  @if (user.id === selectedUserId()) {
                    <generic-icon name="check" [size]="14" />
                  }
                  {{ fullName(user) }}
                </span>
                <generic-badge tone="neutral" size="sm">{{ user.role }}</generic-badge>
              </button>
            </li>
          }
        </ul>
      }

      @if (selectedUserId()) {
        <generic-input
          [label]="'chat.adminSupport.reasonLabel' | t"
          [placeholder]="'chat.adminSupport.reasonPlaceholder' | t"
          [maxlength]="reasonMaxLength"
          [value]="reason()"
          (valueChange)="reason.set($event)"
        />
        <p class="support__hint">{{ 'chat.adminSupport.reasonHint' | t }}</p>

        @if (openError(); as message) {
          <generic-callout tone="danger" [title]="'chat.adminSupport.errorTitle' | t">
            <p>{{ message }}</p>
          </generic-callout>
        }

        <generic-button type="button" [disabled]="!canOpen()" (click)="openSupport()">
          {{ 'chat.adminSupport.openSupport' | t }}
        </generic-button>
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
      padding: 1.5rem;
    }

    .support {
      display: grid;
      gap: 1rem;
      max-width: 48rem;
    }

    .support__title,
    .support__lead,
    .support__hint {
      margin: 0;
    }

    .support__lead,
    .support__hint {
      color: var(--tpi-text-secondary, #4b5563);
    }

    .support__hint {
      font-size: 0.8125rem;
    }

    .support__users {
      display: grid;
      gap: 0.5rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .support__user {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 0.75rem;
      width: 100%;
      padding: 0.75rem 1rem;
      border: 1px solid var(--tpi-border, #e5e7eb);
      border-radius: var(--radius-control, 0.375rem);
      background: var(--tpi-surface, #fff);
      color: var(--tpi-text, #1a1a2e);
      text-align: left;
      cursor: pointer;
    }

    /* Thicker frame plus a check, so the selection does not rely on the border color. */
    .support__user--selected {
      border-color: var(--tpi-primary, #2563eb);
      box-shadow: inset 0 0 0 1px var(--tpi-primary);
    }

    .support__user-name {
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
      overflow-wrap: anywhere;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminSupportPageComponent {
  protected readonly service = inject(AdminSupportService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);

  readonly reason = signal('');
  readonly selectedUserId = signal<string | null>(null);
  readonly openError = signal<string | null>(null);

  readonly reasonMaxLength = REASON_MAX_LENGTH;

  /** True when the query is too short to trigger a server search. */
  readonly searchTooShort = computed(
    () => this.service.search().trim().length < ADMIN_SEARCH_MIN_LENGTH,
  );

  readonly canOpen = computed(() => {
    const reason = this.reason().trim();
    return (
      Boolean(this.selectedUserId()) && reason.length > 0 && reason.length <= REASON_MAX_LENGTH
    );
  });

  onSearchChange(value: string): void {
    this.service.search.set(value);
    // Clear the selected user when the query changes.
    this.selectedUserId.set(null);
  }

  selectUser(userId: string): void {
    this.selectedUserId.set(userId);
  }

  fullName(user: DirectoryUser): string {
    return user.fullName || `${user.firstNames} ${user.lastNames}`.trim() || user.email;
  }

  openSupport(): void {
    const recipient = this.service.users().find(user => user.id === this.selectedUserId());
    const reason = this.reason().trim();
    if (!recipient || !reason) {
      return;
    }
    this.openError.set(null);
    this.service.openSupportConversation(recipient, reason).subscribe({
      next: conversation => void this.router.navigate(['/chat/direct', conversation.id]),
      error: () => this.openError.set(this.i18n.t('chat.adminSupport.openError')),
    });
  }
}
