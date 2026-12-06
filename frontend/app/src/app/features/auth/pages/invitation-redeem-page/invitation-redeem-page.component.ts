import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  OnInit,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { interval, Subscription, timer } from 'rxjs';

import { GenericBadge, GenericButton, GenericCallout, GenericInput } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import {
  authScopedPath,
  defaultAuthenticatedPath,
} from '../../../../core/auth/auth-navigation.util';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { stripOrganizationRoutePrefix } from '../../../../core/organization/organization-route.util';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import {
  ENROLLMENT_WAIT_TIMEOUT_MS,
  EnrollmentWaitService,
} from '../../data-access/enrollment-wait.service';
import { InvitationFlowState } from '../../data-access/invitation-flow-state.service';
import {
  invitationErrorMessage,
  isFatalInvitationError,
} from '../../data-access/invitation-errors';
import { InvitationService } from '../../data-access/invitation.service';
import { AuthCardHead } from '../../ui/auth-card-head/auth-card-head';
import { AuthStageController } from '../../ui/auth-stage/auth-stage.controller';
import { AuthSteps } from '../../ui/auth-steps/auth-steps';

/** How long the mascot stays startled after a wrong course code. */
const OOPS_MS = 600;
/** How long the mascot celebrates the enrollment. */
const HAPPY_MS = 1600;
import { InvitationEnrollmentStatusComponent } from '../../ui/invitation-enrollment-status/invitation-enrollment-status.component';

/**
 * Last student step: exchanges the cohort code for a real session (magic
 * link) and drops the account into the existing onboarding. A course service
 * outage answers 503 without spending an attempt, so the form stays usable
 * and the student can simply retry.
 */
