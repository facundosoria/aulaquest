import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  OnDestroy,
  OnInit,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { Router } from '@angular/router';

import { GenericBadge, GenericButton, GenericInput } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { authScopedPath } from '../../../../core/auth/auth-navigation.util';
import {
  LEGAJO_MAX_LENGTH,
  NAMES_MAX_LENGTH,
  PASSWORD_MIN_LENGTH,
  PASSWORD_PATTERN,
  passwordFitsLimit,
} from '../../data-access/account-field-limits';
import { InvitationFlowState } from '../../data-access/invitation-flow-state.service';
import { invitationErrorMessage } from '../../data-access/invitation-errors';
import { InvitationService } from '../../data-access/invitation.service';
import { AuthCardHead } from '../../ui/auth-card-head/auth-card-head';
import { AuthStageController } from '../../ui/auth-stage/auth-stage.controller';
import { AuthSteps } from '../../ui/auth-steps/auth-steps';
import { InvitationPhotoComponent } from '../../ui/invitation-photo/invitation-photo.component';
import { PasswordStrength } from '../../ui/password-strength/password-strength';
import { TermsAcceptanceComponent } from '../../ui/terms-acceptance/terms-acceptance.component';

/** The users-service password policy, read from `account-field-limits`. */
const PASSWORD_VALIDATORS = [
  Validators.required,
  Validators.minLength(PASSWORD_MIN_LENGTH),
  Validators.pattern(PASSWORD_PATTERN),
  passwordFitsLimit,
];

/** The form is two screens: the details first, then the optional photo. */
type RegisterPhase = 'data' | 'photo';

/** How long the mascot stays startled after a mistake. */
const OOPS_MS = 600;

function passwordsMatch(group: {
  value: { password: string; confirmPassword: string };
}): ValidationErrors | null {
  return group.value.password.trim() === group.value.confirmPassword.trim()
    ? null
    : { mismatch: true };
}

/**
 * Registration step of the invitation flow.
 *
 * The email is fixed to the one that received the invitation (read-only) and
 * the optional picture is uploaded to object storage through a presigned url
 * bound to the invitation token before the account exists.
 */
