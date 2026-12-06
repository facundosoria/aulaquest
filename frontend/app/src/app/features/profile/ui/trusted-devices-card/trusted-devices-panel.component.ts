import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';

import { I18nPort } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import {
  TrustedDevice,
  TrustedDevicesApi,
  TrustedDevicesList,
} from '../../data-access/trusted-devices.api';
import { TrustedDevicesCardComponent } from './trusted-devices-card.component';

const ERROR_KEYS: Record<string, string> = {
  'trusted-device-not-found': 'profile.trustedDevices.errors.notFound',
};

/** Owns the trusted-device requests. The card stays free of HTTP. */
@Component({
  selector: 'app-trusted-devices-panel',
  standalone: true,
  imports: [TrustedDevicesCardComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (!disabledByAdmin()) {
      <app-trusted-devices-card
        [list]="list()"
        [busy]="busy()"
        [loadFailed]="loadFailed()"
        (retry)="reload()"
        (revokeOne)="revokeOne($event)"
        (revokeAll)="revokeAll()"
        [(editingId)]="editingId"
        [renameBusy]="renameBusy()"
        [renameError]="renameError()"
        (rename)="rename($event.device, $event.name)"
      />
    }
  `,
})
export class TrustedDevicesPanelComponent {
  private readonly api = inject(TrustedDevicesApi);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  private readonly devices = this.api.listResource();
  /**
   * Last list the server answered. A failed refresh keeps it on screen (the resource drops its
   * value on error), and a rename patches the row in place until the next read.
   */
  protected readonly list = linkedSignal<TrustedDevicesList | undefined, TrustedDevicesList | null>(
    {
      source: () => (this.devices.hasValue() ? this.devices.value() : undefined),
      computation: (value, previous) => value ?? previous?.value ?? null,
    },
  );
  /** The administrator turned the feature off (limit 0): the whole section is hidden. */
  protected readonly disabledByAdmin = computed(() => this.list()?.maxDevices === 0);
  protected readonly busy = signal(false);
  /** Id of the device being renamed in its row, null when no editor is open. */
  protected readonly editingId = signal<string | null>(null);
  protected readonly renameBusy = signal(false);
  /** i18n key of the validation error the backend returned for the name. */
  protected readonly renameError = signal<string | null>(null);
  /** The first read failed: nothing to show yet, so the card offers to retry. */
  protected readonly loadFailed = computed(() => !!this.devices.error() && this.list() === null);

  /** A failed refresh keeps the list on screen, so it says the list may be out of date. */
  private readonly warnStaleList = effect(() => {
    if (!this.devices.error()) return;
    if (untracked(() => this.list()) !== null) {
      this.toast.warning(this.i18n.t('profile.trustedDevices.refreshFailed'));
    }
  });

  protected reload(): void {
    this.devices.reload();
  }

  protected revokeOne(device: TrustedDevice): void {
    this.run(this.api.revoke(device.id), 'profile.trustedDevices.revokedOne');
  }

  protected rename(device: TrustedDevice, name: string | null): void {
    if (this.renameBusy()) return;
    this.renameBusy.set(true);
    this.renameError.set(null);
    this.api.rename(device.id, name).subscribe({
      next: updated => {
        this.renameBusy.set(false);
        this.list.update(list =>
          list
            ? { ...list, items: list.items.map(item => (item.id === updated.id ? updated : item)) }
            : list,
        );
        this.editingId.set(null);
        this.toast.success(this.i18n.t('profile.trustedDevices.renamed'));
      },
      error: (error: unknown) => {
        this.renameBusy.set(false);
        const slug = error instanceof ApiError ? error.slug : null;
        if (slug === 'validation') {
          // Stays in the editor, with the message next to the field.
          this.renameError.set('profile.trustedDevices.nameInvalid');
          return;
        }
        this.editingId.set(null);
        if (slug === 'trusted-device-not-found') {
          this.toast.warning(this.i18n.t(ERROR_KEYS[slug]));
          this.reload();
          return;
        }
        this.toast.error(this.i18n.t('profile.trustedDevices.errors.renameFailed'));
      },
    });
  }

  protected revokeAll(): void {
    this.run(this.api.revokeAll(), 'profile.trustedDevices.revokedAll');
  }

  private run(request: ReturnType<TrustedDevicesApi['revoke']>, successKey: string): void {
    if (this.busy()) return;
    this.busy.set(true);
    request.subscribe({
      next: () => {
        this.busy.set(false);
        this.toast.success(this.i18n.t(successKey));
        this.reload();
      },
      error: (error: unknown) => {
        this.busy.set(false);
        const slug = error instanceof ApiError ? error.slug : null;
        if (slug === 'trusted-device-not-found') {
          // It was already gone (revoked elsewhere, expired or trimmed): show the real list.
          this.toast.warning(this.i18n.t(ERROR_KEYS[slug]));
          this.reload();
          return;
        }
        this.toast.error(this.i18n.t('profile.trustedDevices.errors.unknown'));
      },
    });
  }
}
