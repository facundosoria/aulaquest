import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { Router } from '@angular/router';
import { catchError, of, switchMap } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericIcon,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import {
  authScopedPath,
  defaultAuthenticatedPath,
} from '../../../../core/auth/auth-navigation.util';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { LanguageSwitcherComponent } from '../../../../core/layout/language-switcher/language-switcher.component';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { TermsService } from '../../data-access/terms.service';
import { TermsAcceptanceComponent } from '../../ui/terms-acceptance/terms-acceptance.component';

/** What keeps its own click: a press on any of these is not a press on the card. */
const OWN_CLICK = 'button, a, input, select, textarea, app-language-switcher';

/**
 * Mandatory gate (`gatesGuard`'s 4th check, scenarios 2a/5b/6): never accepted, or the active
 * version's `enforcementDate` already passed. Unlike the registration forms, there is no
 * checkbox here — the backend already decided this blocks, so the choice is just Accept or
 * reject (DEC-T03: rejecting is logging out, with the same gate waiting on the next login).
 *
 * The whole card is a click target that opens the terms drawer, so there is little to aim at;
 * the version box inside it is the real, keyboard-reachable button.
 */
@Component({
  selector: 'app-accept-terms-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericIcon,
    GenericConfirmModal,
    GenericTitle,
    TermsAcceptanceComponent,
    LanguageSwitcherComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './accept-terms-page.component.html',
  styleUrl: './accept-terms-page.component.css',
  host: { '(click)': 'openFromCard($event)', '(keydown)': 'openFromKey($event)' },
})
export class AcceptTermsPageComponent {
  private readonly injector = inject(Injector);
  private readonly authService = inject(AuthService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly termsService = inject(TermsService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);

  protected readonly role = computed(() => this.tokenStore.roles()[0] ?? 'STUDENT');
  /** `versionCode` the shared widget resolved; null while it is unknown/unavailable. */
  protected readonly termsVersion = signal<string | null>(null);
  protected readonly rejectConfirmOpen = signal(false);
  protected readonly busy = signal(false);
  protected readonly errorMessage = signal<string | null>(null);
  private readonly terms = viewChild(TermsAcceptanceComponent);
  private readonly acceptedHistoryEnabled = computed(() => this.termsVersion() !== null);
  private readonly acceptedHistory = this.termsService.acceptedTermsHistoryResource(() =>
    this.acceptedHistoryEnabled(),
  );
  /** A failed optional history read only hides the label and never blocks accepting current terms. */
  protected readonly acceptedBefore = computed(() => {
    const versionCode = this.termsVersion();
    if (!versionCode || this.acceptedHistory.error()) return false;
    return (
      this.acceptedHistory
        .value()
        ?.content.some(
          event => event.eventType === 'ACCEPTED' && event.versionCode !== versionCode,
        ) ?? false
    );
  });

  /** The widget resolved the current version; the history resource fetches reactively. */
  protected onVersionResolved(versionCode: string | null): void {
    this.termsVersion.set(versionCode);
  }

  /** Enter or Space on the focused card itself (not on a control inside it) opens the terms. */
  protected openFromKey(event: KeyboardEvent): void {
    const target = event.target;
    if (!(target instanceof Element) || !target.matches('.accept-terms-card')) return;
    if (event.key !== 'Enter' && event.key !== ' ') return;
    event.preventDefault();
    this.terms()?.open();
  }

  /** A press anywhere on the card, outside its own controls, opens the terms. */
  protected openFromCard(event: Event): void {
    const target = event.target;
    if (!(target instanceof Element) || !target.closest('.accept-terms-card')) return;
    // The drawer sits inside the card: pressing its backdrop closes it and must not reopen it.
    if (target.closest(OWN_CLICK) || this.terms()?.inDrawer(target)) return;
    this.terms()?.open();
  }

  protected accept(): void {
    const version = this.termsVersion();
    if (!version || this.busy()) return;
    // Closed first, so an error shows on the page instead of behind the drawer.
    this.terms()?.close();
    this.busy.set(true);
    this.errorMessage.set(null);
    this.termsService.acceptTerms(version).subscribe({
      next: () => {
        this.busy.set(false);
        this.tokenStore.patchClaims({
          termsReacceptanceRequired: false,
          newerTermsAvailable: false,
        });
        void this.router.navigateByUrl(defaultAuthenticatedPath(this.router));
      },
      error: () => {
        this.busy.set(false);
        this.errorMessage.set(this.i18n.t('auth.acceptTerms.errors.acceptFailed'));
      },
    });
  }

  /**
   * "No acepto" from inside the drawer: closed first, so the confirmation is not left behind it.
   * The drawer hands the focus back to its trigger while it closes; opening the confirmation after
   * that render keeps the focus the alertdialog sets on its own (cancel) instead of losing it.
   */
  protected askToReject(): void {
    const terms = this.terms();
    if (!terms) {
      this.rejectConfirmOpen.set(true);
      return;
    }
    terms.close();
    afterNextRender(() => this.rejectConfirmOpen.set(true), { injector: this.injector });
  }

  /** "No acepto" (DEC-T03): ending the session; the same gate repeats on the next login. */
  protected reject(): void {
    if (this.busy()) return;
    this.terms()?.close();
    this.busy.set(true);
    const loginUrl = authScopedPath(this.router, 'login');
    // The trace is best effort: a failure to leave it never keeps the person from leaving.
    this.termsService
      .rejectTerms()
      .pipe(
        catchError(() => of(undefined)),
        switchMap(() => this.authService.logout()),
      )
      .subscribe({
        next: () => void this.router.navigateByUrl(loginUrl),
        error: () => void this.router.navigateByUrl(loginUrl),
      });
  }
}
