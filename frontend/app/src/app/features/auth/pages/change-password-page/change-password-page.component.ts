import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

import {
  GenericButton,
  GenericCard,
  GenericConfirmModal,
  GenericSubtitle,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { signOutLoginPath } from '../../../../core/auth/auth-navigation.util';
import { AuthService } from '../../../../core/auth/auth.service';
import { TPipe } from '../../../../core/i18n';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ChangePasswordFormComponent } from '../../ui/change-password-form/change-password-form.component';

/** `/change-password`: where the forced change lands; the profile opens the same form in a drawer. */
@Component({
  selector: 'app-change-password-page',
  standalone: true,
  imports: [
    ChangePasswordFormComponent,
    GenericButton,
    GenericCard,
    GenericConfirmModal,
    GenericSubtitle,
    GenericTitle,
    TPipe,
  ],
  templateUrl: './change-password-page.component.html',
  styleUrl: './change-password-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChangePasswordPageComponent {
  private readonly tokenStore = inject(TokenStoreService);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);

  protected readonly forced = computed(() => this.tokenStore.mustChangePassword());
  protected readonly logoutConfirmOpen = signal(false);

  /**
   * The forced change has no other way out: `/login` sends a session back to the gate. Signing out
   * ends the session on the server (like `/account-pending`), and the gate waits for the next login.
   */
  protected confirmLogout(): void {
    // Read before signing out: the session still knows the organization the person returns to.
    const loginPath = signOutLoginPath(this.router, this.tokenStore);
    this.authService.logout().subscribe({
      next: () => void this.router.navigateByUrl(loginPath),
      error: () => void this.router.navigateByUrl(loginPath),
    });
  }
}
