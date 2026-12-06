import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { catchError, of } from 'rxjs';
import { AdminUsersService } from '../../data-access/admin-users.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { ToastService } from '../../../../core/services/toast.service';
import { isLoginChallenge } from '../../../../core/models/auth.model';
import { ApiError } from '../../../../core/models/problem-details.model';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { OtpInput } from '../../ui/otp-input/otp-input';
import { GenericButton, GenericInput, GenericModal } from '@2026-p4-fe/ui';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { ErrorCopy, userFacingErrorMessage } from '../../data-access/user-facing-error';

type Step = 'confirm' | 'code';

const DELETE_ERROR_COPY: ErrorCopy = {
  bySlug: {
    'invalid-code': 'admin.userDelete.errors.invalidCode',
    'last-admin': 'admin.userDelete.errors.lastAdmin',
    'user-not-found': 'admin.userDelete.errors.userNotFound',
  },
  fallback: 'admin.userDelete.errors.generic',
};

/** Account the dialog deletes. */
export interface UserDeleteTarget {
  readonly id: string;
  readonly email: string;
  readonly name: string;
}

/**
 * Small modal that deletes a user in two steps: the admin re-enters their password and the target's
 * email, then the emailed verification code. Emits `deleted` once the account is gone.
 */
@Component({
  selector: 'app-user-delete-dialog',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    OtpInput,
    GenericButton,
    GenericInput,
    GenericModal,
    OverlayFocusDirective,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './user-delete-dialog.component.html',
  styleUrl: './user-delete-dialog.component.css',
})
export class UserDeleteDialogComponent {
  private readonly fb = inject(FormBuilder);
  private readonly adminService = inject(AdminUsersService);
  private readonly authService = inject(AuthService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  readonly user = input.required<UserDeleteTarget>();
  readonly deleted = output();
  readonly closed = output();

  // Only who is deleting: a failed read leaves it unknown (catchError), with no toast.
  protected readonly me = toSignal(
    this.authService.me({ silent: true }).pipe(catchError(() => of(null))),
    {
      initialValue: null,
    },
  );

  protected readonly step = signal<Step>('confirm');
  protected readonly confirmForm = this.fb.nonNullable.group({
    password: ['', Validators.required],
    usernameConfirmation: ['', Validators.required],
  });
  private readonly typedEmail = toSignal(
    this.confirmForm.controls.usernameConfirmation.valueChanges,
    {
      initialValue: '',
    },
  );
  protected readonly confirmationMatches = computed(
    () => this.typedEmail().trim().toLowerCase() === this.user().email.toLowerCase(),
  );
  protected readonly code = signal('');
  protected readonly loading = signal(false);
  /** Builds the banner text; read inside `errorMessage` so it follows the language. */
  private readonly errorSource = signal<(() => string) | null>(null);
  protected readonly errorMessage = computed(() => this.errorSource()?.() ?? null);

  // Step 1 re-authenticates the admin and, as a side effect of the normal
  // login endpoint, emails a fresh 6-digit code — the same mechanism as a
  // regular login 2FA challenge, just used here to prove "it's really you"
  // right before an irreversible action.
  requestCode(): void {
    if (this.confirmForm.invalid || !this.confirmationMatches() || this.loading()) {
      this.confirmForm.markAllAsTouched();
      return;
    }
    const adminEmail = this.me()?.email;
    if (!adminEmail) {
      this.errorSource.set(() => this.i18n.t('admin.userDelete.errors.noAccount'));
      return;
    }
    this.loading.set(true);
    this.errorSource.set(null);
    this.authService
      .login({
        email: adminEmail,
        password: this.confirmForm.controls.password.value,
        forceChallenge: true,
      })
      .subscribe({
        next: response => {
          this.loading.set(false);
          // A session instead of a challenge means no code was sent: never ask for one.
          if (!isLoginChallenge(response)) {
            this.errorSource.set(() => this.i18n.t('admin.userDelete.errors.codeNotSent'));
            return;
          }
          this.step.set('code');
        },
        error: (error: unknown) => {
          this.loading.set(false);
          if (error instanceof ApiError && error.slug === 'invalid-credentials') {
            this.errorSource.set(() => this.i18n.t('admin.userDelete.errors.wrongPassword'));
          } else if (error instanceof ApiError && error.slug === 'too-many-attempts') {
            this.errorSource.set(() => this.i18n.t('admin.userDelete.errors.tooManyAttempts'));
          } else {
            this.errorSource.set(() => this.i18n.t('admin.userDelete.errors.codeNotSent'));
          }
        },
      });
  }

  confirmDelete(): void {
    if (this.code().length !== 6 || this.loading()) return;
    this.loading.set(true);
    this.errorSource.set(null);
    this.adminService
      .deleteUser(this.user().id, {
        password: this.confirmForm.controls.password.value,
        twoFactorCode: this.code(),
        usernameConfirmation: this.confirmForm.controls.usernameConfirmation.value,
      })
      .subscribe({
        next: () => {
          this.loading.set(false);
          this.toast.success(this.i18n.t('admin.userDelete.deleted'));
          this.deleted.emit();
        },
        error: (error: unknown) => {
          this.loading.set(false);
          this.errorSource.set(() => userFacingErrorMessage(error, DELETE_ERROR_COPY, this.i18n));
        },
      });
  }
}
