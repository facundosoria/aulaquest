import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  OnDestroy,
  OnInit,
  signal,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCheckbox,
  GenericInput,
  GenericOtpInput,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import {
  authScopedPath,
  defaultAuthenticatedPath,
} from '../../../../core/auth/auth-navigation.util';
import { AlternateCodeRequest } from '../../../../core/models/auth.model';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { LoginFlowState } from '../../../../core/services/login-flow-state.service';
import {
  RECOVERY_CODE,
  RECOVERY_CODE_CHAR,
  RECOVERY_CODE_MAX_LENGTH,
  tidyRecoveryCode,
} from '../../../../core/utils/recovery-code';
import {
  VERIFICATION_CODE,
  VERIFICATION_CODE_CHAR,
  VERIFICATION_CODE_LENGTH,
} from '../../../../core/utils/verification-code';
import { ToastService } from '../../../../core/services/toast.service';
import { CodeFieldDirective } from '../../../../core/ui/code-field/code-field.directive';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { AUTH_HELP_TOPICS } from '../../help-topics';
import { AuthCardHead } from '../../ui/auth-card-head/auth-card-head';
import { AuthStageController } from '../../ui/auth-stage/auth-stage.controller';

const CHALLENGE_TTL_SECONDS = 5 * 60;
/** How long a code of an authenticator app lasts: the RFC 6238 step, the same for every app. */
const APP_CODE_SECONDS = 30;
/** With this much of the verification left, an app user is told when it expires too. */
const EXPIRY_WARNING_SECONDS = 60;
/** How long the success step stays on screen before entering the app (matches the CSS). */
const DONE_MS = 1200;
/** Longer stay when the success step also explains that the device was not remembered. */
const DONE_WITH_NOTICE_MS = 3500;
/** How long the mascot looks startled after a wrong code. */
const OOPS_MS = 700;

