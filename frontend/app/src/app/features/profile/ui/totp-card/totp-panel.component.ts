import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';

import { I18nPort } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { TotpApi, TotpSetup, TotpStatus } from '../../data-access/totp.api';
import { TotpCardComponent } from './totp-card.component';

const ERROR_KEYS: Record<string, string> = {
  'invalid-code': 'profile.totp.errors.invalidCode',
  'invalid-password': 'profile.totp.errors.invalidPassword',
  'too-many-attempts': 'profile.totp.errors.tooManyAttempts',
  'totp-already-active': 'profile.totp.errors.alreadyActive',
  'totp-not-active': 'profile.totp.errors.notActive',
  'totp-setup-required': 'profile.totp.errors.setupRequired',
  'totp-setup-conflict': 'profile.totp.errors.setupConflict',
};

/**
 * Owns the authenticator-app requests. The card stays free of HTTP, and the
 * key and the recovery codes live here only while the side panel is open.
 */
@Component({
  selector: 'app-totp-panel',
  standalone: true,
  imports: [TotpCardComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-totp-card
      [status]="status()"
      [busy]="busy()"
      [setup]="setup()"
      [recoveryCodes]="recoveryCodes()"
      [error]="error()"
      [loadFailed]="loadFailed()"
      (retry)="retry()"
      (setupSubmit)="startSetup($event)"
      (confirmSubmit)="confirm($event)"
      (regenerateSubmit)="regenerate($event)"
      (disableSubmit)="disable($event.password, $event.code)"
      (dismissed)="forget()"
    />
  `,
})
export class TotpPanelComponent {
  private readonly api = inject(TotpApi);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  /** The read of the status: once when the panel opens, again after every change. */
  private readonly statusResource = this.api.statusResource();

  /**
   * What the card shows. A mutation answer writes it right away, and each successful read
   * replaces it. A failed read keeps what was already known and warns with a toast.
   */
  protected readonly status = linkedSignal<TotpStatus | undefined, TotpStatus | null>({
    source: () => (this.statusResource.hasValue() ? this.statusResource.value() : undefined),
    computation: (fresh, previous) => fresh ?? previous?.value ?? null,
  });
  protected readonly busy = signal(false);
  protected readonly setup = signal<TotpSetup | null>(null);
  protected readonly recoveryCodes = signal<string[] | null>(null);
  protected readonly error = signal<string | null>(null);
  /** The read of the status failed and there is nothing to show yet, so the card offers to retry. */
  protected readonly loadFailed = computed(
    () => this.statusResource.status() === 'error' && !this.status(),
  );

  constructor() {
    // A failed refresh keeps the last known status on screen, so it warns that it may be out of
    // date. With nothing to show yet the card offers to retry instead.
    effect(() => {
      if (this.statusResource.status() === 'error' && untracked(() => this.status())) {
        this.toast.warning(this.i18n.t('profile.totp.refreshFailed'));
      }
    });
  }

  protected startSetup(password: string): void {
    this.run(this.api.setup(password), setup => {
      this.busy.set(false);
      this.setup.set(setup);
    });
  }

  protected confirm(code: string): void {
    this.run(this.api.confirm(code), ({ recoveryCodes }) => this.showCodes(recoveryCodes));
  }

  protected regenerate(code: string): void {
    this.run(this.api.regenerateRecoveryCodes(code), ({ recoveryCodes }) =>
      this.showCodes(recoveryCodes),
    );
  }

  protected disable(password: string, code: string): void {
    this.run(this.api.disable(password, code), () => {
      this.busy.set(false);
      // The answer is enough to know it is off: the card does not wait for the read below.
      this.status.set({ enabled: false, pending: false, recoveryCodesRemaining: 0 });
      this.toast.success(this.i18n.t('profile.totp.disabled'));
      this.statusResource.reload();
    });
  }

  /** The side panel closed: the key and the codes are not kept anywhere. */
  protected forget(): void {
    this.setup.set(null);
    this.recoveryCodes.set(null);
    this.error.set(null);
  }

  protected retry(): void {
    this.statusResource.reload();
  }

  /** Shows the new codes. The status is set from the answer, and the read only refreshes it. */
  private showCodes(codes: string[]): void {
    this.busy.set(false);
    this.setup.set(null);
    this.recoveryCodes.set(codes);
    this.status.set({ enabled: true, pending: false, recoveryCodesRemaining: codes.length });
    this.statusResource.reload();
  }

  /** Runs one command: clears the last error, marks the card busy and stops if the panel closes. */
  private run<T>(request: Observable<T>, onSuccess: (answer: T) => void): void {
    this.error.set(null);
    this.busy.set(true);
    request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: onSuccess,
      error: (error: unknown) => this.fail(error),
    });
  }

  private fail(error: unknown): void {
    this.busy.set(false);
    const slug = error instanceof ApiError ? error.slug : null;
    const key = (slug ? ERROR_KEYS[slug] : undefined) ?? 'profile.totp.errors.unknown';
    this.error.set(this.i18n.t(key));
  }
}
