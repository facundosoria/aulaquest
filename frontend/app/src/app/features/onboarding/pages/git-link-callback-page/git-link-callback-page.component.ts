import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';

import { GenericButton } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { primaryRole } from '../../../../core/layout/navigation/navigation';
import { ApiError } from '../../../../core/models/problem-details.model';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import {
  GITHUB_EMAIL_MISMATCH_SLUG,
  githubEmailMismatchMessage,
  githubEmailMismatchOf,
  providerAccountTakenMessage,
  providerAlreadyLinkedMessage,
} from '../../data-access/git-link-errors';
import { GitLinkProvider, GitLinkService } from '../../data-access/git-link.service';
import { StudentTourService } from '../../../student-tour/student-tour.service';

/** The interceptor already sent the person to /login. Do not override that. */
const SESSION_ENDED = new Set<string>([
  'session-closed',
  'session-superseded',
  'not-authenticated',
]);

const PROVIDER_LABELS: Record<GitLinkProvider, string> = {
  GITHUB: 'GitHub',
  BITBUCKET: 'Bitbucket',
  GITLAB: 'GitLab',
};

@Component({
  selector: 'app-git-link-callback-page',
  standalone: true,
  imports: [GenericButton, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './git-link-callback-page.component.html',
  styleUrl: './git-link-callback-page.component.css',
})
export class GitLinkCallbackPageComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly authService = inject(AuthService);
  private readonly gitLinks = inject(GitLinkService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly i18n = inject(I18nPort);
  private readonly studentTour = inject(StudentTourService);

  private readonly params = this.route.snapshot.queryParamMap;
  /** Set in the constructor from the echoed state, before the first render. */
  private provider: GitLinkProvider = 'GITHUB';
  private providerLabel = 'GitHub';

  /**
   * U8 `github-email-mismatch`: the GitHub email does not match the account's.
   * Shown inline, with a retry that starts the OAuth flow again, instead of the
   * one-shot notice the other callback errors leave on the providers list.
   */
  protected readonly mismatchMessage = signal<string | null>(null);
  protected readonly retrying = signal(false);

  constructor() {
    const providerError = this.params.get('error');
    const code = this.params.get('code') ?? '';
    const state = this.params.get('state') ?? '';
    this.provider = this.resolveProvider(state);
    this.providerLabel = PROVIDER_LABELS[this.provider];
    if (providerError) {
      this.fail(this.i18n.t('onboarding.gitLink.cancelled'));
    } else if (!code || !state) {
      this.fail(this.copy()['invalid-link-state']);
    } else {
      this.complete(code, state);
    }
  }

  /**
   * Prefer the provider echoed in the OAuth state. sessionStorage does not
   * survive the Bitbucket redirect. A bare state still falls back to storage,
   * and a missing value stays GitHub.
   */
  private resolveProvider(state: string): GitLinkProvider {
    const stored = this.gitLinks.takeProvider();
    const marker = state.lastIndexOf('.');
    const suffix = marker >= 0 ? state.slice(marker + 1) : '';
    if (suffix === 'BITBUCKET' || suffix === 'GITHUB' || suffix === 'GITLAB') return suffix;
    return stored;
  }

  private copy(): Record<string, string> {
    const provider = this.providerLabel;
    const t = (key: string): string =>
      this.i18n.t(`onboarding.gitLink.errors.${key}`, { provider });
    return {
      'invalid-link-state': t('invalidState'),
      'link-user-mismatch': t('userMismatch'),
      'provider-already-linked': providerAlreadyLinkedMessage(this.i18n, provider),
      'provider-account-taken': providerAccountTakenMessage(this.i18n, provider),
      'provider-not-linked': t('notLinked'),
      'provider-not-supported': t('notSupported'),
      'provider-unavailable': t('unavailable'),
    };
  }

  private complete(code: string, state: string): void {
    this.gitLinks.callback(this.provider, { code, state }).subscribe({
      next: () => {
        const backTo = this.returnTo();
        if (backTo === 'onboarding') {
          // The onboarding ends whatever the refresh answers, so its failure is not worth a toast.
          this.authService.refresh({ quiet: true }).subscribe({
            next: () => this.finishOnboarding(),
            error: () => this.finishOnboarding(),
          });
          return;
        }
        this.gitLinks.rememberNotice({
          kind: 'success',
          message: this.i18n.t('onboarding.gitLink.success', { provider: this.providerLabel }),
        });
        void this.router.navigateByUrl('/profile');
      },
      error: (error: unknown) => {
        if (error instanceof ApiError && error.slug && SESSION_ENDED.has(error.slug)) return;
        if (error instanceof ApiError && error.slug === GITHUB_EMAIL_MISMATCH_SLUG) {
          this.mismatchMessage.set(
            githubEmailMismatchMessage(
              this.i18n,
              githubEmailMismatchOf(error.problem),
              this.providerLabel,
            ),
          );
          return;
        }
        if (error instanceof ApiError) {
          const message = error.slug ? this.copy()[error.slug] : undefined;
          this.fail(message ?? this.i18n.t('onboarding.gitLink.errors.generic'));
        } else {
          this.fail(this.i18n.t('onboarding.gitLink.errors.generic'));
        }
      },
    });
  }

  /** Restarts the OAuth flow after a mismatch, with a fresh single-use code. */
  protected retry(): void {
    if (this.retrying()) return;
    this.retrying.set(true);
    const backTo = this.returnTo();
    this.gitLinks.start(this.provider).subscribe({
      next: response => {
        this.gitLinks.rememberReturn(backTo);
        this.gitLinks.rememberProvider(this.provider);
        this.redirectTo(response.authorizationUrl);
      },
      error: () => {
        this.retrying.set(false);
        this.fail(this.i18n.t('onboarding.gitLink.errors.restart'));
      },
    });
  }

  /** Overridable seam so specs never navigate the jsdom window. */
  protected redirectTo(url: string): void {
    window.location.assign(url);
  }

  /** Refresh writes claims from /me and would put the gate back if it ran last. */
  private finishOnboarding(): void {
    const isStudent = primaryRole(this.tokenStore.roles()) === 'STUDENT';
    if (isStudent) this.studentTour.queueAfterOnboarding();
    this.authService.patchOnboardingClaims();
    void this.router.navigateByUrl(
      this.tokenStore.gitLinkRequired() && isStudent ? '/onboarding/equipo' : '/dashboard',
    );
  }

  private fail(message: string): void {
    this.leaveWithNotice('error', message);
  }

  /** The list on profile or onboarding shows the notice. No separate screen. */
  private leaveWithNotice(kind: 'success' | 'error', message: string): void {
    this.gitLinks.rememberNotice({ kind, message });
    const backTo = this.returnTo();
    void this.router.navigateByUrl(backTo === 'onboarding' ? '/onboarding' : '/profile');
  }

  private returnTo(): 'onboarding' | 'profile' {
    return (
      this.gitLinks.takeReturn() ?? (this.tokenStore.onboardingPending() ? 'onboarding' : 'profile')
    );
  }
}
