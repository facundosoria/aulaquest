import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  model,
  output,
  signal,
  untracked,
  viewChild,
  effect,
} from '@angular/core';

import { GenericCallout, GenericConfirmModal, GenericTextarea } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

const REASON_REQUIRED = 'community.moderators.revoke.errors.reasonRequired';

/**
 * Confirmation that revokes a moderator, with a required reason. It only validates and emits;
 * the page sends the request and closes it (`open` = false) on success.
 *
 * The kit's confirm modal closes itself on confirm and has no way to veto that, so on every
 * confirm this component re-opens it synchronously. In zoneless change detection both writes
 * coalesce before the next render, so the dialog node stays untouched: a blank reason, a
 * request in flight or a 422 keep the dialog (and the typed text) in place.
 */
@Component({
  selector: 'app-community-moderator-revoke-confirm',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericCallout, GenericConfirmModal, GenericTextarea, TPipe],
  template: `
    <generic-confirm-modal
      [open]="open()"
      (openChange)="open.set($event)"
      [title]="'community.moderators.revoke.title' | t: { name: displayName() }"
      [message]="'community.moderators.revoke.message' | t"
      [confirmLabel]="
        (saving()
          ? 'community.moderators.revoke.confirming'
          : 'community.moderators.revoke.confirm'
        ) | t
      "
      [cancelLabel]="'community.moderators.revoke.cancel' | t"
      [destructive]="true"
      (confirmed)="onConfirmed()"
      (cancelled)="onCancelled()"
    >
      <p class="revoke-required">{{ 'community.moderators.revoke.requiredText' | t }}</p>

      @if (actionMessage()) {
        <generic-callout tone="danger" [live]="true">{{ actionMessage() }}</generic-callout>
      }

      <generic-textarea
        [label]="'community.moderators.revoke.reasonLabel' | t"
        [hint]="'community.moderators.revoke.reasonHint' | t"
        [placeholder]="'community.moderators.revoke.reasonPlaceholder' | t"
        [required]="true"
        [rows]="3"
        [disabled]="saving()"
        [error]="errorText()"
        [value]="reason()"
        (valueChange)="onReason($event)"
      />
    </generic-confirm-modal>
  `,
  styleUrl: './moderator-revoke-confirm.component.css',
})
export class ModeratorRevokeConfirmComponent {
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly modal = viewChild.required(GenericConfirmModal);

  /** Whether the dialog is on screen. The page sets it to false once the revoke succeeded. */
  readonly open = model(false);

  /** Name of the student being revoked, or `null` when the backend has none. */
  readonly studentName = input<string | null>(null);

  /** Whether the revoke is being sent. */
  readonly saving = input(false);

  /** i18n keys of the errors the backend attached to a field. */
  readonly serverErrors = input<Partial<Record<'revocationReason', string>>>({});

  /** i18n key of a failure that belongs to no field, or `null`. */
  readonly actionError = input<string | null>(null);

  /** The trimmed, non-empty reason the user confirmed. */
  readonly confirmed = output<string>();

  /** The user dismissed the dialog (button or Esc). */
  readonly cancelled = output<void>();

  /** The user typed, so the page can drop the server errors. */
  readonly edited = output<void>();

  protected readonly reason = signal('');

  /** Set on the first confirm; from then on the error follows the current value. */
  private readonly attempted = signal(false);

  /** Whether the user typed since the server error last changed (so it is stale). */
  private readonly editedSinceServer = linkedSignal<unknown, boolean>({
    source: this.serverErrors,
    computation: () => false,
  });

  protected readonly displayName = computed(
    () => this.studentName() ?? this.message('community.moderators.revoke.unknownStudent'),
  );

  protected readonly actionMessage = computed(() => this.message(this.actionError()));

  private readonly errorKey = computed(() => {
    const server = this.editedSinceServer() ? undefined : this.serverErrors().revocationReason;
    if (server) return server;
    return this.attempted() && !this.reason().trim() ? REASON_REQUIRED : null;
  });

  protected readonly errorText = computed(() => this.message(this.errorKey()));

  constructor() {
    // A closed dialog starts the next revoke from an empty form.
    effect(() => {
      if (!this.open()) {
        untracked(() => {
          this.attempted.set(false);
          this.reason.set('');
        });
      }
    });
    // The confirm button is disabled while saving; after a rejected reason the focus
    // would be lost, so return it to the field.
    effect(() => {
      if (this.open() && !this.saving() && this.serverErrors().revocationReason) {
        untracked(() => this.focusReason());
      }
    });
  }

  protected onReason(value: string): void {
    this.reason.set(value);
    this.editedSinceServer.set(true);
    this.edited.emit();
  }

  protected onConfirmed(): void {
    this.keepOpen();
    if (this.saving()) return;
    this.attempted.set(true);
    const reason = this.reason().trim();
    if (!reason) {
      this.focusReason();
      return;
    }
    this.confirmed.emit(reason);
  }

  protected onCancelled(): void {
    if (this.saving()) {
      this.keepOpen();
      return;
    }
    this.cancelled.emit();
  }

  private focusReason(): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>('textarea')?.focus(), {
      injector: this.injector,
    });
  }

  /**
   * Undoes the kit's self-close before the next render, so the dialog node survives.
   * TODO(ui-kit#196): replace with the kit's close veto (`closeOnConfirm` / `beforeConfirm`) once it ships.
   */
  private keepOpen(): void {
    this.modal().open.set(true);
    this.open.set(true);
  }

  private message(key: string | null): string {
    this.i18n.lang();
    return key ? this.i18n.t(key) : '';
  }
}