/** Verification-code step of the login flow. */
@Component({
  selector: 'app-verify-2fa-page',
  standalone: true,
  imports: [
    CodeFieldDirective,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCheckbox,
    GenericInput,
    GenericOtpInput,
    FormsModule,
    HelpHintComponent,
    TPipe,
    AuthCardHead,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './verify-2fa-page.component.html',
  styleUrl: './verify-2fa-page.component.css',
})
export class Verify2faPageComponent implements OnInit, OnDestroy {
  protected readonly help = AUTH_HELP_TOPICS;
  private readonly authService = inject(AuthService);
  private readonly loginFlowState = inject(LoginFlowState);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly stage = inject(AuthStageController, { optional: true });
  private readonly toast = inject(ToastService);

  /** What each field takes: nothing else, and nothing past the length, can be typed or pasted. */
  protected readonly codeLength = VERIFICATION_CODE_LENGTH;
  protected readonly codeChar = VERIFICATION_CODE_CHAR;
  protected readonly recoveryMaxLength = RECOVERY_CODE_MAX_LENGTH;
  protected readonly recoveryChar = RECOVERY_CODE_CHAR;

  protected readonly maskedEmail = signal(this.loginFlowState.pending()?.maskedEmail ?? '');
  protected readonly alternateAvailable = signal(
    this.loginFlowState.pending()?.alternateAvailable ?? false,
  );
  protected readonly code = signal('');
  /** The administrator allows remembering the device; without it the checkbox is not offered. */
  protected readonly rememberDeviceAllowed = computed(
    () => this.loginFlowState.pending()?.rememberDeviceAllowed === true,
  );
  /** Unchecked by default: a shared computer must not become trusted by accident. */
  protected readonly rememberDevice = signal(false);
  /** The device was asked to be remembered but the server did not save it. */
  protected readonly rememberNotSaved = signal(false);
  /** The person answers with an authenticator app: nothing was mailed. */
  protected readonly usesApp = computed(
    () => this.loginFlowState.pending()?.secondFactor === 'TOTP',
  );
  /** Typing a recovery code instead of the six digits of the app. */
  protected readonly recoveryMode = signal(false);
  protected readonly recoveryCode = signal('');
  protected readonly loading = signal(false);
  protected readonly done = signal(false);
  protected readonly errorMessage = signal<string | null>(null);
  protected readonly secondsLeft = signal(CHALLENGE_TTL_SECONDS);
  /** Seconds until the code of the app changes. It follows the clock, as the app does. */
  protected readonly cycleLeft = signal(this.untilNextAppCode());

  private intervalId?: ReturnType<typeof setInterval>;
  private alignTimer?: ReturnType<typeof setTimeout>;
  private doneTimer?: ReturnType<typeof setTimeout>;

  ngOnInit(): void {
    if (!this.loginFlowState.pending()) {
      void this.router.navigateByUrl(authScopedPath(this.router, 'login'));
      return;
    }

    this.startCountdown();
  }

  /** Asks the backend to send the live challenge to the chosen mailbox. */
  sendTo(channel: AlternateCodeRequest['channel']): void {
    const pending = this.loginFlowState.pending();
    if (!pending || this.loading()) return;
    const previousMask = this.maskedEmail();
    const previousAlternate = this.alternateAvailable();
    this.loading.set(true);
    this.authService.sendAlternateCode({ challengeId: pending.challengeId, channel }).subscribe({
      next: response => {
        this.loading.set(false);
        this.maskedEmail.set(response.maskedEmail);
        this.alternateAvailable.set(response.alternateAvailable);
        this.secondsLeft.set(CHALLENGE_TTL_SECONDS);
        this.errorMessage.set(null);
        this.startCountdown();
        if (channel === 'SECONDARY') {
          this.toast.success(this.i18n.t('auth.verify.sentToSecondary'));
        }
      },
      error: (error: unknown) => {
        this.loading.set(false);
        this.maskedEmail.set(previousMask);
        this.alternateAvailable.set(previousAlternate);
        this.explainSendFailure(error);
      },
    });
  }

  private explainSendFailure(error: unknown): void {
    if (!(error instanceof ApiError)) {
      this.errorMessage.set(this.i18n.t('auth.verify.errors.network'));
      return;
    }
    if (error.slug === 'secondary-not-verified') {
      this.toast.error(this.i18n.t('auth.verify.errors.secondaryNotVerified'));
      return;
    }
    if (error.slug === 'account-suspended') {
      this.errorMessage.set(this.i18n.t('auth.login.errors.accountSuspended'));
      return;
    }
    if (error.slug === 'too-many-attempts') {
      this.errorMessage.set(
        this.i18n.t('auth.verify.errors.tooManyAttempts', {
          seconds: error.problem.retryAfterSeconds ?? 60,
        }),
      );
      return;
    }
    this.errorMessage.set(this.i18n.t('auth.verify.errors.resendFailed'));
  }

  ngOnDestroy(): void {
    clearTimeout(this.alignTimer);
    clearInterval(this.intervalId);
    clearTimeout(this.doneTimer);
  }

  private startCountdown(): void {
    clearTimeout(this.alignTimer);
    clearInterval(this.intervalId);
    this.cycleLeft.set(this.untilNextAppCode());
    // The first tick waits for the next second of the clock, so the 30 s counter changes at
    // the same instant as the code in the phone and not up to a second after it.
    this.alignTimer = setTimeout(
      () => {
        this.tick();
        if (this.secondsLeft() > 0) this.intervalId = setInterval(() => this.tick(), 1000);
      },
      1000 - (Date.now() % 1000),
    );
  }

  private tick(): void {
    this.cycleLeft.set(this.untilNextAppCode());
    this.secondsLeft.update(seconds => Math.max(seconds - 1, 0));
    if (this.secondsLeft() === 0) {
      clearInterval(this.intervalId);
      this.intervalId = undefined;
      this.errorMessage.set(this.i18n.t('auth.verify.errors.expired'));
    }
  }

  /** The app shows its own code, which changes every 30 s: that is the clock that matters. */
  protected readonly showCycle = computed(() => this.usesApp() && !this.recoveryMode());
  /**
   * The e-mail code expires, so its clock is always there. A code of the app or a recovery
   * code does not: only this step does, so it is mentioned once it is close.
   */
  protected readonly showExpiry = computed(
    () => !this.usesApp() || this.secondsLeft() <= EXPIRY_WARNING_SECONDS,
  );
  protected readonly formattedCycle = computed(
    () => `0:${this.cycleLeft().toString().padStart(2, '0')}`,
  );

  private untilNextAppCode(): number {
    return APP_CODE_SECONDS - (Math.floor(Date.now() / 1000) % APP_CODE_SECONDS);
  }

  protected readonly formattedCountdown = computed(() => {
    const total = this.secondsLeft();
    const minutes = Math.floor(total / 60);
    const seconds = total % 60;
    return `${minutes}:${seconds.toString().padStart(2, '0')}`;
  });

  updateCode(value: string): void {
    this.code.set(value);
    if (VERIFICATION_CODE.test(value)) {
      this.submit();
    }
  }

  /** Keeps what the person typed, without spaces and in capitals, as the codes are printed. */
  updateRecovery(value: string): void {
    this.recoveryCode.set(tidyRecoveryCode(value));
  }

  /** Switches between the code of the app and a recovery code, and drops the last error. */
  toggleRecovery(): void {
    this.modeToggled.set(true);
    this.recoveryMode.update(on => !on);
    this.errorMessage.set(null);
  }

  protected readonly canSubmit = computed(() => {
    if (this.loading() || this.secondsLeft() === 0) return false;
    return this.recoveryMode()
      ? RECOVERY_CODE.test(this.recoveryCode())
      : VERIFICATION_CODE.test(this.code());
  });

  /** The person changed the way of answering, so there is something to announce. */
  private readonly modeToggled = signal(false);

  /** What a screen reader hears when the way of answering changes, and not when the page opens. */
  protected readonly modeAnnouncement = computed(() => {
    if (!this.usesApp() || !this.modeToggled()) return '';
    return this.recoveryMode() ? 'auth.verify.totp.modeRecovery' : 'auth.verify.totp.modeApp';
  });

  submit(): void {
    const pending = this.loginFlowState.pending();
    if (!pending || !this.canSubmit()) {
      return;
    }

    this.errorMessage.set(null);
    this.loading.set(true);
    const code = this.recoveryMode() ? this.recoveryCode() : this.code();
    // Read here, not on the click: the code auto-submits at the sixth digit.
    const rememberDevice = this.rememberDeviceAllowed() && this.rememberDevice();

    this.authService
      .verify2fa({
        challengeId: pending.challengeId,
        code,
        ...(rememberDevice ? { rememberDevice } : {}),
      })
      .subscribe({
        next: session => {
          this.loading.set(false);
          const notSaved = rememberDevice && session.trustedDevice === false;
          this.rememberNotSaved.set(notSaved);
          const target = pending.returnUrl ?? defaultAuthenticatedPath(this.router);
          this.loginFlowState.clear();
          clearInterval(this.intervalId);
          this.done.set(true);
          this.stage?.react('happy');
          this.doneTimer = setTimeout(
            () => void this.router.navigateByUrl(target),
            notSaved ? DONE_WITH_NOTICE_MS : DONE_MS,
          );
        },
        error: (error: unknown) => {
          this.loading.set(false);
          this.stage?.react('oops', OOPS_MS);
          if (error instanceof ApiError) {
            // The backend answers a malformed code with `validation`: for the person it is just a
            // wrong code, not a network failure.
            if (error.slug === 'invalid-code' || error.slug === 'validation') {
              this.errorMessage.set(
                this.i18n.t(
                  this.usesApp() ? 'auth.verify.totp.errors.invalid' : 'auth.verify.errors.invalid',
                ),
              );
            } else if (error.slug === 'too-many-attempts') {
              this.errorMessage.set(
                this.i18n.t('auth.verify.errors.tooManyAttempts', {
                  seconds: error.problem.retryAfterSeconds ?? 60,
                }),
              );
            } else if (error.slug === 'account-suspended') {
              // Suspended between the password and the code: the code can never work.
              this.errorMessage.set(this.i18n.t('auth.login.errors.accountSuspended'));
            } else {
              this.errorMessage.set(this.i18n.t('auth.verify.errors.network'));
            }
          } else {
            this.errorMessage.set(this.i18n.t('auth.verify.errors.network'));
          }
        },
      });
  }

  backToLogin(): void {
    const goBack = (): void => {
      this.loginFlowState.clear();
      void this.router.navigateByUrl(authScopedPath(this.router, 'login'));
    };
    if (this.stage) this.stage.turn(goBack);
    else goBack();
  }
}
