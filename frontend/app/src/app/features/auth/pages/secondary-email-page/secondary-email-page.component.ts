import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';

import { GenericButton } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { defaultAuthenticatedPath } from '../../../../core/auth/auth-navigation.util';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { AuthShell } from '../../ui/auth-shell/auth-shell';

type Status = 'idle' | 'loading' | 'success' | 'error';

/** Public proof page. Opening it does not confirm the token. */
@Component({
  selector: 'app-secondary-email-page',
  standalone: true,
  imports: [AuthShell, GenericButton, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './secondary-email-page.component.html',
  styleUrl: './secondary-email-page.component.css',
})
export class SecondaryEmailPageComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);

  protected readonly token = this.route.snapshot.queryParamMap.get('token') ?? '';
  protected readonly status = signal<Status>(this.token ? 'idle' : 'error');
  protected readonly message = signal(
    this.token ? '' : this.i18n.t('auth.secondaryEmailLink.missing'),
  );
  /** A failure that may pass on its own can be tried again; a dead or missing link cannot. */
  protected readonly canRetry = signal(false);

  confirm(): void {
    if (!this.token || this.status() === 'loading') return;
    this.status.set('loading');
    this.canRetry.set(false);
    this.authService.confirmSecondaryEmailLink({ token: this.token }).subscribe({
      next: () => {
        this.status.set('success');
        this.message.set(this.i18n.t('auth.secondaryEmailLink.success'));
      },
      error: (error: unknown) => {
        const deadLink = error instanceof ApiError && error.slug === 'invalid-link';
        this.status.set('error');
        this.canRetry.set(!deadLink);
        this.message.set(
          deadLink
            ? this.i18n.t('auth.secondaryEmailLink.invalid')
            : this.i18n.t('profile.secondaryEmail.errors.unknown'),
        );
      },
    });
  }

  goPlatform(): void {
    void this.router.navigateByUrl(defaultAuthenticatedPath(this.router));
  }
}