@Component({
  selector: 'app-invitation-register-page',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    AuthCardHead,
    AuthSteps,
    GenericBadge,
    GenericButton,
    GenericInput,
    InvitationPhotoComponent,
    TPipe,
    PasswordStrength,
    TermsAcceptanceComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './invitation-register-page.component.html',
  styleUrl: './invitation-register-page.component.css',
})
export class InvitationRegisterPageComponent implements OnInit, OnDestroy {
  private readonly fb = inject(FormBuilder);
  private readonly flow = inject(InvitationFlowState);
  private readonly invitationService = inject(InvitationService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  /** Present when the page renders inside the auth stage; without it every change is immediate. */
  private readonly stage = inject(AuthStageController, { optional: true });
  protected readonly i18n = inject(I18nPort);

  protected readonly peek = this.flow.peek;
  protected readonly email = computed(() => this.peek()?.email ?? '');
  protected readonly courseName = computed(() => this.peek()?.courseName ?? '');

  protected readonly namesMaxLength = NAMES_MAX_LENGTH;
  /** Shortest password the service accepts, for the hint under the field. */
  protected readonly passwordMinLength = PASSWORD_MIN_LENGTH;

  /** Tells the limit once a name field is full, since the input stops accepting letters. */
  protected nameLimitHint(value: string): string {
    return value.length >= NAMES_MAX_LENGTH
      ? this.i18n.t('invitation.register.namesLimitReached', { max: NAMES_MAX_LENGTH })
      : '';
  }

  /** Why a name field is invalid: too long, or empty. */
  protected nameError(control: 'firstNames' | 'lastNames'): string {
    const field = this.form.controls[control];
    if (!field.invalid || !field.touched) return '';
    if (field.hasError('maxlength'))
      return this.i18n.t('invitation.register.namesTooLong', { max: NAMES_MAX_LENGTH });
    return this.i18n.t(`invitation.register.${control}Required`);
  }
  protected readonly legajoMaxLength = LEGAJO_MAX_LENGTH;

  protected readonly phase = signal<RegisterPhase>('data');
  protected readonly loading = signal(false);
  protected readonly uploadingPhoto = signal(false);
  protected readonly errorMessage = signal<string | null>(null);
  protected readonly photoError = signal<string | null>(null);
  /** Upload failure shown inside the crop dialog, which stays open to retry. */
  protected readonly photoUploadError = signal<string | null>(null);
  protected readonly photoPreview = signal<string | null>(null);
  protected readonly avatarKey = signal<string | null>(null);
  /** `versionCode` the shared terms widget resolved; null while it is unknown/unavailable. */
  protected readonly termsVersion = signal<string | null>(null);

  protected readonly form = this.fb.nonNullable.group(
    {
      firstNames: ['', [Validators.required, Validators.maxLength(NAMES_MAX_LENGTH)]],
      lastNames: ['', [Validators.required, Validators.maxLength(NAMES_MAX_LENGTH)]],
      legajo: ['', Validators.required],
      password: ['', PASSWORD_VALIDATORS],
      confirmPassword: ['', Validators.required],
      acceptTerms: [false, Validators.requiredTrue],
    },
    { validators: passwordsMatch },
  );

  ngOnInit(): void {
    if (!this.flow.token() || !this.peek()) {
      void this.router.navigateByUrl(authScopedPath(this.router, 'invitation'));
    }
  }

  ngOnDestroy(): void {
    const preview = this.photoPreview();
    if (preview) {
      URL.revokeObjectURL(preview);
    }
  }

  /** Runs a visible change of screen: the stage spins the card and swaps while it is edge-on. */
  private go(change: () => void): void {
    if (this.stage) this.stage.turn(change);
    else change();
  }

  private startled(): void {
    this.stage?.react('oops', OOPS_MS);
  }

  /** Details done: the photo is the second screen. Nothing is sent yet. */
  continueToPhoto(): void {
    const controls = this.form.controls;
    controls.password.setValue(controls.password.value.trim());
    controls.confirmPassword.setValue(controls.confirmPassword.value.trim());
    const incomplete = [
      controls.firstNames,
      controls.lastNames,
      controls.legajo,
      controls.password,
      controls.confirmPassword,
      controls.acceptTerms,
    ].some(control => control.invalid);
    if (incomplete || this.form.hasError('mismatch')) {
      this.form.markAllAsTouched();
      this.startled();
      return;
    }
    this.errorMessage.set(null);
    this.go(() => this.phase.set('photo'));
  }

  backToData(): void {
    this.go(() => this.phase.set('data'));
  }

  /** Registers without a photo. */
  skipPhoto(): void {
    this.removePhoto();
    this.submit();
  }

  /** Uploads the photo the person adjusted in the crop dialog. */
  applyPhoto(file: File): void {
    if (this.uploadingPhoto()) return;
    const token = this.flow.token();
    if (!token) {
      void this.router.navigateByUrl(authScopedPath(this.router, 'invitation'));
      return;
    }

    this.photoError.set(null);
    this.photoUploadError.set(null);
    this.uploadingPhoto.set(true);
    this.invitationService
      .uploadAvatar(token, file)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: key => {
          const previous = this.photoPreview();
          if (previous) URL.revokeObjectURL(previous);
          this.avatarKey.set(key);
          this.photoPreview.set(URL.createObjectURL(file));
          this.uploadingPhoto.set(false);
          this.stage?.react('happy', OOPS_MS * 2);
        },
        error: () => {
          this.uploadingPhoto.set(false);
          this.photoUploadError.set(this.i18n.t('invitation.register.photoUploadFailed'));
          this.startled();
        },
      });
  }

  removePhoto(): void {
    const preview = this.photoPreview();
    if (preview) URL.revokeObjectURL(preview);
    this.photoPreview.set(null);
    this.avatarKey.set(null);
    this.photoError.set(null);
    this.photoUploadError.set(null);
  }

  /** A picked file the picker refused: the mascot reacts, the picker shows why. */
  photoRejected(): void {
    this.startled();
  }

  submit(): void {
    const token = this.flow.token();
    if (!token) {
      void this.router.navigateByUrl(authScopedPath(this.router, 'invitation'));
      return;
    }

    const termsVersion = this.termsVersion();
    if (!termsVersion) {
      this.errorMessage.set(this.i18n.t('invitation.register.currentTermsLoadFailed'));
      this.startled();
      return;
    }

    this.form.controls.password.setValue(this.form.controls.password.value.trim());
    this.form.controls.confirmPassword.setValue(this.form.controls.confirmPassword.value.trim());
    if (this.form.invalid || this.loading()) {
      this.form.markAllAsTouched();
      // The mistakes are shown on the details screen.
      this.phase.set('data');
      this.startled();
      return;
    }

    this.errorMessage.set(null);
    this.loading.set(true);

    const raw = this.form.getRawValue();
    const avatarKey = this.avatarKey();
    this.invitationService
      .register({
        token,
        firstNames: raw.firstNames.trim(),
        lastNames: raw.lastNames.trim(),
        legajo: raw.legajo.trim(),
        password: raw.password,
        termsVersion,
        ...(avatarKey ? { avatarKey } : {}),
      })
      .subscribe({
        next: response => {
          this.loading.set(false);
          const next = authScopedPath(
            this.router,
            response.status === 'READY_FOR_CODE' ? 'invitation/redeem' : 'invitation/verify',
          );
          this.go(() => void this.router.navigateByUrl(next));
        },
        error: (error: unknown) => {
          this.loading.set(false);
          this.startled();
          this.errorMessage.set(
            invitationErrorMessage(
              error,
              this.i18n.t('invitation.register.submitFailed'),
              this.i18n,
            ),
          );
        },
      });
  }
}
