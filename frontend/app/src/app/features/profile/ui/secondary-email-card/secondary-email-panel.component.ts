import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';

import { I18nPort } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { AccountLinksState } from '../../data-access/account-links.state';
import { SecondaryEmailApi } from '../../data-access/secondary-email.api';
import {
  SecondaryEmailCardComponent,
  SecondaryEmailOutcome,
} from '../secondary-email-card/secondary-email-card.component';

const ERROR_KEYS: Record<string, string> = {
  'secondary-email-taken': 'profile.secondaryEmail.errors.taken',
  'institutional-email': 'profile.secondaryEmail.errors.institutional',
  'same-as-main-email': 'profile.secondaryEmail.errors.sameAsMain',
  'secondary-not-verified': 'profile.secondaryEmail.errors.notVerified',
  'secondary-already-verified': 'profile.secondaryEmail.errors.alreadyVerified',
  'secondary-not-found': 'profile.secondaryEmail.errors.notFound',
  'pending-mismatch': 'profile.secondaryEmail.errors.mismatch',
  'invalid-code': 'profile.secondaryEmail.errors.invalidCode',
  'too-many-attempts': 'profile.secondaryEmail.errors.tooManyAttempts',
};

/** Failures at confirm that are about the address, not the code: the address has to change. */
const ADDRESS_ERROR_SLUGS = new Set([
  'secondary-email-taken',
  'institutional-email',
  'same-as-main-email',
  'pending-mismatch',
]);

/**
 * Owns the backup-email requests. The profile page is not assembled here;
 * this panel is what gets mounted later, and it keeps the card free of HTTP.
 * It does not read the profile on creation: the profile page seeds the shared
 * state with the `/me` it already loaded, and this panel reloads it only after
 * its own changes.
 */
