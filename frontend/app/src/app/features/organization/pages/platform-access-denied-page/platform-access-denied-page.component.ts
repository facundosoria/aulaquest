import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { Router } from '@angular/router';

import { GenericButton, GenericEmptyState } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { TPipe } from '../../../../core/i18n';

/** Explains why a signed-in platform account cannot open organization management. */
@Component({
  selector: 'app-platform-access-denied-page',
  standalone: true,
  imports: [GenericButton, GenericEmptyState, TPipe],
  styleUrl: './platform-access-denied-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <main aria-labelledby="platform-access-denied-title">
      <h1 id="platform-access-denied-title">
        {{ 'organization.platform.accessDeniedTitle' | t }}
      </h1>
      <generic-empty-state [description]="'organization.platform.accessDeniedDescription' | t" />
      <generic-button variant="secondary" (click)="signOut()">
        {{ 'navbar.account.signOut' | t }}
      </generic-button>
    </main>
  `,
})
export class PlatformAccessDeniedPageComponent {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  protected signOut(): void {
    this.auth.logout().subscribe({
      next: () => void this.router.navigateByUrl('/platform/login'),
      error: () => void this.router.navigateByUrl('/platform/login'),
    });
  }
}
