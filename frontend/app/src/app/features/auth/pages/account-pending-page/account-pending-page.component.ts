import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { GenericButton, GenericCallout, GenericConfirmModal, GenericTitle } from '@2026-p4-fe/ui';
import { AuthService } from '../../../../core/auth/auth.service';
import { authScopedPath } from '../../../../core/auth/auth-navigation.util';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { TPipe } from '../../../../core/i18n';

type CheckState = 'idle' | 'checking' | 'error' | 'still-pending' | 'now-active';

/**
 * Pending account gate screen. Shown when the session exists but the account
 * is not fully active yet (email verification pending, or padrón validation
 * still in progress on the Cursos side).
 */
@Component({
  selector: 'app-account-pending-page',
  standalone: true,
  imports: [GenericButton, GenericCallout, GenericConfirmModal, GenericTitle, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './account-pending-page.component.html',
  styleUrl: './account-pending-page.component.css',
})
export class AccountPendingPageComponent {
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly loginUrl = authScopedPath(this.router, 'login');

  private readonly checkRequested = signal(false);
  protected readonly statusResource = this.authService.meResource(() => this.checkRequested());
  protected readonly checkState = computed<CheckState>(() => {
    if (!this.checkRequested()) return 'idle';
    if (this.statusResource.isLoading()) return 'checking';
    if (this.statusResource.error()) return 'error';
    return this.statusResource.value()?.accountStatus === 'ACTIVE' ? 'now-active' : 'still-pending';
  });
  protected readonly accountStatus = computed(() =>
    this.statusResource.error()
      ? this.tokenStore.accountStatus()
      : (this.statusResource.value()?.accountStatus ?? this.tokenStore.accountStatus()),
  );
  protected readonly isPendingEmail = computed(() => this.accountStatus() === 'PENDING_EMAIL');
  protected readonly logoutConfirmOpen = signal(false);

  checkStatus(): void {
    if (this.checkRequested()) {
      this.statusResource.reload();
      return;
    }
    this.checkRequested.set(true);
  }

  /**
   * Goes back to /login after killing the session on the server. Without the
   * logout, the old session (S1) stays alive in Redis: when the next login
   * mints S2, any delayed request still carrying S1 answers
   * session-superseded and its broadcast takes down even the tab holding the
   * live session.
   */
  reLogin(): void {
    this.authService.logout().subscribe({
      next: () => void this.router.navigateByUrl(this.loginUrl),
      error: () => void this.router.navigateByUrl(this.loginUrl),
    });
  }

  protected requestLogout(): void {
    this.logoutConfirmOpen.set(true);
  }

  protected confirmLogout(): void {
    this.reLogin();
  }
}
