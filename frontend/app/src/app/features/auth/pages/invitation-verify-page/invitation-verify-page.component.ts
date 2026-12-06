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

import { GenericButton, GenericCallout, GenericOtpInput } from '@2026-p4-fe/ui';

import { ApiError } from '../../../../core/models/problem-details.model';
import { authScopedPath } from '../../../../core/auth/auth-navigation.util';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  VERIFICATION_CODE,
  VERIFICATION_CODE_LENGTH,
} from '../../../../core/utils/verification-code';
import { InvitationFlowState } from '../../data-access/invitation-flow-state.service';
import {
  invitationErrorMessage,
  isFatalInvitationError,
} from '../../data-access/invitation-errors';
import { InvitationService } from '../../data-access/invitation.service';
import { AuthCardHead } from '../../ui/auth-card-head/auth-card-head';
import { AuthStageController } from '../../ui/auth-stage/auth-stage.controller';
import { AuthSteps } from '../../ui/auth-steps/auth-steps';

/** How long the mascot stays startled after a wrong code. */
const OOPS_MS = 600;

/** Seconds the resend button stays locked after asking for a new code. */
const RESEND_COOLDOWN_SECONDS = 30;

/**
 * Email-code step of the invitation flow, tied to the invitation token
 * instead of a login challenge, with an explicit resend action. It reuses
 * the auth stage so it stays visually in line with its neighbours.
 */