@Component({
  selector: 'app-secondary-email-panel',
  standalone: true,
  imports: [SecondaryEmailCardComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-secondary-email-card
      [email]="state.secondaryEmail()"
      [verified]="state.secondaryVerified()"
      [busy]="busy()"
      [outcome]="outcome()"
      [googleLinked]="googleAsBackup()"
      [googleEmail]="state.googleEmail()"
      [unlinkRequired]="unlinkRequired()"
      [error]="errorKey()"
      [retryEmail]="retryEmail()"
      (opened)="outcome.set(null); errorKey.set(null)"
      (edited)="errorKey.set(null)"
      (emailSubmit)="request($event)"
      (unlinkAccepted)="request($event, true)"
      (codeSubmit)="confirm($event)"
      (codeCancel)="cancelCode()"
      (resend)="resend()"
      (remove)="remove()"
    />
  `,
})
export class SecondaryEmailPanelComponent {
  private readonly api = inject(SecondaryEmailApi);
  protected readonly state = inject(AccountLinksState);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  /** Google is linked and its address is the backup address; not so when it is the main e-mail. */
  protected readonly googleAsBackup = computed(
    () => this.state.googleLinked() && !this.state.googleOnMainEmail(),
  );
  protected readonly busy = signal(false);
  protected readonly unlinkRequired = signal(false);
  protected readonly outcome = signal<SecondaryEmailOutcome | null>(null);
  /** A failure of the address or the code, shown on its field instead of in a toast. */
  protected readonly errorKey = signal<string | null>(null);
  /** The code was refused because of the address: the card reopens the drawer with it. */
  protected readonly retryEmail = signal<{ email: string } | null>(null);
  private pendingEmail = '';

  request(email: string, acceptGoogleUnlink = false): void {
    this.pendingEmail = email;
    this.unlinkRequired.set(false);
    this.errorKey.set(null);
    this.retryEmail.set(null);
    this.busy.set(true);
    this.api.request(email, acceptGoogleUnlink).subscribe({
      next: response => {
        this.busy.set(false);
        this.outcome.set(response.result);
        switch (response.result) {
          case 'code_required':
          case 'unchanged':
            return;
          case 'verification_resent':
            this.showSentNotice(this.pendingEmail);
            this.reload();
            return;
          default: {
            const unexpected: never = response.result;
            return unexpected;
          }
        }
      },
      error: (error: unknown) => {
        if (error instanceof ApiError && error.slug === 'google-unlink-required') {
          // The notice opens; no toast. Accepting it sends the address again.
          this.busy.set(false);
          this.unlinkRequired.set(true);
          return;
        }
        this.failOnField(error);
      },
    });
  }

  /** Leaves the code step without calling the backend: the row shows the saved address again. */
  protected cancelCode(): void {
    this.outcome.set(null);
    this.errorKey.set(null);
    this.pendingEmail = '';
  }

  confirm(code: string): void {
    const email = this.pendingEmail;
    this.errorKey.set(null);
    this.busy.set(true);
    this.api.confirm(email, code).subscribe({
      next: () => {
        this.busy.set(false);
        const proved = this.provedByGoogle(email);
        // Show the saved address right away, so the row does not flash the empty state until the
        // reload ends. The reload then brings the server's state.
        this.state.secondaryEmail.set(email);
        this.state.secondaryVerified.set(proved);
        this.outcome.set('confirmed');
        if (proved) {
          this.toast.success(this.i18n.t('profile.secondaryEmail.savedFromGoogle'));
        } else {
          this.showSentNotice(email);
        }
        this.reload();
      },
      error: (error: unknown) => {
        if (error instanceof ApiError && error.slug && ADDRESS_ERROR_SLUGS.has(error.slug)) {
          // The address is what failed, not the code: go back to it, with the reason on its field.
          this.busy.set(false);
          this.outcome.set(null);
          this.errorKey.set(this.errorKeyOf(error));
          this.retryEmail.set({ email });
          return;
        }
        this.failOnField(error);
      },
    });
  }

  protected resend(): void {
    this.busy.set(true);
    this.api.resend().subscribe({
      next: () => {
        this.busy.set(false);
        this.showSentNotice(this.state.secondaryEmail() ?? '');
        this.reload();
      },
      error: (error: unknown) => this.fail(error),
    });
  }

  protected remove(): void {
    this.busy.set(true);
    this.api.remove().subscribe({
      next: () => {
        this.busy.set(false);
        this.state.secondaryEmail.set(null);
        this.state.secondaryVerified.set(false);
        this.toast.success(this.i18n.t('profile.secondaryEmail.removed'));
        this.reload();
      },
      error: (error: unknown) => this.fail(error),
    });
  }

  /** Google already proved this mailbox, so confirm stores it verified and sends no link. */
  private provedByGoogle(email: string): boolean {
    const google = this.state.googleEmail()?.trim().toLowerCase();
    return this.googleAsBackup() && !!google && email.trim().toLowerCase() === google;
  }

  /** The link went out: say so in a toast, so the card keeps its size at every step. */
  private showSentNotice(email: string): void {
    if (!email) return;
    this.toast.success(
      this.i18n.t('profile.secondaryEmail.sentNoticeTitle'),
      this.i18n.t('profile.secondaryEmail.sentNoticeText', { email }),
    );
  }

  private reload(): void {
    this.state.reload();
  }

  /** A failure of resend or remove: the drawer is closed, so a toast is seen. */
  private fail(error: unknown): void {
    this.busy.set(false);
    this.toast.error(this.i18n.t(this.errorKeyOf(error)));
  }

  /** A failure of the address or the code: said on the field, where a toast would be hidden. */
  private failOnField(error: unknown): void {
    this.busy.set(false);
    this.errorKey.set(this.errorKeyOf(error));
  }

  private errorKeyOf(error: unknown): string {
    const slug = error instanceof ApiError ? error.slug : null;
    return (slug ? ERROR_KEYS[slug] : undefined) ?? 'profile.secondaryEmail.errors.unknown';
  }
}
