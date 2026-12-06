import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import {
  GenericAvatar,
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  GroupInvitation,
  MessageRequest,
  MessageRequestFolder,
} from '../../data-access/chat.models';

/**
 * Requests tab of the floating chat panel: what waits for the person's answer. "Recibidas" holds
 * the message requests from people who share a course and the invitations to friend groups; "SPAM"
 * the message requests from everybody else. Each row says who and what, with accept and decline.
 */
@Component({
  selector: 'app-chat-panel-requests',
  standalone: true,
  imports: [
    GenericAvatar,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    TPipe,
  ],
  template: `
    <div class="requests">
      <div class="requests-folders" role="group" [attr.aria-label]="'chat.requests.folders' | t">
        <generic-button
          class="folder-chip folder-inbox"
          variant="ghost"
          size="sm"
          type="button"
          [attr.aria-pressed]="folder() === 'INBOX'"
          (click)="pickFolder('INBOX')"
        >
          {{ 'chat.requests.inbox' | t }}
        </generic-button>
        <generic-button
          class="folder-chip folder-spam"
          variant="ghost"
          size="sm"
          type="button"
          [attr.aria-pressed]="folder() === 'SPAM'"
          (click)="pickFolder('SPAM')"
        >
          {{ 'chat.requests.spam' | t }}
          @if (spamCount() > 0) {
            <span class="folder-count">{{ spamCount() }}</span>
          }
        </generic-button>
      </div>

      <div class="requests-heading">
        <span class="requests-heading-label">{{ 'chat.requests.pending' | t }}</span>
        <span class="requests-heading-new">{{ 'chat.requests.new' | t: { count: count() } }}</span>
      </div>

      @if (failed()) {
        <generic-callout class="requests-failed" tone="danger" density="compact">
          <p>{{ 'chat.requests.loadFailed' | t }}</p>
          <generic-button action variant="ghost" size="sm" type="button" (click)="retry.emit()">
            {{ 'common.actions.retry' | t }}
          </generic-button>
        </generic-callout>
      }

      @if (count() === 0) {
        @if (!failed()) {
          <generic-empty-state
            [title]="'chat.requests.empty.title' | t"
            [description]="
              (folder() === 'SPAM' ? 'chat.requests.empty.spam' : 'chat.requests.empty.inbox') | t
            "
          />
        }
      } @else {
        <ul class="requests-list" role="list">
          @if (folder() === 'INBOX') {
            @for (invitation of invitations(); track invitation.invitationId) {
              <li class="request">
                <generic-avatar
                  size="md"
                  [name]="invitation.inviterName || someone()"
                  aria-hidden="true"
                />
                <div class="request-body">
                  <span class="request-name">{{ invitation.inviterName || someone() }}</span>
                  <span class="request-text">
                    {{ 'chat.requests.invitedTo' | t: { group: invitation.groupTitle } }}
                  </span>
                </div>
                <div class="request-actions">
                  <button
                    genericIconButton
                    type="button"
                    class="request-decline"
                    [disabled]="pendingIds().has(invitation.invitationId)"
                    [attr.aria-label]="
                      'chat.requests.declineInvitationFrom'
                        | t: { name: invitation.inviterName || someone() }
                    "
                    [attr.title]="
                      'chat.requests.declineInvitationFrom'
                        | t: { name: invitation.inviterName || someone() }
                    "
                    (click)="declineInvitation.emit(invitation)"
                  >
                    <generic-icon name="close" [size]="16" />
                  </button>
                  <button
                    genericIconButton
                    type="button"
                    class="request-accept"
                    [disabled]="pendingIds().has(invitation.invitationId)"
                    [attr.aria-label]="
                      'chat.requests.acceptInvitationFrom'
                        | t: { name: invitation.inviterName || someone() }
                    "
                    [attr.title]="
                      'chat.requests.acceptInvitationFrom'
                        | t: { name: invitation.inviterName || someone() }
                    "
                    (click)="acceptInvitation.emit(invitation)"
                  >
                    <generic-icon name="check" [size]="16" />
                  </button>
                </div>
              </li>
            }
          }
          @for (request of requests(); track request.requestId) {
            <li class="request">
              <generic-avatar
                size="md"
                [name]="request.requesterName || someone()"
                aria-hidden="true"
              />
              <div class="request-body">
                <span class="request-name">{{ request.requesterName || someone() }}</span>
                <span class="request-text">
                  {{ request.preview || ('chat.requests.wantsToWrite' | t) }}
                </span>
              </div>
              <div class="request-actions">
                <button
                  genericIconButton
                  type="button"
                  class="request-decline"
                  [disabled]="pendingIds().has(request.requestId)"
                  [attr.aria-label]="
                    'chat.requests.declineRequestFrom'
                      | t: { name: request.requesterName || someone() }
                  "
                  [attr.title]="
                    'chat.requests.declineRequestFrom'
                      | t: { name: request.requesterName || someone() }
                  "
                  (click)="declineRequest.emit(request)"
                >
                  <generic-icon name="close" [size]="14" />
                </button>
                <button
                  genericIconButton
                  type="button"
                  class="request-accept"
                  [disabled]="pendingIds().has(request.requestId)"
                  [attr.aria-label]="
                    'chat.requests.acceptRequestFrom'
                      | t: { name: request.requesterName || someone() }
                  "
                  [attr.title]="
                    'chat.requests.acceptRequestFrom'
                      | t: { name: request.requesterName || someone() }
                  "
                  (click)="acceptRequest.emit(request)"
                >
                  <generic-icon name="check" [size]="14" />
                </button>
              </div>
            </li>
          }
        </ul>
      }
    </div>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    .requests {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
      padding: var(--space-2);
    }

    /* Recibidas and SPAM share the whole row. */
    .requests-folders {
      display: flex;
      align-items: stretch;
      width: 100%;
      gap: var(--space-2);
      border: 0;
      background: transparent;
    }

    .folder-chip {
      display: block;
      flex: 1 1 0;
      min-width: 0;
    }

    .folder-chip {
      border: 0 !important;
      background: transparent !important;
      box-shadow: none !important;
      padding: 0;
    }

    .folder-chip ::ng-deep .tpi-btn {
      width: 100%;
      height: 2rem;
      min-height: 2rem;
      justify-content: center;
      border: 1px solid transparent !important;
      box-shadow: none !important;
      background: transparent !important;
    }

    .folder-inbox ::ng-deep .tpi-btn {
      border-color: var(--tpi-success) !important;
      color: var(--tpi-success) !important;
    }

    .folder-spam ::ng-deep .tpi-btn {
      border-color: var(--tpi-danger) !important;
      color: var(--tpi-danger) !important;
    }

    .folder-inbox[aria-pressed='true'] ::ng-deep .tpi-btn,
    .folder-inbox ::ng-deep .tpi-btn[aria-pressed='true'] {
      background: color-mix(in srgb, var(--tpi-success) 14%, transparent) !important;
    }

    .folder-spam[aria-pressed='true'] ::ng-deep .tpi-btn,
    .folder-spam ::ng-deep .tpi-btn[aria-pressed='true'] {
      background: color-mix(in srgb, var(--tpi-danger) 14%, transparent) !important;
    }

    .folder-count {
      margin-inline-start: var(--space-1);
    }

    /* "Solicitudes pendientes" on the left, how many are new on the right. */
    .requests-heading {
      display: flex;
      align-items: baseline;
      justify-content: space-between;
      gap: var(--space-2);
      padding: 0 var(--space-1);
      font-family: var(--font-ui);
      font-size: var(--fs-small);
    }

    .requests-heading-label {
      color: var(--text-muted);
      font-weight: 600;
      letter-spacing: 0.08em;
      text-transform: uppercase;
    }

    .requests-heading-new {
      color: var(--tpi-success);
      font-weight: 600;
    }

    .requests-list {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .request {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      min-width: 0;
      padding: var(--space-2) var(--space-3);
      border-radius: var(--radius-control);
    }

    .request-body {
      display: flex;
      flex: 1 1 auto;
      flex-direction: column;
      gap: 2px;
      min-width: 0;
    }

    .request-name {
      overflow: hidden;
      color: var(--text-primary);
      font-family: var(--font-ui);
      font-size: var(--fs-ui);
      font-weight: 600;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    /* A long preview or group name wraps instead of widening the narrow panel. */
    .request-text {
      overflow-wrap: anywhere;
      color: var(--text-muted);
      font-size: var(--fs-small);
    }

    .request-actions {
      display: flex;
      flex: 0 0 auto;
      align-items: center;
      gap: var(--space-1);
    }

    .request-accept.tpi-btn {
      color: var(--tpi-primary);
    }

    .request-decline.tpi-btn {
      color: var(--tpi-danger);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatPanelRequestsComponent {
  /** Folder on screen. */
  readonly folder = input<MessageRequestFolder>('INBOX');
  /** Message requests of the folder on screen. */
  readonly requests = input<readonly MessageRequest[]>([]);
  /** Invitations to friend groups, listed with the received requests. */
  readonly invitations = input<readonly GroupInvitation[]>([]);
  /** How many requests wait in SPAM, for its chip. */
  readonly spamCount = input(0);
  /** Ids of the requests and invitations whose answer is in flight; their buttons wait. */
  readonly pendingIds = input<ReadonlySet<string>>(new Set());
  /** A read of requests or invitations failed: an empty list may not mean there are none. */
  readonly failed = input(false);

  readonly folderChange = output<MessageRequestFolder>();
  /** Asks to read the requests and the invitations again. */
  readonly retry = output<void>();
  readonly acceptRequest = output<MessageRequest>();
  readonly declineRequest = output<MessageRequest>();
  readonly acceptInvitation = output<GroupInvitation>();
  readonly declineInvitation = output<GroupInvitation>();

  private readonly i18n = inject(I18nPort);
  /** Stands for a person Users could not name. */
  protected readonly someone = this.i18n.translate('chat.requests.someone');

  /** What the folder on screen holds. */
  readonly count = computed(
    () => this.requests().length + (this.folder() === 'INBOX' ? this.invitations().length : 0),
  );

  pickFolder(value: string): void {
    if (value === 'INBOX' || value === 'SPAM') {
      this.folderChange.emit(value);
    }
  }
}
