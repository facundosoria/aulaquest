import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { GenericButton, GenericButtonStyle, GenericCallout, GenericInput } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { authScopedPath } from '../../../../core/auth/auth-navigation.util';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { AuthCardHead } from '../../ui/auth-card-head/auth-card-head';
import { AuthStageController } from '../../ui/auth-stage/auth-stage.controller';

@Component({
  selector: 'app-forgot-password-page',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericInput,
    TPipe,
    AuthCardHead,
  ],
  templateUrl: './forgot-password-page.component.html',
  styleUrl: './forgot-password-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ForgotPasswordPageComponent {
  private readonly formBuilder = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  protected readonly loginUrl = authScopedPath(this.router, 'login');
  private readonly stage = inject(AuthStageController, { optional: true });

  readonly form = this.formBuilder.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
  });
  protected readonly loading = signal(false);
  protected readonly sent = signal(false);
  protected readonly errorMessage = signal<string | null>(null);
  protected readonly secondaryState = signal<'sent' | 'unavailable' | null>(null);
  protected readonly secondaryMask = signal('');

  protected submit(): void {
    if (this.form.invalid || this.loading()) {
      this.form.markAllAsTouched();
      return;
    }

    this.loading.set(true);
    this.errorMessage.set(null);
    this.authService.requestPasswordReset(this.form.getRawValue()).subscribe({
      next: () => {
        this.loading.set(false);
        this.sent.set(true);
      },
      error: (error: unknown) => {
        this.loading.set(false);
        if (error instanceof ApiError && error.slug === 'too-many-attempts') {
          const seconds = error.problem.retryAfterSeconds ?? 900;
          const minutes = Math.ceil(seconds / 60);
          this.errorMessage.set(
            this.i18n.t('auth.passwordReset.errors.tooManyAttempts', { minutes }),
          );
        } else {
          this.errorMessage.set(this.i18n.t('auth.passwordReset.errors.generic'));
        }
      },
    });
  }

  protected backToLogin(event: MouseEvent): void {
    this.stage?.turnLink(event, () => void this.router.navigateByUrl(this.loginUrl));
  }

  protected sendSecondary(): void {
    if (this.form.invalid || this.loading()) {
      this.form.markAllAsTouched();
      return;
    }
    this.loading.set(true);
    this.errorMessage.set(null);
    this.authService.requestSecondaryPasswordReset(this.form.getRawValue()).subscribe({
      next: response => {
        this.loading.set(false);
        if (response.sent) {
          this.secondaryMask.set(response.maskedEmail ?? '');
          this.secondaryState.set('sent');
          return;
        }
        this.secondaryState.set('unavailable');
      },
      error: () => {
        this.loading.set(false);
        this.toast.error(this.i18n.t('auth.passwordReset.httpError'));
      },
    });
  }
}