@Component({
  selector: 'app-invitation-redeem-page',
  standalone: true,
  imports: [
    AuthCardHead,
    AuthSteps,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericInput,
    InvitationEnrollmentStatusComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (showSteps()) {
      <app-auth-steps flow="student" [current]="phase() === 'form' ? 'course' : 'done'" />
    }
    <app-auth-card-head titleId="invitation-redeem-title" [title]="'invitation.redeem.title' | t" />
    @if (courseName()) {
      <p class="course">
        <generic-badge tone="primary">{{ courseName() }}</generic-badge>
      </p>
    }

    <div class="step">
      @if (phase() === 'form') {
        <div class="field">
          <generic-input
            [label]="'invitation.redeem.code' | t"
            [placeholder]="'invitation.redeem.codePlaceholder' | t"
            [value]="code()"
            [disabled]="loading() || fatal() || sessionFailed()"
            (valueChange)="code.set($event)"
          />
          <p class="hint">{{ 'invitation.redeem.codeHint' | t }}</p>
        </div>

        @if (errorMessage()) {
          <generic-callout tone="danger">{{ errorMessage() }}</generic-callout>
        }

        @if (sessionFailed()) {
          <generic-button
            variant="primary"
            size="lg"
            class="submit"
            [block]="true"
            (click)="enterPlatform()"
          >
            {{ 'invitation.redeem.retrySession' | t }}
          </generic-button>
        } @else if (fatal()) {
          <generic-button
            variant="ghost"
            size="lg"
            class="submit"
            [block]="true"
            (click)="backToLogin()"
          >
            {{ 'invitation.redeem.goToLogin' | t }}
          </generic-button>
        } @else {
          <generic-button
            variant="primary"
            size="lg"
            class="submit"
            [block]="true"
            [disabled]="!code().trim() || loading()"
            (click)="submit()"
          >
            {{ (loading() ? 'invitation.redeem.joining' : 'invitation.redeem.join') | t }}
          </generic-button>
        }
      } @else {
        <app-invitation-enrollment-status
          [phase]="statusPhase()"
          [courseName]="enrollmentCourseName()"
          [elapsedMs]="elapsedMs()"
          [timeoutMs]="enrollmentTimeoutMs"
          (retry)="retryEnrollmentWait()"
          (goHome)="goToDashboard()"
        ></app-invitation-enrollment-status>
      }
    </div>
  `,
  styleUrl: './invitation-redeem-page.component.css',
})
export class InvitationRedeemPageComponent implements OnInit {
  private readonly flow = inject(InvitationFlowState);
  private readonly invitationService = inject(InvitationService);
  private readonly authService = inject(AuthService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  /** Present when the page renders inside the auth stage; the mascot reacts through it. */
  private readonly stage = inject(AuthStageController, { optional: true });
  private readonly enrollmentWaitService = inject(EnrollmentWaitService);
  protected readonly i18n = inject(I18nPort);

  protected readonly peek = this.flow.peek;
  protected readonly courseName = computed(() => this.peek()?.courseName ?? '');
  /** An existing account skips the earlier steps, so the strip would show steps it never sees. */
  protected readonly showSteps = computed(() => this.peek()?.kind !== 'EXISTING');
  protected readonly code = signal('');
  protected readonly loading = signal(false);
  protected readonly errorMessage = signal<string | null>(null);
  protected readonly fatal = signal(false);
  /** The code was redeemed (the token is spent) but the session could not be restored yet. */
  protected readonly sessionFailed = signal(false);
  protected readonly phase = signal<'form' | 'waiting' | 'done' | 'timeout' | 'unreachable'>(
    'form',
  );
  protected readonly statusPhase = computed<'waiting' | 'done' | 'timeout' | 'unreachable'>(() => {
    const phase = this.phase();
    return phase === 'form' ? 'waiting' : phase;
  });
  protected readonly enrollmentCourseName = signal('');
  protected readonly elapsedMs = signal(0);
  protected readonly enrollmentTimeoutMs = ENROLLMENT_WAIT_TIMEOUT_MS;
  private enrollmentBaseline: ReadonlySet<string> | null = null;
  private enrollmentTargetCohortId: string | null = null;
  private elapsedTimer: Subscription | null = null;

  ngOnInit(): void {
    if (!this.flow.token()) {
      void this.router.navigateByUrl(authScopedPath(this.router, 'invitation'));
    }
  }

  submit(): void {
    const token = this.flow.token();
    const invitationCode = this.code().trim();
    if (!token || !invitationCode || this.loading() || this.fatal()) return;

    this.errorMessage.set(null);
    this.loading.set(true);
    this.invitationService.redeem(token, invitationCode).subscribe({
      // The spinner stays on: entering the platform (restoring the session) is part of joining.
      next: () => this.enterPlatform(),
      error: (error: unknown) => {
        this.loading.set(false);
        this.stage?.react('oops', OOPS_MS);
        if (isFatalInvitationError(error)) {
          this.fatal.set(true);
        }
        this.errorMessage.set(
          invitationErrorMessage(error, this.i18n.t('invitation.redeem.submitFailed'), this.i18n),
        );
      },
    });
  }

  backToLogin(): void {
    this.flow.clear();
    void this.router.navigateByUrl(authScopedPath(this.router, 'login'));
  }

  /** The magic link already set the session cookies; restore the claims. */
  protected enterPlatform(): void {
    const kind = this.flow.peek()?.kind;
    this.loading.set(true);
    this.sessionFailed.set(false);
    this.errorMessage.set(null);
    // restoreSession() never errors: on failure it clears the local session and
    // completes, so a missing session is what tells us it did not work.
    this.authService.restoreSession().subscribe({
      next: () =>
        this.tokenStore.isAuthenticated() ? this.afterSession(kind) : this.keepForRetry(),
      error: () => this.keepForRetry(),
    });
  }

  /** The token is already spent: keep the flow so the student can retry restoring the session. */
  private keepForRetry(): void {
    this.loading.set(false);
    this.sessionFailed.set(true);
    this.errorMessage.set(this.i18n.t('invitation.redeem.sessionFailed'));
  }

  private afterSession(kind: string | undefined): void {
    const peek = this.peek();
    const courseName = kind === 'EXISTING' ? (peek?.courseName ?? '') : '';
    const courseCohortId = kind === 'EXISTING' ? (peek?.courseCohortId ?? null) : null;
    // The session is back: the spinner of joining ends here, whatever screen comes next.
    this.loading.set(false);
    this.flow.clear();
    // A brand-new account is gated by onboarding: the auth interceptor has
    // already sent the browser there and must not be overridden.
    const currentPath = stripOrganizationRoutePrefix(this.router.url).split(/[?#]/, 1)[0] ?? '';
    if (currentPath !== '/invitation/redeem') return;

    if (kind === 'EXISTING') {
      this.enrollmentCourseName.set(courseName);
      this.enrollmentTargetCohortId = courseCohortId;
      this.phase.set('waiting');
      if (this.enrollmentTargetCohortId) {
        this.beginEnrollmentWait();
        return;
      }

      this.enrollmentWaitService
        .loadBaseline()
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe(baseline => {
          this.enrollmentBaseline = baseline;
          this.beginEnrollmentWait();
        });
      return;
    }

    void this.router.navigateByUrl(authScopedPath(this.router, 'onboarding'));
  }

  protected retryEnrollmentWait(): void {
    this.beginEnrollmentWait();
  }

  protected goToDashboard(): void {
    void this.router.navigateByUrl(defaultAuthenticatedPath(this.router));
  }

  private beginEnrollmentWait(): void {
    this.stopElapsedTimer();
    this.phase.set('waiting');
    this.elapsedMs.set(0);
    this.elapsedTimer = interval(250)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() =>
        this.elapsedMs.update(elapsed => Math.min(elapsed + 250, ENROLLMENT_WAIT_TIMEOUT_MS)),
      );

    this.enrollmentWaitService
      .waitForEnrollment({
        baseline: this.enrollmentBaseline,
        ...(this.enrollmentTargetCohortId ? { targetCohortId: this.enrollmentTargetCohortId } : {}),
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(outcome => {
        this.stopElapsedTimer();
        if (outcome === 'enrolled') {
          this.phase.set('done');
          this.stage?.react('happy', HAPPY_MS);
          timer(800)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe(() => this.goToDashboard());
          return;
        }

        this.phase.set(outcome);
      });
  }

  private stopElapsedTimer(): void {
    this.elapsedTimer?.unsubscribe();
    this.elapsedTimer = null;
  }
}
