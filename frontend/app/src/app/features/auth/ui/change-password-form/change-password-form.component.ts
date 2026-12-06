import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { Router } from '@angular/router';

import {
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericProgress,
  GenericText,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { authScopedPath } from '../../../../core/auth/auth-navigation.util';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { PASSWORD_MIN_LENGTH, PASSWORD_PATTERN } from '../../data-access/account-field-limits';
import { PasswordStrength } from '../password-strength/password-strength';

function passwordsMatch(group: {
  value: { newPassword: string; confirmPassword: string };
}): ValidationErrors | null {
  return group.value.newPassword.trim() === group.value.confirmPassword.trim()
    ? null
    : { mismatch: true };
}

/** Mirrors users-service: the trimmed new password is what is sent, the current one goes as typed. */
function newPasswordDiffersFromCurrent(group: {
  value: { currentPassword: string; newPassword: string };
}): ValidationErrors | null {
  const { currentPassword, newPassword } = group.value;
  return newPassword !== '' && newPassword.trim() === currentPassword
    ? { sameAsCurrent: true }
    : null;
}

const SAME_AS_CURRENT_CODE = 'USERS_PASSWORD_SAME_AS_CURRENT';

/**
 * The change-password form: current password, new one with its strength, confirmation.
 * On success it ends the session and sends the user to the login. Shared by the
 * `/change-password` page (the forced change) and the profile's drawer.
 */
@Component({
  selector: 'app-change-password-form',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    GenericButton,
    GenericCallout,
    GenericInput,
    PasswordStrength,
    GenericProgress,
    GenericText,
    TPipe,
  ],
  templateUrl: './change-password-form.component.html',
  styleUrl: './change-password-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChangePasswordFormComponent {
  private readonly formBuilder = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);

  /** Set by `/change-password` for the mandatory flow; left `false` for the profile drawer. */
  readonly forced = input(false);

  /**
   * Tone, title and body of the single session-notice banner, computed together so they can
   * never fall out of sync, and each tone can take its own body key without a template change.
   */
  protected readonly banner = computed(() =>
    this.forced()
      ? {
          tone: 'warning' as const,
          titleKey: 'auth.changePassword.forcedTitle',
          bodyKey: 'auth.changePassword.forcedNoticeText',
        }
      : {
          tone: 'info' as const,
          titleKey: 'auth.changePassword.sessionNoticeTitle',
          bodyKey: 'auth.changePassword.sessionNoticeText',
        },
  );

  protected readonly newPassword = signal('');
  /** What the strength meter knows about the person, so a password built on it is flagged. */
  protected readonly userInputs = computed(() => {
    const user = this.authService.currentUser();
    return user ? [user.firstName, user.lastName, user.email] : [];
  });

  /** Shortest password the service accepts, for the hint under the field. */
  protected readonly passwordMinLength = PASSWORD_MIN_LENGTH;

  protected readonly form = this.formBuilder.nonNullable.group(
    {
      currentPassword: ['', Validators.required],
      newPassword: [
        '',
        [
          Validators.required,
          Validators.minLength(PASSWORD_MIN_LENGTH),
          Validators.pattern(PASSWORD_PATTERN),
        ],
      ],
      confirmPassword: ['', Validators.required],
    },
    { validators: [passwordsMatch, newPasswordDiffersFromCurrent] },
  );

  protected readonly loading = signal(false);
  protected readonly errorMessage = signal<string | null>(null);

  /** The message under the new password field; the policy comes first, then the "same as current" rule. */
  protected newPasswordError(): string {
    const control = this.form.controls.newPassword;
    if (!control.touched) return '';
    if (control.invalid) return this.i18n.t('auth.changePassword.passwordRequirements');
    return this.form.hasError('sameAsCurrent')
      ? this.i18n.t('auth.changePassword.passwordSameAsCurrent')
      : '';
  }

  protected updateNewPassword(value: string): void {
    this.newPassword.set(value);
    this.form.controls.newPassword.setValue(value);
  }

  protected submit(): void {
    this.form.controls.newPassword.setValue(this.form.controls.newPassword.value.trim());
    this.form.controls.confirmPassword.setValue(this.form.controls.confirmPassword.value.trim());
    this.newPassword.set(this.form.controls.newPassword.value);
    if (this.form.invalid || this.loading()) {
      this.form.markAllAsTouched();
      return;
    }

    this.loading.set(true);
    this.errorMessage.set(null);
    const { currentPassword, newPassword } = this.form.getRawValue();

    this.authService.changePassword({ currentPassword, newPassword }).subscribe({
      next: () => {
        this.loading.set(false);
        this.authService.clearLocalSession();
        void this.router.navigate([authScopedPath(this.router, 'login')], {
          queryParams: { reason: 'password-changed' },
        });
      },
      error: (error: unknown) => {
        this.loading.set(false);
        if (error instanceof ApiError) {
          if (error.slug === 'invalid-credentials') {
            this.errorMessage.set(this.i18n.t('auth.changePassword.errors.currentIncorrect'));
          } else if (error.errors.some(item => item.code === SAME_AS_CURRENT_CODE)) {
            this.errorMessage.set(this.i18n.t('auth.changePassword.passwordSameAsCurrent'));
          } else if (error.slug === 'validation') {
            this.errorMessage.set(this.i18n.t('auth.changePassword.errors.policy'));
          } else {
            this.errorMessage.set(this.i18n.t('auth.changePassword.errors.generic'));
          }
        } else {
          this.errorMessage.set(this.i18n.t('auth.changePassword.errors.generic'));
        }
      },
    });
  }
}
