import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { EMPTY, Observable, catchError, finalize, of, switchMap, tap } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCard,
  GenericInput,
  GenericSwitch,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintBesideTitleDirective } from '../../../../core/ui/help-hint/help-hint-beside-title.directive';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ToastService } from '../../../../core/services/toast.service';
import { AccentPickerComponent } from '../../../../shared/ui/accent-picker/accent-picker.component';
import { OrganizationLogoPickerComponent } from '../../ui/organization-logo-picker/organization-logo-picker.component';
import { AllowedDomainListComponent } from '../../ui/allowed-domain-list/allowed-domain-list.component';
import {
  PlatformOrganizationField,
  PlatformOrganizationFieldError,
  platformOrganizationErrorKind,
  platformOrganizationFieldErrors,
} from '../../data-access/platform-organizations.errors';
import {
  DISPLAY_NAME_MAX_LENGTH,
  isValidPrimaryColor,
} from '../../data-access/organization-branding.models';
import { logoFileProblemKey, logoUploadErrorKey } from '../../data-access/organization-logo.models';
import {
  normalizeAllowedEmailDomain,
  parseAllowedEmailDomains,
} from '../../data-access/organization-domains.models';
import { CreatePlatformOrganizationRequest } from '../../data-access/platform-organizations.models';
import { PlatformOrganizationsService } from '../../data-access/platform-organizations.service';

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
/** Same rule as `PlatformOrganizationCreateRequest.slug` in Users: lowercase, 3 to 40 characters. */
const SLUG_PATTERN = /^[a-z0-9][a-z0-9-]{2,39}$/;
const NAME_MAX_LENGTH = 160;

/** Name as the backend compares it: ignoring case, accents and extra spaces. */
function comparableName(value: string): string {
  return value.trim().replace(/\s+/g, ' ').normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
}
const EMAIL_MAX_LENGTH = 255;
/** Users accepts at most 100 allowed domains. */
const DOMAINS_MAX_COUNT = 100;

