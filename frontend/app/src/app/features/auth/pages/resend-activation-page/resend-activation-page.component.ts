import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { GenericButton, GenericButtonStyle, GenericCallout, GenericInput } from '@2026-p4-fe/ui';
import { TPipe } from '../../../../core/i18n';
import { AuthService } from '../../../../core/auth/auth.service';
import { authScopedPath } from '../../../../core/auth/auth-navigation.util';
import { AuthShell } from '../../ui/auth-shell/auth-shell';

@Component({
  selector: 'app-resend-activation-page',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    AuthShell,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericInput,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './resend-activation-page.component.html',
  styleUrl: './resend-activation-page.component.css',
})
export class ResendActivationPageComponent {
  private readonly fb = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  protected readonly loginUrl = authScopedPath(inject(Router), 'login');

  protected readonly form = this.fb.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
  });
  protected readonly loading = signal(false);
  protected readonly sent = signal(false);
  /** i18n key of the error shown, so it follows the language if it changes. */
  protected readonly errorMessage = signal<string | null>(null);

  submit(): void {
    if (this.form.invalid || this.loading()) {
      this.form.markAllAsTouched();
      return;
    }
    this.loading.set(true);
    this.errorMessage.set(null);
    // A 200 here means the same thing whether or not the account exists —
    // that's the backend's anti-enumeration design, not something to work
    // around. A real error (validation, service down) still surfaces.
    this.authService.resendActivation(this.form.getRawValue()).subscribe({
      next: () => {
        this.loading.set(false);
        this.sent.set(true);
      },
      error: () => {
        this.loading.set(false);
        this.errorMessage.set('auth.resendActivation.errors.generic');
      },
    });
  }
}
