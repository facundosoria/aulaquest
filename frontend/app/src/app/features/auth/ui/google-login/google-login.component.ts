import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';

import { AuthService } from '../../../../core/auth/auth.service';
import {
  authScopedPath,
  defaultAuthenticatedPath,
  safeAuthReturnUrl,
} from '../../../../core/auth/auth-navigation.util';
import { GoogleButtonComponent } from '../../../../core/google/google-button.component';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { isLoginChallenge } from '../../../../core/models/auth.model';
import { ApiError } from '../../../../core/models/problem-details.model';
import { LoginFlowState } from '../../../../core/services/login-flow-state.service';
import { ToastService } from '../../../../core/services/toast.service';
import { AuthStageController } from '../auth-stage/auth-stage.controller';

const ERROR_KEYS: Record<string, string> = {
  'google-not-linked': 'auth.google.errors.notLinked',
  'invalid-google-credential': 'auth.google.errors.invalidCredential',
  'google-unavailable': 'auth.google.errors.unavailable',
  'google-email-unusable': 'auth.google.errors.emailUnusable',
  'too-many-attempts': 'auth.google.errors.tooManyAttempts',
  'account-suspended': 'auth.login.errors.accountSuspended',
};

/**
 * "Continue with Google". It is its own component and is not part of the
 * password form: it exchanges Google's token for the same answer as the password
 * step. A trusted browser gets its session; any other one continues on the code
 * screen. A Google that is not linked does not create an account; the person is
 * told to link it from the profile.
 */
@Component({
  selector: 'app-google-login',
  standalone: true,
  imports: [GoogleButtonComponent, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="google">
      <p class="or" aria-hidden="true">{{ 'auth.google.or' | t }}</p>
      <app-google-button
        [label]="'auth.google.continue' | t"
        gisText="continue_with"
        [busy]="loading()"
        (credential)="signIn($event)"
        (unavailable)="onUnavailable()"
      />
    </div>
  `,
  styleUrl: './google-login.component.css',
})
export class GoogleLoginComponent {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly loginFlowState = inject(LoginFlowState);
  /** Present when the page renders inside the auth stage; without it every change is immediate. */
  private readonly stage = inject(AuthStageController, { optional: true });

  protected readonly loading = signal(false);

  protected signIn(credential: string): void {
    if (this.loading()) return;
    this.loading.set(true);
    this.auth.loginWithGoogle(credential).subscribe({
      next: response => {
        const target = safeAuthReturnUrl(
          this.router,
          this.route.snapshot.queryParamMap.get('returnUrl'),
        );
        if (!isLoginChallenge(response)) {
          // A trusted-device cookie skipped the second factor: the session is already open.
          this.loading.set(false);
          void this.router.navigateByUrl(target ?? defaultAuthenticatedPath(this.router));
          return;
        }
        // Google replaced the password, not the code: it is asked on the same screen as after a password.
        // No email was typed here, and the code screen reads the masked one the server sent.
        this.loginFlowState.set({
          challengeId: response.challengeId,
          email: '',
          returnUrl: target,
          maskedEmail: response.maskedEmail,
          channel: response.channel,
          alternateAvailable: response.alternateAvailable,
          secondFactor: response.secondFactor ?? 'EMAIL',
          rememberDeviceAllowed: response.rememberDeviceAllowed ?? false,
        });
        // Stays loading until the code screen opens, so a second pick can't start another challenge.
        const goToCode = (): void => {
          void this.router
            .navigateByUrl(authScopedPath(this.router, 'verify-code'))
            .finally(() => this.loading.set(false));
        };
        if (this.stage) this.stage.turn(goToCode);
        else goToCode();
      },
      error: (error: unknown) => this.fail(error),
    });
  }

  protected onUnavailable(): void {
    this.toast.error(this.i18n.t(ERROR_KEYS['google-unavailable']));
  }

  private fail(error: unknown): void {
    this.loading.set(false);
    // `pending-account` is not shown here: the interceptor already opens /account-pending.
    if (error instanceof ApiError && error.slug === 'pending-account') return;
    const slug = error instanceof ApiError ? error.slug : null;
    const key = (slug ? ERROR_KEYS[slug] : undefined) ?? 'auth.google.errors.unknown';
    const seconds = error instanceof ApiError ? error.problem.retryAfterSeconds : undefined;
    const wait =
      slug === 'too-many-attempts' && seconds !== undefined
        ? ` ${this.i18n.t('auth.login.errors.retryIn', { seconds })}`
        : '';
    this.toast.error(this.i18n.t(key) + wait);
  }
}