/** Platform form for creating an organization and issuing its first administrator invitation. */
@Component({
  selector: 'app-platform-organization-create-page',
  standalone: true,
  imports: [
    AccentPickerComponent,
    AllowedDomainListComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCard,
    GenericInput,
    GenericSwitch,
    HelpHintBesideTitleDirective,
    HelpHintComponent,
    OrganizationLogoPickerComponent,
    PageComponent,
    RouterLink,
    TPipe,
  ],
  templateUrl: './platform-organization-create-page.component.html',
  styleUrl: './platform-organization-create-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlatformOrganizationCreatePageComponent {
  private readonly organizations = inject(PlatformOrganizationsService);
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly slug = signal('');
  readonly name = signal('');
  readonly displayName = signal('');
  /**
   * The picked logo. It is only uploaded when the form is submitted, so replacing or removing it
   * before submitting uploads nothing. If the upload succeeds but the create request fails, the
   * object stays in storage and is reused on retry; it is orphaned only if the user then removes
   * the logo, picks a different file or leaves (reclaiming unreferenced keys is up to a backend cleanup).
   */
  readonly logoFile = signal<File | null>(null);
  /** Local object URL of the picked file, so the preview works before the organization exists. */
  readonly logoPreviewUrl = signal('');
  /** Key of the file already uploaded by a submit whose create request failed: retries reuse it. */
  private uploadedLogo: { file: File; key: string } | null = null;
  readonly logoUploading = signal(false);
  readonly logoError = signal('');
  /** Default accent the picker saved, or `null` to use the theme's own. */
  readonly primaryColor = signal<string | null>(null);
  /** Off by default: a new organization does not force a Git provider link until it is asked to. */
  readonly gitLinkRequired = signal(false);
  readonly initialAdminEmail = signal('');
  readonly allowedDomainDraft = signal('');
  readonly allowedEmailDomains = signal<string[]>([]);
  readonly allowedDomainDraftError = signal<string | null>(null);
  readonly submitted = signal(false);
  readonly loading = signal(false);
  readonly serverFieldErrors = signal<readonly PlatformOrganizationFieldError[]>([]);

  protected readonly normalizedSlug = computed(() => this.slug().trim().toLowerCase());
  /** The organizations that already exist, to flag a repeated name or slug while typing. */
  private readonly existingOrganizations = this.organizations.all(() => true);
  private readonly existingItems = computed(() =>
    this.existingOrganizations.hasValue() ? this.existingOrganizations.value().items : [],
  );
  protected readonly slugTaken = computed(() => {
    const slug = this.normalizedSlug();
    return !!slug && this.existingItems().some(organization => organization.slug === slug);
  });
  protected readonly nameTaken = computed(() => {
    const name = comparableName(this.name());
    return (
      !!name &&
      this.existingItems().some(organization => comparableName(organization.name) === name)
    );
  });
  protected readonly slugErrorText = computed(() => {
    const slug = this.normalizedSlug();
    if (!slug) return 'organization.platform.required';
    if (slug && !SLUG_PATTERN.test(slug)) return 'organization.platform.slugInvalid';
    if (this.slugTaken()) return 'organization.platform.slugTaken';
    return this.serverFieldErrorKey('slug');
  });
  protected readonly nameErrorText = computed(() => {
    const name = this.name().trim();
    if (!name) return 'organization.platform.required';
    if (name.length > NAME_MAX_LENGTH) return 'organization.platform.nameTooLong';
    if (this.nameTaken()) return 'organization.platform.nameTaken';
    return this.serverFieldErrorKey('name');
  });
  protected readonly displayNameErrorText = computed(() => {
    if (this.displayName().trim().length > DISPLAY_NAME_MAX_LENGTH) {
      return 'organization.platform.brand.displayNameTooLong';
    }
    return this.serverFieldErrorKey('displayName');
  });
  protected readonly logoErrorText = computed(
    () => this.logoError() || this.serverFieldErrorKey('logoKey'),
  );
  protected readonly primaryColorErrorText = computed(() =>
    isValidPrimaryColor(this.primaryColor())
      ? this.serverFieldErrorKey('primaryColor')
      : 'organization.platform.brand.colorInvalid',
  );
  protected readonly previewName = computed(() => this.displayName().trim() || this.name().trim());
  protected readonly emailError = computed(() => {
    const email = this.initialAdminEmail().trim();
    return email ? !EMAIL_PATTERN.test(email) : true;
  });
  protected readonly emailErrorText = computed(() => {
    if (this.initialAdminEmail().trim().length > EMAIL_MAX_LENGTH) {
      return 'organization.platform.emailTooLong';
    }
    if (this.emailError()) {
      return this.initialAdminEmail().trim()
        ? 'organization.platform.emailInvalid'
        : 'organization.platform.required';
    }
    return (
      this.serverFieldErrorKey('initialAdminEmail') ||
      (this.initialAdminDomainMismatch() ? 'organization.platform.initialAdminDomainMismatch' : '')
    );
  });
  protected readonly allowedDomains = computed(() =>
    parseAllowedEmailDomains(this.allowedEmailDomains()),
  );
  /** A domain typed in the entry that is not valid yet, reported while typing. */
  protected readonly domainDraftProblem = computed(() => {
    const draft = this.allowedDomainDraft().trim();
    return draft && normalizeAllowedEmailDomain(draft) === null
      ? 'organization.platform.allowedDomainsInvalid'
      : '';
  });
  protected readonly allowedDomainsError = computed(
    () =>
      this.allowedDomainDraftError() ??
      (this.domainDraftProblem() || null) ??
      (this.serverFieldErrorKey('allowedEmailDomains') || null) ??
      (this.submitted() &&
      (this.allowedDomains().invalid.length > 0 || this.allowedDomains().duplicates.length > 0)
        ? 'organization.platform.allowedDomainsInvalid'
        : ''),
  );
  protected readonly initialAdminDomainMismatch = computed(() => {
    const email = this.initialAdminEmail().trim().toLowerCase();
    const domainPolicy = this.allowedDomains();
    if (
      !EMAIL_PATTERN.test(email) ||
      domainPolicy.invalid.length > 0 ||
      domainPolicy.domains.length === 0
    ) {
      return false;
    }
    const domain = email.slice(email.lastIndexOf('@') + 1);
    return !domainPolicy.domains.includes(domain);
  });
  protected readonly isValid = computed(
    () =>
      SLUG_PATTERN.test(this.normalizedSlug()) &&
      !this.slugTaken() &&
      !this.nameTaken() &&
      this.name().trim().length > 0 &&
      this.name().trim().length <= NAME_MAX_LENGTH &&
      !this.displayNameErrorText() &&
      !this.primaryColorErrorText() &&
      !this.logoUploading() &&
      EMAIL_PATTERN.test(this.initialAdminEmail().trim()) &&
      this.initialAdminEmail().trim().length <= EMAIL_MAX_LENGTH &&
      this.allowedEmailDomains().length <= DOMAINS_MAX_COUNT &&
      this.allowedDomains().invalid.length === 0 &&
      this.allowedDomains().duplicates.length === 0 &&
      !this.allowedDomainDraft().trim() &&
      !this.allowedDomainsError() &&
      !this.initialAdminDomainMismatch(),
  );

  constructor() {
    this.destroyRef.onDestroy(() => this.releasePreview());
    // The parent crumb carries the same name as the list screen it comes from.
    inject(BreadcrumbService).bindPageCrumbs(
      () => [{ label: this.i18n.t('organization.platform.title'), path: '/platform' }],
      'before',
    );
  }

  private readonly touchedFields = signal<readonly string[]>([]);

  /** A field reports its error once it was left, or after the first save attempt. */
  protected shows(field: string): boolean {
    return this.submitted() || this.touchedFields().includes(field);
  }

  protected touch(field: string): void {
    if (!this.touchedFields().includes(field)) this.touchedFields.update(list => [...list, field]);
  }

  /** The identifier is always lowercase, as the backend only accepts `[a-z0-9-]`. */
  protected updateSlug(value: string): void {
    this.slug.set(value.toLowerCase());
    this.clearServerFieldError('slug');
  }

  protected updateName(value: string): void {
    this.name.set(value);
    this.clearServerFieldError('name');
  }

  protected updateDisplayName(value: string): void {
    this.displayName.set(value);
    this.clearServerFieldError('displayName');
  }

  /** Validates the picked image and previews it locally; the upload happens on submit. */
  protected selectLogo(file: File): void {
    if (this.logoUploading() || this.loading()) return;
    const problem = logoFileProblemKey(file);
    if (problem) {
      this.logoError.set(problem);
      return;
    }
    this.logoError.set('');
    this.clearServerFieldError('logoKey');
    this.releasePreview();
    this.logoFile.set(file);
    this.logoPreviewUrl.set(URL.createObjectURL(file));
  }

  protected removeLogo(): void {
    // Same guard as selectLogo: a late tap must not change the logo while a submit is using it.
    if (this.logoUploading() || this.loading()) return;
    this.releasePreview();
    this.logoFile.set(null);
    this.uploadedLogo = null;
    this.logoError.set('');
    this.clearServerFieldError('logoKey');
  }

  protected pickPrimaryColor(hex: string): void {
    this.primaryColor.set(hex);
    this.clearServerFieldError('primaryColor');
  }

  /** Enter in the picker's hex field must not submit the whole form; its buttons keep Enter. */
  protected keepEnterInPicker(event: Event): void {
    if (event.target instanceof HTMLInputElement) event.preventDefault();
  }

  protected updateGitLinkRequired(required: boolean): void {
    this.gitLinkRequired.set(required);
  }

  protected removePrimaryColor(): void {
    this.primaryColor.set(null);
    this.clearServerFieldError('primaryColor');
  }

  private releasePreview(): void {
    const url = this.logoPreviewUrl();
    if (url) URL.revokeObjectURL(url);
    this.logoPreviewUrl.set('');
  }

  protected updateInitialAdminEmail(value: string): void {
    this.initialAdminEmail.set(value);
    this.clearServerFieldError('initialAdminEmail');
  }

  protected updateAllowedDomainDraft(value: string): void {
    this.allowedDomainDraft.set(value);
    this.allowedDomainDraftError.set(null);
  }

  protected addAllowedDomain(event?: Event): void {
    event?.preventDefault();
    this.touch('allowedEmailDomain');
    this.allowedDomainDraftError.set(null);
    const domain = normalizeAllowedEmailDomain(this.allowedDomainDraft());
    if (!domain) {
      this.allowedDomainDraftError.set('organization.platform.allowedDomainsInvalid');
      return;
    }
    if (this.allowedEmailDomains().includes(domain)) {
      this.allowedDomainDraftError.set('organization.platform.allowedDomainsDuplicate');
      return;
    }
    if (this.allowedEmailDomains().length >= DOMAINS_MAX_COUNT) {
      this.allowedDomainDraftError.set('organization.platform.allowedDomainsTooMany');
      return;
    }
    this.allowedEmailDomains.update(domains => [...domains, domain]);
    this.allowedDomainDraft.set('');
    this.clearServerFieldError('allowedEmailDomains');
  }

  protected removeAllowedDomain(domain: string): void {
    this.allowedEmailDomains.update(domains => domains.filter(item => item !== domain));
    this.allowedDomainDraftError.set(null);
    this.clearServerFieldError('allowedEmailDomains');
  }

  protected submit(): void {
    this.submitted.set(true);
    this.serverFieldErrors.set([]);
    this.logoError.set('');
    if (this.allowedDomainDraft().trim()) this.addAllowedDomain();
    if (!this.isValid() || this.loading() || this.logoUploading()) return;

    const primaryColor = this.primaryColor();
    const baseRequest: CreatePlatformOrganizationRequest = {
      slug: this.normalizedSlug(),
      name: this.name().trim(),
      initialAdminEmail: this.initialAdminEmail().trim(),
      allowedEmailDomains: this.allowedEmailDomains(),
      ...(this.displayName().trim() && { displayName: this.displayName().trim() }),
      ...(primaryColor && { primaryColor }),
      // Always sent: the backend default is on, so leaving it out would not mean off.
      gitLinkRequired: this.gitLinkRequired(),
    };

    this.loading.set(true);
    this.logoKeyFor(this.logoFile())
      .pipe(
        catchError((error: unknown) => {
          this.loading.set(false);
          // Shown inline by the picker only; a toast would repeat the same message.
          this.logoError.set(logoUploadErrorKey(error));
          return EMPTY;
        }),
        switchMap(logoKey =>
          this.organizations.create({ ...baseRequest, ...(logoKey && { logoKey }) }),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: organization => {
          this.loading.set(false);
          this.toast.success(
            this.i18n.t('organization.platform.createSuccessDescription', {
              name: organization.name,
            }),
          );
          void this.router.navigate(['/platform']);
        },
        error: (error: unknown) => {
          this.loading.set(false);
          this.serverFieldErrors.set(platformOrganizationFieldErrors(error));
          if (this.serverFieldErrors().some(item => item.field === 'logoKey')) {
            this.uploadedLogo = null;
          }
          this.toast.error(this.i18n.t(this.errorMessageKey(error)));
        },
      });
  }

  /** Uploads the picked logo (once per file) and emits its storage key, or null without one. */
  private logoKeyFor(file: File | null): Observable<string | null> {
    if (!file) return of(null);
    if (this.uploadedLogo?.file === file) return of(this.uploadedLogo.key);
    this.logoUploading.set(true);
    return this.organizations.uploadLogoFile(file).pipe(
      tap(key => (this.uploadedLogo = { file, key })),
      // Off as soon as the upload ends (or fails/is cancelled), not when the create request ends.
      finalize(() => this.logoUploading.set(false)),
    );
  }

  private clearServerFieldError(field: PlatformOrganizationField): void {
    if (this.serverFieldErrors().some(item => item.field === field)) {
      this.serverFieldErrors.update(items => items.filter(item => item.field !== field));
    }
  }

  /** Translation key of the message the backend gave for a field, or an empty string. */
  private serverFieldErrorKey(field: PlatformOrganizationField): string {
    const item = this.serverFieldErrors().find(error => error.field === field);
    if (!item) return '';
    switch (field) {
      case 'slug':
        if (item.code === 'taken') return 'organization.platform.slugTaken';
        return item.code === 'required'
          ? 'organization.platform.required'
          : 'organization.platform.slugInvalid';
      case 'name':
        if (item.code === 'taken') return 'organization.platform.nameTaken';
        return item.code === 'required'
          ? 'organization.platform.required'
          : 'organization.platform.nameTooLong';
      case 'displayName':
        return 'organization.platform.brand.displayNameTooLong';
      case 'logoKey':
        return 'organization.platform.brand.logoErrorInvalid';
      case 'primaryColor':
        return 'organization.platform.brand.colorInvalid';
      case 'initialAdminEmail':
        return item.code === 'required'
          ? 'organization.platform.required'
          : 'organization.platform.emailInvalid';
      case 'allowedEmailDomains':
        return 'organization.platform.allowedDomainsInvalid';
    }
  }

  private errorMessageKey(error: unknown): string {
    switch (platformOrganizationErrorKind(error)) {
      case 'validation':
        return this.serverFieldErrors().length > 0
          ? 'organization.platform.createValidation'
          : 'organization.platform.createError';
      case 'conflict':
        return this.serverFieldErrors().length > 0
          ? 'organization.platform.createValidation'
          : 'organization.platform.createConflict';
      case 'forbidden':
        return 'organization.platform.forbiddenDescription';
      case 'notFound':
        return 'organization.platform.createNotFound';
      default:
        return 'organization.platform.createError';
    }
  }
}
