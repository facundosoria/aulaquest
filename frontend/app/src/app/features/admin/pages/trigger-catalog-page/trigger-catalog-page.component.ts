import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { NotificationTrigger } from '../../data-access/notification-trigger.models';
import { NotificationTriggerService } from '../../data-access/notification-trigger.service';
import { TriggerFormModalComponent } from '../../ui/trigger-form-modal/trigger-form-modal.component';
import { TriggerStatusDialogComponent } from '../../ui/trigger-status-dialog/trigger-status-dialog.component';
import { userErrorMessage } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';

/**
 * ADMIN page component for managing the Notification Trigger Catalog.
 * Provides views for loading, empty, error, and loaded states with trigger listings.
 * Serves as the UI integration entry point for creation (T17), status/template editing (T18),
 * and accessible keyboard navigation with focus restoration (T19).
 */
@Component({
  selector: 'app-trigger-catalog-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericBadge,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    GenericEmptyState,
    GenericCallout,
    TriggerFormModalComponent,
    TriggerStatusDialogComponent,
    TPipe,
  ],
  template: `
    <section class="catalog-page" aria-labelledby="catalog-heading">
      <header class="page-header">
        <div class="header-titles">
          <h1 id="catalog-heading" class="page-title">{{ 'admin.triggers.catalog.title' | t }}</h1>
          <p class="page-subtitle">{{ 'admin.triggers.catalog.subtitle' | t }}</p>
        </div>
        <div class="header-actions">
          <generic-button
            variant="primary"
            size="md"
            (click)="onCreateTrigger()"
            [attr.aria-label]="'admin.triggers.catalog.createAria' | t"
          >
            {{ 'admin.triggers.catalog.newTrigger' | t }}
          </generic-button>
        </div>
      </header>

      @if (triggersResource.isLoading() && !triggersResource.hasValue()) {
        <div class="state-container loading-state" role="status" aria-busy="true">
          <span class="tpi-sr-only">{{ 'admin.triggers.catalog.loading' | t }}</span>
          <generic-skeleton variant="text" [lines]="5" aria-hidden="true" />
        </div>
      } @else if (triggersResource.error()) {
        <div class="state-container error-state" role="alert" aria-live="assertive">
          <generic-callout tone="danger" [title]="'admin.triggers.catalog.loadErrorTitle' | t">
            <p>{{ 'admin.triggers.catalog.loadErrorText' | t }}</p>
            <div class="callout-actions">
              <generic-button
                variant="ghost"
                size="sm"
                (click)="onRetry()"
                [attr.aria-label]="'admin.triggers.catalog.retryAria' | t"
              >
                {{ 'admin.triggers.catalog.retry' | t }}
              </generic-button>
            </div>
          </generic-callout>
        </div>
      } @else if (isEmpty()) {
        <div
          class="state-container empty-state"
          role="region"
          [attr.aria-label]="'admin.triggers.catalog.emptyRegion' | t"
        >
          <generic-empty-state
            [title]="'admin.triggers.catalog.emptyTitle' | t"
            [description]="'admin.triggers.catalog.emptyText' | t"
          >
            <div action>
              <generic-button
                variant="primary"
                size="sm"
                (click)="onCreateTrigger()"
                [attr.aria-label]="'admin.triggers.catalog.createFirstAria' | t"
              >
                {{ 'admin.triggers.catalog.newTrigger' | t }}
              </generic-button>
            </div>
          </generic-empty-state>
        </div>
      } @else {
        <generic-table
          rowKey="triggerId"
          [columns]="columns()"
          [rows]="rows()"
          [searchable]="false"
          [pageSize]="rows().length"
          [caption]="'admin.triggers.catalog.caption' | t"
          [emptyMessage]="'admin.triggers.catalog.emptyTitle' | t"
        >
          <ng-template genericTableCell="triggerName" let-row>
            @let trigger = triggerOf(row);
            <div class="trigger-info-cell">
              <span class="trigger-name">{{ trigger.triggerName }}</span>
            </div>
          </ng-template>

          <ng-template genericTableCell="templateId" let-row>
            @if (triggerOf(row).templateId) {
              <span class="template-state">{{ 'admin.triggers.catalog.assigned' | t }}</span>
            } @else {
              <span class="template-state">{{ 'admin.triggers.catalog.noTemplate' | t }}</span>
            }
          </ng-template>

          <ng-template genericTableCell="type" let-row>
            @if (triggerOf(row).systemRequired) {
              <generic-badge tone="gold" appearance="soft" size="sm">
                {{ 'admin.triggers.catalog.protected' | t }}
              </generic-badge>
            } @else {
              <span class="configurable-label">
                {{ 'admin.triggers.catalog.configurable' | t }}
              </span>
            }
          </ng-template>

          <ng-template genericTableCell="status" let-row>
            @let trigger = triggerOf(row);
            <generic-badge
              [tone]="trigger.status === 'ACTIVO' ? 'success' : 'neutral'"
              appearance="soft"
              size="sm"
            >
              {{ statusLabel(trigger.status) }}
            </generic-badge>
          </ng-template>

          <ng-template genericTableCell="actions" let-row>
            @let trigger = triggerOf(row);
            <div class="actions-group">
              @if (trigger.status === 'ACTIVO') {
                <generic-button
                  variant="ghost"
                  size="sm"
                  [disabled]="trigger.systemRequired"
                  [ariaLabel]="
                    (trigger.systemRequired
                      ? 'admin.triggers.catalog.requiredAria'
                      : 'admin.triggers.catalog.pauseAria'
                    ) | t: { name: trigger.triggerName }
                  "
                  (click)="onOpenStatusDialog(trigger)"
                >
                  {{ 'admin.triggers.catalog.pause' | t }}
                </generic-button>
              } @else {
                <generic-button
                  variant="primary"
                  size="sm"
                  [ariaLabel]="
                    'admin.triggers.catalog.activateAria' | t: { name: trigger.triggerName }
                  "
                  (click)="onOpenStatusDialog(trigger)"
                >
                  {{ 'admin.triggers.catalog.activate' | t }}
                </generic-button>
              }
              <generic-button
                variant="ghost"
                size="sm"
                [ariaLabel]="'admin.triggers.catalog.editAria' | t: { name: trigger.triggerName }"
                (click)="onEditTrigger(trigger.triggerId)"
              >
                {{ 'admin.triggers.catalog.edit' | t }}
              </generic-button>
            </div>
          </ng-template>
        </generic-table>
      }

      <!-- Create & Edit modal integration for T17/T18/T19 -->
      @if (activeModal() === 'create') {
        <app-trigger-form-modal
          mode="create"
          (saved)="onCloseModal()"
          (cancelled)="onCloseModal()"
        />
      }

      @if (activeModal() === 'edit' && selectedTrigger()) {
        <app-trigger-form-modal
          mode="edit"
          [trigger]="selectedTrigger()"
          (saved)="onCloseModal()"
          (cancelled)="onCloseModal()"
        />
      }

      <!-- Status confirmation dialog for T18/T19 -->
      @if (statusDialogTrigger()) {
        <app-trigger-status-dialog
          [trigger]="statusDialogTrigger()!"
          [submitting]="statusSubmitting()"
          [error]="statusError()"
          (confirmed)="onConfirmStatusChange($event)"
          (cancelled)="onCloseStatusDialog()"
        />
      }
    </section>
  `,
  styles: [
    `
      :host {
        display: block;
      }

      .catalog-page {
        display: grid;
        gap: var(--page-gap);
      }

      .page-header {
        display: flex;
        justify-content: space-between;
        align-items: flex-start;
        gap: 1rem;
        flex-wrap: wrap;
      }

      .page-title {
        font-size: 1.5rem;
        font-weight: 700;
        margin: 0;
        color: var(--tpi-text, #111827);
      }

      .page-subtitle {
        font-size: 0.875rem;
        margin: 0.25rem 0 0;
        color: var(--tpi-text-secondary, #6b7280);
      }

      .state-container {
        padding: 3rem 1rem;
        display: flex;
        justify-content: center;
        align-items: center;
      }

      .callout-actions {
        margin-top: 0.75rem;
      }

      .trigger-info-cell {
        display: flex;
        flex-direction: column;
        gap: 0.25rem;
      }

      .trigger-name {
        font-weight: 600;
        color: var(--tpi-text, #111827);
      }

      .channel-label {
        font-weight: 500;
        color: var(--tpi-text-secondary, #4b5563);
      }

      .configurable-label {
        font-size: 0.8125rem;
        color: var(--tpi-text-secondary, #6b7280);
      }

      .actions-group {
        display: flex;
        gap: 0.5rem;
        justify-content: flex-end;
        align-items: center;
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TriggerCatalogPageComponent {
  private readonly triggerService = inject(NotificationTriggerService);
  private readonly i18n = inject(I18nPort);

  /** Stores previous active element for accessible focus restoration (A11Y-14) */
  private lastActiveElement: HTMLElement | null = null;

  /** Reactive resource query loading catalog triggers */
  readonly triggersResource = this.triggerService.triggersResource;

  /** Unwrapped trigger items or empty list */
  readonly triggers = computed<NotificationTrigger[]>(() => {
    const res = this.triggersResource.value();
    if (!res) {
      return [];
    }
    // Handle either direct array or ApiResponse wrapper
    if (Array.isArray(res)) {
      return res;
    }
    const maybeEnveloped = res as { data?: NotificationTrigger[] };
    return maybeEnveloped.data ?? [];
  });

  /** Columns of the catalog; the cells render the trigger itself, looked up by its id. */
  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (name: string): string => this.i18n.t(`admin.triggers.catalog.columns.${name}`);
    return [
      { key: 'triggerName', header: header('trigger') },
      { key: 'templateId', header: header('template'), priority: 'secondary' },
      { key: 'channel', header: header('channel'), priority: 'secondary' },
      { key: 'type', header: header('type'), priority: 'secondary' },
      { key: 'status', header: header('status') },
      { key: 'actions', header: header('actions'), align: 'right' },
    ];
  });

  /** Label of a trigger status; an unknown value is shown as the backend sent it. */
  statusLabel(status: string): string {
    const key = `admin.triggers.catalog.statusValue.${status}`;
    return this.i18n.has(key) ? this.i18n.t(key) : status;
  }

  /** Table rows: simple values, plus the id that finds the trigger behind each row. */
  readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.triggers().map(trigger => ({
      triggerId: trigger.triggerId,
      triggerName: trigger.triggerName,
      templateId: trigger.templateId,
      channel:
        trigger.channel === 'IN_APP'
          ? this.i18n.t('admin.triggers.catalog.channelInApp')
          : trigger.channel,
      type: this.i18n.t(
        trigger.systemRequired
          ? 'admin.triggers.catalog.protected'
          : 'admin.triggers.catalog.configurable',
      ),
      status: trigger.status,
      actions: null,
    }));
  });

  private readonly triggersById = computed(
    () => new Map(this.triggers().map(trigger => [trigger.triggerId, trigger])),
  );

  /** The trigger a table row stands for. */
  triggerOf(row: GenericTableRow): NotificationTrigger {
    return this.triggersById().get(String(row['triggerId']))!;
  }

  /** Whether the catalog is loaded but has 0 items */
  readonly isEmpty = computed<boolean>(() => {
    return (
      !this.triggersResource.isLoading() &&
      !this.triggersResource.error() &&
      this.triggers().length === 0
    );
  });

  /** Active management modal state: 'create' | 'edit' | null */
  readonly activeModal = signal<'create' | 'edit' | null>(null);

  /** Currently selected triggerId for edit flow */
  readonly selectedTriggerId = signal<string | null>(null);

  /** Selected trigger model instance for edit mode */
  readonly selectedTrigger = computed<NotificationTrigger | null>(() => {
    const id = this.selectedTriggerId();
    if (!id) {
      return null;
    }
    return this.triggers().find(t => t.triggerId === id) ?? null;
  });

  /** Trigger target of the status transition dialog */
  readonly statusDialogTrigger = signal<NotificationTrigger | null>(null);

  /** The status change is on its way: the dialog keeps its buttons disabled meanwhile. */
  readonly statusSubmitting = signal(false);

  /** Why the last status change failed; shown inside the dialog, which stays open. */
  readonly statusError = signal<string | null>(null);

  /**
   * Opens the create trigger flow (T17/T19 entry point).
   */
  onCreateTrigger(): void {
    this.captureActiveElement();
    this.activeModal.set('create');
  }

  /**
   * Opens the edit trigger flow with the target triggerId (T17/T18/T19 entry point).
   *
   * @param triggerId Technical identifier of the trigger to edit.
   */
  onEditTrigger(triggerId: string): void {
    this.captureActiveElement();
    this.selectedTriggerId.set(triggerId);
    this.activeModal.set('edit');
  }

  /**
   * Opens the activation/deactivation confirmation dialog (T18/T19).
   *
   * @param trigger target trigger.
   */
  onOpenStatusDialog(trigger: NotificationTrigger): void {
    this.captureActiveElement();
    this.statusError.set(null);
    this.statusDialogTrigger.set(trigger);
  }

  /**
   * Closes the activation/deactivation confirmation dialog and restores focus.
   */
  onCloseStatusDialog(): void {
    this.statusDialogTrigger.set(null);
    this.statusError.set(null);
    this.restoreActiveElement();
  }

  /**
   * Confirms activation or deactivation of the selected trigger (T18/T19). Only a confirmed change
   * closes the dialog: a failed one keeps it open, with the reason typed and the error inside.
   *
   * @param reason mandatory audit modification reason.
   */
  onConfirmStatusChange(reason: string): void {
    const target = this.statusDialogTrigger();
    if (!target || this.statusSubmitting()) {
      return;
    }

    const nextStatus = target.status === 'ACTIVO' ? 'INACTIVO' : 'ACTIVO';
    this.statusSubmitting.set(true);
    this.statusError.set(null);
    this.triggerService
      .updateTrigger(target.triggerId, {
        status: nextStatus,
        reason,
      })
      .subscribe({
        next: () => {
          this.statusSubmitting.set(false);
          this.statusDialogTrigger.set(null);
          this.triggerService.reload();
          this.restoreActiveElement();
        },
        error: (err: unknown) => {
          this.statusSubmitting.set(false);
          this.statusError.set(
            userErrorMessage(
              err,
              this.i18n,
              this.i18n.t('admin.triggers.catalog.statusChangeFailed'),
            ),
          );
          // The trigger may have changed meanwhile: the list behind the dialog shows it as it is.
          this.triggerService.reload();
        },
      });
  }

  /**
   * Closes active modal, refreshes catalog data, and restores focus (A11Y-14).
   */
  onCloseModal(): void {
    this.activeModal.set(null);
    this.selectedTriggerId.set(null);
    this.triggerService.reload();
    this.restoreActiveElement();
  }

  /**
   * Retries fetching the trigger catalog after a network or API failure (UI-07, UI-10).
   */
  onRetry(): void {
    this.triggerService.reload();
  }

  /**
   * Captures the element that had focus before opening an overlay (A11Y-14).
   */
  private captureActiveElement(): void {
    if (typeof document !== 'undefined') {
      this.lastActiveElement = document.activeElement as HTMLElement | null;
    }
  }

  /**
   * Restores focus to the element that was focused prior to overlay opening (A11Y-14).
   */
  private restoreActiveElement(): void {
    if (this.lastActiveElement) {
      const el = this.lastActiveElement;
      setTimeout(() => {
        el.focus();
        this.lastActiveElement = null;
      });
    }
  }
}
