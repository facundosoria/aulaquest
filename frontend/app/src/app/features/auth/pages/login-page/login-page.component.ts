import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, throwError } from 'rxjs';

import { GenericButton, GenericCallout, GenericInput } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import {
  authScopedPath,
  defaultAuthenticatedPath,
  safeAuthReturnUrl,
} from '../../../../core/auth/auth-navigation.util';
import { SessionNoticeService } from '../../../../core/auth/session-notice.service';
import { TPipe } from '../../../../core/i18n';
import { isLoginChallenge } from '../../../../core/models/auth.model';
import {
  ApiError,
  errorStatusMessageKey,
  httpStatusOf,
} from '../../../../core/models/problem-details.model';
import { LoginFlowState } from '../../../../core/services/login-flow-state.service';
import { AuthCardHead } from '../../ui/auth-card-head/auth-card-head';
import { GoogleLoginComponent } from '../../ui/google-login/google-login.component';
import { AuthStageController } from '../../ui/auth-stage/auth-stage.controller';

/** i18n keys of the banner shown when the user lands here after being signed out. */
const REASON_KEYS: Record<string, string> = {
  'session-superseded': 'auth.login.reasons.sessionSuperseded',
  'session-closed': 'auth.login.reasons.sessionClosed',
  'account-suspended': 'auth.login.reasons.accountSuspended',
  'not-authenticated': 'auth.login.reasons.notAuthenticated',
  'password-changed': 'auth.login.reasons.passwordChanged',
  onboarded: 'auth.login.reasons.onboarded',
  'session-expired': 'auth.session.expired',
  'session-restore-failed': 'auth.session.restoreFailed',
};

/** How long the mascot looks startled after a failed attempt. */
const OOPS_MS = 700;

/** Password step of the login and two-factor authentication flow. */
@Component({
  selector: 'app-login-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericInput,
    ReactiveFormsModule,
    RouterLink,
    TPipe,
    AuthCardHead,
    GoogleLoginComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './login-page.component.html',
  styleUrl: './login-page.component.css',
})
export class LoginPageComponent {
  private readonly formBuilder = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  private readonly sessionNotice = inject(SessionNoticeService);
  private readonly loginFlowState = inject(LoginFlowState);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly stage = inject(AuthStageController, { optional: true });
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  protected readonly form = this.formBuilder.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', [Validators.required]],
  });

  protected readonly loading = signal(false);
  /** i18n key of the error to show. */
  protected readonly errorKey = signal<string | null>(null);
  protected readonly retryAfter = signal<number | null>(null);
  protected readonly forgotPasswordUrl = authScopedPath(this.router, 'forgot-password');
  private readonly queryParams = toSignal(this.route.queryParamMap);
  protected readonly banner = computed(() => {
    // Without a reason in the URL (the login was opened directly), a session lost at boot still shows.
    const reason = this.queryParams()?.get('reason') ?? this.sessionNotice.lossReason();
    return reason ? (REASON_KEYS[reason] ?? null) : null;
  });

  protected goToForgot(event: MouseEvent): void {
    this.stage?.turnLink(event, () => void this.router.navigateByUrl(this.forgotPasswordUrl));
  }

  submit(): void {
    if (this.loading()) return;
    // The typed value is never rewritten: the backend counts every attempt before it checks the
    // password, so the exact input goes first and edge spaces are only a fallback (see below).
    const exactPassword = this.form.controls.password.value;
    const trimmedPassword = exactPassword.trim();
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.stage?.react('oops', OOPS_MS);
      afterNextRender(
        () => this.host.nativeElement.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus(),
        { injector: this.injector },
      );
      return;
    }

    this.errorKey.set(null);
    this.retryAfter.set(null);
    this.loading.set(true);
    const { email } = this.form.getRawValue();

    this.authService
      .login({ email, password: exactPassword })
      .pipe(
        // Accounts created with edge spaces in their password sign in on the first, exact attempt.
        // Only when the exact input is rejected and trimming changes it (an accidental space)
        // is it tried once more trimmed.
        catchError((error: unknown) =>
          trimmedPassword !== '' &&
          trimmedPassword !== exactPassword &&
          error instanceof ApiError &&
          error.slug === 'invalid-credentials'
            ? this.authService.login({ email, password: trimmedPassword })
            : throwError(() => error),
        ),
      )
      .subscribe({
        next: response => {
          const returnUrl = safeAuthReturnUrl(
            this.router,
            this.route.snapshot.queryParamMap.get('returnUrl'),
          );
          if (!isLoginChallenge(response)) {
            // A trusted-device cookie skipped the second factor: the session is already open.
            this.loginFlowState.clear();
            void this.router
              .navigateByUrl(returnUrl ?? defaultAuthenticatedPath(this.router))
              .finally(() => this.loading.set(false));
            return;
          }
          const challenge = response;
          // Stays loading until the code screen opens, so a second submit can't start another challenge.
          this.loginFlowState.set({
            challengeId: challenge.challengeId,
            email,
            returnUrl,
            maskedEmail: challenge.maskedEmail,
            channel: challenge.channel,
            alternateAvailable: challenge.alternateAvailable,
            secondFactor: challenge.secondFactor ?? 'EMAIL',
            rememberDeviceAllowed: challenge.rememberDeviceAllowed ?? false,
          });
          const goToCode = (): void => {
            void this.router
              .navigateByUrl(authScopedPath(this.router, 'verify-code'))
              .finally(() => this.loading.set(false));
          };
          if (this.stage) this.stage.turn(goToCode);
          else goToCode();
        },
        error: (error: unknown) => {
          this.loading.set(false);
          this.stage?.react('oops', OOPS_MS);
          if (!(error instanceof ApiError)) {
            // No ProblemDetails: either no answer at all, or an error page the server answered with.
            const status = httpStatusOf(error);
            this.errorKey.set(
              status === 0
                ? 'auth.login.errors.network'
                : status !== null && status >= 500
                  ? errorStatusMessageKey(status)
                  : 'auth.login.errors.generic',
            );
            return;
          }
          switch (error.slug) {
            case 'invalid-credentials':
              this.errorKey.set('auth.login.errors.invalidCredentials');
              break;
            case 'account-suspended':
              this.errorKey.set('auth.login.errors.accountSuspended');
              break;
            case 'too-many-attempts':
              this.retryAfter.set(error.problem.retryAfterSeconds ?? 60);
              this.errorKey.set('auth.login.errors.tooManyAttempts');
              break;
            case 'validation':
              this.errorKey.set('auth.login.errors.validation');
              break;
            default:
              this.errorKey.set('auth.login.errors.generic');
          }
        },
      });
  }
}
