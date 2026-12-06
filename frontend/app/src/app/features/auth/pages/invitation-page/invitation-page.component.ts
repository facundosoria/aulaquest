import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericConfirmModal,
  GenericIcon,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { authScopedPath } from '../../../../core/auth/auth-navigation.util';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { InvitationFlowState } from '../../data-access/invitation-flow-state.service';
import { invitationErrorMessage } from '../../data-access/invitation-errors';
import { isSameEmail } from '../../data-access/invitation-session';
import { InvitationKind, invitationRouteForNextStep } from '../../data-access/invitation.models';
import { InvitationService } from '../../data-access/invitation.service';
import { consumeInvitationToken } from '../../data-access/student-invitation-token';
import { AuthCardHead } from '../../ui/auth-card-head/auth-card-head';
import { AuthStageController } from '../../ui/auth-stage/auth-stage.controller';
import { AuthSteps } from '../../ui/auth-steps/auth-steps';

type Status = 'idle' | 'loading' | 'ready' | 'error';

/** Body copy shown once `peek` classified the account behind the email. */
const KIND_COPY_KEYS: Readonly<Record<InvitationKind, string>> = {
  NEW: 'invitation.page.kind.new',
  EXISTING: 'invitation.page.kind.existing',
  RESUME: 'invitation.page.kind.resume',
};

/** Call to action of the classification: one button, no fallbacks. */
const KIND_LABEL_KEYS: Readonly<Record<InvitationKind, string>> = {
  NEW: 'invitation.page.kind.newAction',
  EXISTING: 'invitation.page.kind.existingAction',
  RESUME: 'invitation.page.kind.resumeAction',
};

/**
 * Acceptance screen of the public invitation flow.
 *
 * The token is read from the URL fragment and wiped immediately. `peek` never
 * consumes the token, but it is still triggered by an explicit click — the
 * same deliberate pattern as the activation page — so mail scanners that
 * pre-visit links cannot spend the flow's rate budget.
 */
@Component({
  selector: 'app-invitation-page',
  standalone: true,
  imports: [
    AuthCardHead,
    AuthSteps,
    ErrorStateComponent,
    GenericButton,
    GenericButtonStyle,
    GenericConfirmModal,
    GenericIcon,
    RouterLink,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './invitation-page.component.html',
  styleUrl: './invitation-page.component.css',
})
export class InvitationPageComponent {
  private readonly flow = inject(InvitationFlowState);
  private readonly invitationService = inject(InvitationService);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  /** Present when the page renders inside the auth stage; without it every change is immediate. */
  private readonly stage = inject(AuthStageController, { optional: true });
  protected readonly i18n = inject(I18nPort);
  protected readonly loginUrl = authScopedPath(this.router, 'login');

  protected readonly status = signal<Status>('idle');
  protected readonly errorMessage = signal<string | null>(null);
  protected readonly loggingOut = signal(false);
  protected readonly logoutConfirmOpen = signal(false);

  /** Last `peek` answer; going back to this step reuses it instead of re-asking. */
  protected readonly peek = this.flow.peek;

  /**
   * Email of the session the browser already has, if any. The app initializer
   * restores it with a silent `GET /me` on boot, so a 401 never touches this
   * public route and simply leaves this signal null.
   */
  protected readonly sessionEmail = computed(() => this.authService.currentUser()?.email ?? null);

  /** True when a different account is logged in than the one invited. */
  protected readonly hasOtherSession = computed(() => {
    const session = this.sessionEmail();
    const invitation = this.peek()?.email;
    return session !== null && invitation !== undefined && !isSameEmail(session, invitation);
  });

  /**
   * An existing account skips most steps, so the strip would show steps it never sees. A failed
   * invitation has no flow left to show progress of.
   */
  protected readonly showSteps = computed(
    () => this.status() !== 'error' && this.peek()?.kind !== 'EXISTING',
  );

  protected readonly kindCopy = computed(() => {
    const kind = this.peek()?.kind;
    this.i18n.lang();
    return kind ? this.i18n.t(KIND_COPY_KEYS[kind]) : '';
  });

  protected readonly continueLabel = computed(() => {
    const kind = this.peek()?.kind;
    this.i18n.lang();
    return kind ? this.i18n.t(KIND_LABEL_KEYS[kind]) : '';
  });

  constructor() {
    const fromFragment = consumeInvitationToken();
    if (fromFragment) {
      if (fromFragment !== this.flow.token()) {
        this.flow.setPeek(null);
      }
      this.flow.setToken(fromFragment);
    }
    if (!this.flow.token()) {
      this.status.set('error');
      this.errorMessage.set(this.i18n.t('invitation.page.invalidLink'));
      return;
    }
    if (this.flow.peek()) {
      this.status.set('ready');
    }
  }

  /** Explicit acceptance: reads the invitation without consuming it. */
  accept(): void {
    const token = this.flow.token();
    if (!token || this.status() === 'loading') return;

    this.errorMessage.set(null);
    this.status.set('loading');
    this.invitationService.peek(token).subscribe({
      next: peek => {
        this.flow.setPeek(peek);
        this.status.set('ready');
      },
      error: (error: unknown) => {
        this.status.set('error');
        this.errorMessage.set(
          invitationErrorMessage(error, this.i18n.t('invitation.page.peekFailed'), this.i18n),
        );
      },
    });
  }

  /** Moves to the screen the account needs: registration, OTP or cohort code. */
  continueToNextStep(): void {
    const nextStep = this.peek()?.nextStep;
    if (!nextStep) return;
    const target = authScopedPath(this.router, invitationRouteForNextStep(nextStep));
    if (this.stage) this.stage.turn(() => void this.router.navigateByUrl(target));
    else void this.router.navigateByUrl(target);
  }

  /**
   * Closes the other account's session and re-renders this same page. The
   * invitation token stays where it always was — in `InvitationFlowState`
   * memory — and never goes to a query parameter or to storage.
   */
  logoutAndContinue(): void {
    if (this.loggingOut()) return;
    this.loggingOut.set(true);
    this.authService.logout().subscribe({
      next: () => {
        this.loggingOut.set(false);
        this.errorMessage.set(null);
        this.status.set(this.flow.peek() ? 'ready' : 'idle');
      },
      error: () => this.loggingOut.set(false),
    });
  }
}