@Component({
  selector: 'app-invitation-verify-page',
  standalone: true,
  imports: [
    AuthCardHead,
    AuthSteps,
    FormsModule,
    GenericButton,
    GenericCallout,
    GenericOtpInput,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-auth-steps flow="student" current="verification" />
    <app-auth-card-head titleId="invitation-verify-title" [title]="'invitation.verify.title' | t" />

    <form class="step" (ngSubmit)="submit()" aria-labelledby="invitation-verify-title" novalidate>
      <generic-otp-input
        [length]="codeLength"
        [label]="'invitation.verify.code' | t"
        [value]="code()"
        [disabled]="loading() || fatal()"
        (valueChange)="updateCode($event)"
      />

      <div class="column">
        <generic-button
          type="button"
          variant="link"
          size="sm"
          class="resend"
          [disabled]="resending() || resendCooldown() > 0 || fatal()"
          (click)="resend()"
        >
          @if (resending()) {
            {{ 'invitation.verify.resending' | t }}
          } @else if (resendCooldown() > 0) {
            {{ 'invitation.verify.resendIn' | t: { seconds: resendCooldown() } }}
          } @else {
            {{ 'invitation.verify.resend' | t }}
          }
        </generic-button>

        @if (resentMessage()) {
          <p class="resent" role="status">{{ resentMessage() }}</p>
        }

        @if (errorMessage()) {
          <generic-callout tone="danger">{{ errorMessage() }}</generic-callout>
        }

        <div class="actions">
          <generic-button type="button" variant="ghost" size="lg" (click)="back()">
            {{ 'auth.invitationFlow.back' | t }}
          </generic-button>
          <generic-button
            type="submit"
            variant="primary"
            size="lg"
            [block]="true"
            [disabled]="!codeComplete() || loading() || fatal()"
          >
            {{ (loading() ? 'invitation.verify.verifying' : 'invitation.verify.verify') | t }}
          </generic-button>
        </div>

        @if (fatal()) {
          <generic-button type="button" variant="ghost" (click)="backToLogin()">
            {{ 'invitation.verify.goToLogin' | t }}
          </generic-button>
        }
      </div>
    </form>
  `,
  styleUrl: './invitation-verify-page.component.css',
})
export class InvitationVerifyPageComponent implements OnInit, OnDestroy {
  private readonly flow = inject(InvitationFlowState);
  private readonly invitationService = inject(InvitationService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  /** Present when the page renders inside the auth stage; without it every change is immediate. */
  private readonly stage = inject(AuthStageController, { optional: true });

  protected readonly code = signal('');
  protected readonly codeLength = VERIFICATION_CODE_LENGTH;
  protected readonly codeComplete = computed(() => VERIFICATION_CODE.test(this.code()));
  protected readonly loading = signal(false);
  protected readonly resending = signal(false);
  protected readonly errorMessage = signal<string | null>(null);
  protected readonly resentMessage = signal<string | null>(null);
  protected readonly resendCooldown = signal(0);
  /** A spent or locked invitation can no longer succeed from this screen. */
  protected readonly fatal = signal(false);

  private intervalId?: ReturnType<typeof setInterval>;

  ngOnInit(): void {
    if (!this.flow.token()) {
      void this.router.navigateByUrl(authScopedPath(this.router, 'invitation'));
    }
  }

  ngOnDestroy(): void {
    if (this.intervalId) {
      clearInterval(this.intervalId);
    }
  }

  /** Keeps the code typed or pasted (the field only lets digits in) and verifies it once complete. */
  updateCode(value: string): void {
    this.code.set(value);
    if (VERIFICATION_CODE.test(value)) this.submit();
  }

  submit(): void {
    const token = this.flow.token();
    if (!token || !this.codeComplete() || this.loading() || this.fatal()) return;

    this.errorMessage.set(null);
    this.resentMessage.set(null);
    this.loading.set(true);
    this.invitationService.verifyOtp(token, this.code()).subscribe({
      next: () => {
        this.loading.set(false);
        const next = authScopedPath(this.router, 'invitation/redeem');
        if (this.stage) this.stage.turn(() => void this.router.navigateByUrl(next));
        else void this.router.navigateByUrl(next);
      },
      error: (error: unknown) => {
        this.loading.set(false);
        this.stage?.react('oops', OOPS_MS);
        if (error instanceof ApiError && error.slug === 'too-many-attempts') {
          const seconds = error.problem.retryAfterSeconds ?? 60;
          this.errorMessage.set(this.i18n.t('invitation.verify.tooManyAttempts', { seconds }));
          return;
        }
        if (isFatalInvitationError(error)) {
          this.fatal.set(true);
        }
        this.errorMessage.set(
          invitationErrorMessage(error, this.i18n.t('invitation.verify.verifyFailed'), this.i18n),
        );
      },
    });
  }

  resend(): void {
    const token = this.flow.token();
    if (!token || this.resending() || this.resendCooldown() > 0 || this.fatal()) return;

    this.errorMessage.set(null);
    this.resentMessage.set(null);
    this.resending.set(true);
    this.invitationService.resendOtp(token).subscribe({
      next: () => {
        this.resending.set(false);
        this.resentMessage.set(this.i18n.t('invitation.verify.resent'));
        this.startCooldown();
      },
      error: (error: unknown) => {
        this.resending.set(false);
        if (isFatalInvitationError(error)) {
          this.fatal.set(true);
        }
        this.errorMessage.set(
          invitationErrorMessage(error, this.i18n.t('invitation.verify.resendFailed'), this.i18n),
        );
      },
    });
  }

  /**
   * Back to the invitation screen. The account already exists, so the registration is not
   * repeated: the invitation is read again and it offers to resume where it was left.
   */
  back(): void {
    if (this.loading()) return;
    this.flow.setPeek(null);
    const target = authScopedPath(this.router, 'invitation');
    if (this.stage) this.stage.turn(() => void this.router.navigateByUrl(target));
    else void this.router.navigateByUrl(target);
  }

  backToLogin(): void {
    this.flow.clear();
    void this.router.navigateByUrl(authScopedPath(this.router, 'login'));
  }

  private startCooldown(): void {
    this.resendCooldown.set(RESEND_COOLDOWN_SECONDS);
    if (this.intervalId) {
      clearInterval(this.intervalId);
    }
    this.intervalId = setInterval(() => {
      this.resendCooldown.update(seconds => {
        if (seconds <= 1) {
          if (this.intervalId) {
            clearInterval(this.intervalId);
            this.intervalId = undefined;
          }
          return 0;
        }
        return seconds - 1;
      });
    }, 1000);
  }
}
