import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';

import { emailOfCredential } from '../../../../core/google/google-credential';
import { I18nPort } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { AccountLinksState } from '../../data-access/account-links.state';
import { GoogleLinkApi } from '../../data-access/google-link.api';
import { GoogleAccountCardComponent } from './google-account-card.component';

const ERROR_KEYS: Record<string, string> = {
  'google-already-linked': 'profile.googleAccount.errors.alreadyLinked',
  'google-subject-taken': 'profile.googleAccount.errors.subjectTaken',
  'secondary-email-taken': 'profile.googleAccount.errors.emailTaken',
  'institutional-email': 'profile.googleAccount.errors.institutional',
  'invalid-google-credential': 'profile.googleAccount.errors.invalidCredential',
  'google-unavailable': 'profile.googleAccount.errors.unavailable',
  'invalid-code': 'profile.googleAccount.errors.invalidCode',
  'too-many-attempts': 'profile.googleAccount.errors.tooManyAttempts',
};

/**
 * Owns the Google account requests. The card stays free of HTTP. Google only
 * links after the institutional code is confirmed, so `code_required` is a
 * step, not an outcome: the profile is read again only once the code is right.
 * It does not read the profile on creation: the profile page seeds the shared
 * state with the `/me` it already loaded.
 */
@Component({
  selector: 'app-google-account-panel',
  standalone: true,
  imports: [GoogleAccountCardComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-google-account-card
      [linked]="state.googleLinked()"
      [email]="state.googleEmail()"
      [busy]="busy()"
      [codeStep]="codeStep()"
      [replacementOpen]="replacementOpen()"
      (credential)="onCredential($event)"
      (unavailable)="onUnavailable()"
      (codeSubmit)="confirm($event)"
      (codeCancel)="cancelCode()"
      (unlinkConfirm)="unlink()"
      (replacementAccept)="acceptReplacement()"
      (replacementCancel)="cancelReplacement()"
    />
  `,
})
export class GoogleAccountPanelComponent {
  protected readonly state = inject(AccountLinksState);
  private readonly api = inject(GoogleLinkApi);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  protected readonly busy = signal(false);
  protected readonly codeStep = signal(false);
  protected readonly replacementOpen = signal(false);
  private credential = '';

  /**
   * The address in the token is read only to decide whether to warn first: the
   * backend verifies the token. A token that cannot be read is sent as is, and
   * the backend answers `replacement-required` if a notice was needed.
   */
  protected onCredential(credential: string): void {
    this.credential = credential;
    const secondary = this.state.secondaryEmail();
    const reported = emailOfCredential(credential);
    if (secondary && reported && secondary !== reported) {
      this.replacementOpen.set(true);
      return;
    }
    this.request(false);
  }

  protected acceptReplacement(): void {
    this.replacementOpen.set(false);
    this.request(true);
  }

  protected cancelReplacement(): void {
    this.replacementOpen.set(false);
    this.credential = '';
  }

  protected onUnavailable(): void {
    this.toast.error(this.i18n.t(ERROR_KEYS['google-unavailable']));
  }

  protected confirm(code: string): void {
    this.busy.set(true);
    this.api.confirm(code).subscribe({
      next: () => {
        this.busy.set(false);
        this.codeStep.set(false);
        this.credential = '';
        this.toast.success(this.i18n.t('profile.googleAccount.linkedToast'));
        this.state.reload();
      },
      error: (error: unknown) => this.fail(error),
    });
  }

  protected cancelCode(): void {
    this.codeStep.set(false);
    this.credential = '';
  }

  protected unlink(): void {
    this.busy.set(true);
    this.api.unlink().subscribe({
      next: () => {
        this.busy.set(false);
        this.toast.success(this.i18n.t('profile.googleAccount.unlinkedToast'));
        this.state.reload();
      },
      error: (error: unknown) => {
        if (error instanceof ApiError && error.slug === 'google-not-linked') {
          this.busy.set(false);
          this.toast.error(this.i18n.t('profile.googleAccount.errors.notLinked'));
          this.state.reload();
          return;
        }
        this.fail(error);
      },
    });
  }

  private request(acceptReplacement: boolean): void {
    this.busy.set(true);
    this.api.request(this.credential, acceptReplacement).subscribe({
      next: () => {
        this.busy.set(false);
        this.codeStep.set(true);
      },
      error: (error: unknown) => {
        if (error instanceof ApiError && error.slug === 'replacement-required') {
          this.busy.set(false);
          this.replacementOpen.set(true);
          return;
        }
        this.fail(error);
      },
    });
  }

  private fail(error: unknown): void {
    this.busy.set(false);
    const slug = error instanceof ApiError ? error.slug : null;
    const key = (slug ? ERROR_KEYS[slug] : undefined) ?? 'profile.googleAccount.errors.unknown';
    const seconds = error instanceof ApiError ? error.problem.retryAfterSeconds : undefined;
    const wait =
      slug === 'too-many-attempts' && seconds !== undefined
        ? ` ${this.i18n.t('auth.login.errors.retryIn', { seconds })}`
        : '';
    this.toast.error(this.i18n.t(key) + wait);
  }
}
