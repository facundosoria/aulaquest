import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  linkedSignal,
  signal,
  WritableSignal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { concat, Observable, toArray } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericButtonStyle,
  GenericEmptyState,
  GenericInput,
  GenericSkeleton,
  GenericSwitch,
} from '@2026-p4-fe/ui';

import { LocalDateTimePipe } from '../../../../core/format/local-date.pipes';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { AccentPickerComponent } from '../../../../shared/ui/accent-picker/accent-picker.component';
import { latched } from '../../data-access/latched-permission';
import { OrganizationBrandPreviewComponent } from '../../ui/organization-brand-preview/organization-brand-preview.component';
import { OrganizationLogoPickerComponent } from '../../ui/organization-logo-picker/organization-logo-picker.component';
import { AllowedDomainListComponent } from '../../ui/allowed-domain-list/allowed-domain-list.component';
import {
  DISPLAY_NAME_MAX_LENGTH,
  isValidPrimaryColor,
} from '../../data-access/organization-branding.models';
import { logoFileProblemKey, logoUploadErrorKey } from '../../data-access/organization-logo.models';
import {
  platformOrganizationErrorKind,
  platformOrganizationFieldErrors,
} from '../../data-access/platform-organizations.errors';
import {
  normalizeAllowedEmailDomain,
  parseAllowedEmailDomains,
} from '../../data-access/organization-domains.models';
import {
  PlatformOrganization,
  PlatformOrganizationStatus,
} from '../../data-access/platform-organizations.models';
import { PlatformOrganizationsService } from '../../data-access/platform-organizations.service';
import { PlatformOrganizationPeriodReportSectionComponent } from '../platform-organization-period-report-section/platform-organization-period-report-section.component';

/** Users accepts at most 100 allowed domains. */
const DOMAINS_MAX_COUNT = 100;

/** One organization: a read-only view that switches to edit mode for branding and domains. */
@Component({
  selector: 'app-platform-organization-detail-page',
  standalone: true,
  imports: [
    AccentPickerComponent,
    AllowedDomainListComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericInput,
    GenericConfirmModal,
    GenericButtonStyle,
    GenericSkeleton,
    GenericSwitch,
    HelpHintComponent,
    LocalDateTimePipe,
    OrganizationBrandPreviewComponent,
    OrganizationLogoPickerComponent,
    PageComponent,
    PlatformOrganizationPeriodReportSectionComponent,
    RouterLink,
    TPipe,
  ],
  templateUrl: './platform-organization-detail-page.component.html',
  styleUrl: './platform-organization-detail-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlatformOrganizationDetailPageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly organizations = inject(PlatformOrganizationsService);
  private readonly permissions = inject(PermissionsService);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly organizationId = input<string>();
  /** `?edit=1` opens the screen already in edit mode (from the list's row menu). */
  readonly edit = input<string>();
  readonly editing = linkedSignal(() => this.edit() === '1' && this.canEdit());
  readonly saving = signal(false);
  readonly suspendConfirmationOpen = signal(false);
  readonly mutationLoading = signal(false);
  readonly allowedDomainDraft = signal('');
  readonly allowedDomainDraftError = signal<string | null>(null);
  readonly brandServerFields = signal<readonly string[]>([]);
  /**
   * The logo is saved on its own as soon as it is picked, apart from the rest of the form. These
   * follow the organization shown: they reset when the id changes, and a request that finishes
   * for another organization never touches them (see `isCurrent`).
   */
  readonly logoUploading = linkedSignal<string | undefined, boolean>({
    source: this.organizationId,
    computation: () => false,
  });
  readonly logoRemoving = linkedSignal<string | undefined, boolean>({
    source: this.organizationId,
    computation: () => false,
  });
  readonly logoError = linkedSignal<string | undefined, string>({
    source: this.organizationId,
    computation: () => '',
  });
  /** A logo request is running: save, cancel and lifecycle actions wait so their reload cannot race it. */
  protected readonly logoBusy = computed(() => this.logoUploading() || this.logoRemoving());
  protected readonly organization = this.organizations.organization(() => this.organizationId());
  readonly displayName = this.draftOf(organization => organization?.displayName ?? '');
  /** Default accent as `#rrggbb`, or `null` to use the theme's own. */
  readonly primaryColor = this.draftOf<string | null>(
    organization => organization?.primaryColor ?? null,
  );
  /** Saved Git link requirement; users-service keeps it apart from the organization record. */
  protected readonly gitLink = this.organizations.gitLinkRequired(() => this.organizationId());
  /** Draft of the Git link requirement; follows the saved value until the person edits it. */
  readonly gitLinkRequired = linkedSignal<{ gitLinkRequired: boolean } | undefined, boolean | null>(
    {
      source: () => this.gitLink.value(),
      computation: (saved, previous) =>
        previous && this.editing() ? previous.value : (saved?.gitLinkRequired ?? null),
    },
  );
  readonly allowedEmailDomains = this.draftOf(organization => [
    ...(organization?.allowedEmailDomains ?? []),
  ]);

  /**
   * A form field that follows the saved organization. While the person is editing it keeps what
   * they typed when the organization is read again, so a save that failed (or only half worked)
   * does not wipe the draft; it follows the server again once the edit ends.
   */
  private draftOf<T>(
    pick: (organization: PlatformOrganization | undefined) => T,
  ): WritableSignal<T> {
    return linkedSignal<PlatformOrganization | undefined, T>({
      source: () => this.organization.value(),
      computation: (organization, previous) =>
        previous && previous.source?.id === organization?.id && this.editing()
          ? previous.value
          : pick(organization),
    });
  }

  protected readonly canSuspend = latched(() =>
    this.permissions.can('suspendPlatformOrganization'),
  );
  /** Branding is written with the same `platform.organization.write` permission as creation. */
  protected readonly canEditBrand = latched(() =>
    this.permissions.can('createPlatformOrganization'),
  );
  protected readonly canManageDomains = latched(() =>
    this.permissions.can('managePlatformOrganizationDomains'),
  );
  protected readonly canEdit = latched(() => this.canEditBrand() || this.canManageDomains());
  /** The period report from here (`backoffice.platform-org-reports.read`); else, a link to sign in. */
  protected readonly canExportSummary = latched(() =>
    this.permissions.can('exportPlatformOrganizationSummary'),
  );

  protected readonly displayNameErrorText = computed(() =>
    this.displayName().trim().length > DISPLAY_NAME_MAX_LENGTH ||
    this.brandServerFields().includes('displayName')
      ? 'organization.platform.brand.displayNameTooLong'
      : '',
  );
  protected readonly primaryColorErrorText = computed(() =>
    !isValidPrimaryColor(this.primaryColor()) || this.brandServerFields().includes('primaryColor')
      ? 'organization.platform.brand.colorInvalid'
      : '',
  );
  protected readonly previewName = computed(() => {
    const displayName = this.displayName().trim();
    return displayName ? displayName : (this.organization.value()?.name ?? '');
  });
  /** The entry error: the one from the last add, or a domain that is not valid while typing. */
  protected readonly domainEntryError = computed(() => {
    const draft = this.allowedDomainDraft().trim();
    const live =
      draft && normalizeAllowedEmailDomain(draft) === null
        ? 'organization.platform.allowedDomainsInvalid'
        : '';
    return this.allowedDomainDraftError() ?? live;
  });
  protected readonly parsedDomains = computed(() =>
    parseAllowedEmailDomains(this.allowedEmailDomains()),
  );
  protected readonly brandChanged = computed(() => {
    const organization = this.organization.value();
    return (
      this.displayName().trim() !== (organization?.displayName ?? '') ||
      this.primaryColor() !== (organization?.primaryColor ?? null)
    );
  });
  protected readonly gitLinkChanged = computed(() => {
    const saved = this.gitLink.value()?.gitLinkRequired;
    return saved !== undefined && this.gitLinkRequired() !== saved;
  });
  protected readonly domainsChanged = computed(() => {
    const saved = this.organization.value()?.allowedEmailDomains ?? [];
    const current = this.allowedEmailDomains();
    return saved.length !== current.length || current.some(domain => !saved.includes(domain));
  });

  constructor() {
    // The parent crumb carries the same name as the list screen it comes from.
    inject(BreadcrumbService).bindPageCrumbs(
      () => [{ label: this.i18n.t('organization.platform.title'), path: '/platform' }],
      'before',
    );
  }

  private readonly attempted = signal(false);
  private readonly touchedFields = signal<readonly string[]>([]);

  /** A field reports its error once it was left, or after the first save attempt. */
  protected shows(field: string): boolean {
    return this.attempted() || this.touchedFields().includes(field);
  }

  protected touch(field: string): void {
    if (!this.touchedFields().includes(field)) this.touchedFields.update(list => [...list, field]);
  }

  protected statusLabel(status: PlatformOrganizationStatus): string {
    return this.i18n.t(
      status === 'ACTIVE'
        ? 'organization.platform.status.active'
        : 'organization.platform.status.suspended',
    );
  }

  protected statusTone(status: PlatformOrganizationStatus): 'success' | 'neutral' {
    return status === 'ACTIVE' ? 'success' : 'neutral';
  }

  protected errorKind(error: unknown): string {
    return platformOrganizationErrorKind(error);
  }

  /** Where the report is generated: the settings of the organization, behind its own sign-in. */
  protected settingsReturnUrl(slug: string): string {
    return `/o/${encodeURIComponent(slug)}/admin/settings`;
  }

  protected retry(): void {
    this.organization.reload();
  }

  // ---- Edit mode --------------------------------------------------------------------------
  protected startEdit(): void {
    if (!this.canEdit() || this.mutationLoading() || this.logoBusy()) return;
    this.editing.set(true);
  }

  protected cancelEdit(): void {
    if (this.logoBusy()) return;
    const organization = this.organization.value();
    this.displayName.set(organization?.displayName ?? '');
    this.primaryColor.set(organization?.primaryColor ?? null);
    this.allowedEmailDomains.set([...(organization?.allowedEmailDomains ?? [])]);
    this.gitLinkRequired.set(this.gitLink.value()?.gitLinkRequired ?? null);
    this.allowedDomainDraft.set('');
    this.allowedDomainDraftError.set(null);
    this.brandServerFields.set([]);
    this.logoError.set('');
    this.attempted.set(false);
    this.touchedFields.set([]);
    this.editing.set(false);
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
  }

  protected removeAllowedDomain(domain: string): void {
    this.allowedEmailDomains.update(domains => domains.filter(item => item !== domain));
    this.allowedDomainDraftError.set(null);
  }

  protected updateDisplayName(value: string): void {
    this.displayName.set(value);
    this.brandServerFields.set([]);
  }

  /** `null` clears the colour: users-service reads it as "no colour". */
  protected updatePrimaryColor(hex: string | null): void {
    this.primaryColor.set(hex);
    this.brandServerFields.set([]);
  }

  /** Validates the picked image, then uploads and confirms it; the page shows the response. */
  protected uploadLogo(file: File): void {
    const id = this.organizationId();
    if (!id || this.logoBusy() || this.mutationLoading() || !this.canEditBrand()) return;
    const problem = logoFileProblemKey(file);
    if (problem) {
      this.logoError.set(problem);
      return;
    }
    this.logoError.set('');
    this.logoUploading.set(true);
    this.organizations
      .uploadLogo(id, file)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: updated => {
          if (!this.isCurrent(id)) return;
          this.logoUploading.set(false);
          // Only the logo: the PUT response need not carry everything the detail GET does.
          this.organization.update(
            organization => organization && { ...organization, logoUrl: updated.logoUrl },
          );
          this.toast.success(this.i18n.t('organization.platform.brand.logoUpdated'));
        },
        error: (error: unknown) => {
          if (!this.isCurrent(id)) return;
          this.logoUploading.set(false);
          this.logoError.set(logoUploadErrorKey(error));
        },
      });
  }

  protected removeLogo(): void {
    const id = this.organizationId();
    if (
      !id ||
      !this.organization.value() ||
      this.logoBusy() ||
      this.mutationLoading() ||
      !this.canEditBrand()
    ) {
      return;
    }
    this.logoError.set('');
    this.logoRemoving.set(true);
    this.organizations
      .deleteLogo(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          if (!this.isCurrent(id)) return;
          this.logoRemoving.set(false);
          // Read the organization as it is now: a save or reload may have landed meanwhile.
          this.organization.update(
            organization => organization && { ...organization, logoUrl: null },
          );
          this.toast.success(this.i18n.t('organization.platform.brand.logoRemoved'));
        },
        error: (error: unknown) => {
          if (!this.isCurrent(id)) return;
          this.logoRemoving.set(false);
          this.logoError.set(logoUploadErrorKey(error));
        },
      });
  }

  /** Whether the page still shows organization `id`, so a late logo response may update it. */
  private isCurrent(id: string): boolean {
    return this.organizationId() === id;
  }

  protected save(): void {
    if (this.logoBusy()) return;
    this.attempted.set(true);
    const id = this.organizationId();
    if (this.allowedDomainDraft().trim()) this.addAllowedDomain();
    if (
      !id ||
      this.saving() ||
      this.allowedDomainDraft().trim() ||
      this.allowedDomainDraftError() ||
      this.displayNameErrorText() ||
      this.primaryColorErrorText() ||
      this.parsedDomains().invalid.length > 0
    ) {
      this.toast.error(this.i18n.t('organization.platform.detail.fixFields'));
      return;
    }

    const requests: Observable<void>[] = [];
    if (this.canEditBrand() && this.brandChanged()) {
      requests.push(
        this.organizations.updateBranding(id, {
          displayName: this.displayName().trim() || null,
          primaryColor: this.primaryColor(),
        }),
      );
    }
    const gitLinkRequired = this.gitLinkRequired();
    if (this.canEditBrand() && this.gitLinkChanged() && gitLinkRequired !== null) {
      requests.push(this.organizations.updateGitLinkRequired(id, gitLinkRequired));
    }
    if (this.canManageDomains() && this.domainsChanged()) {
      requests.push(
        this.organizations.updateAllowedEmailDomains(id, {
          allowedEmailDomains: this.allowedEmailDomains(),
        }),
      );
    }
    if (requests.length === 0) {
      this.editing.set(false);
      return;
    }

    this.saving.set(true);
    concat(...requests)
      .pipe(toArray())
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.editing.set(false);
          this.toast.success(this.i18n.t('organization.platform.detail.saved'));
          this.organization.reload();
          this.gitLink.reload();
        },
        error: (error: unknown) => {
          this.saving.set(false);
          const fields = platformOrganizationFieldErrors(error).map(item => item.field as string);
          this.brandServerFields.set(fields);
          this.toast.error(this.i18n.t(this.saveErrorKey(error)));
          this.organization.reload();
          this.gitLink.reload();
        },
      });
  }

  // ---- Lifecycle --------------------------------------------------------------------------
  protected openSuspendConfirmation(): void {
    if (!this.canSuspend() || this.mutationLoading() || this.logoBusy()) return;
    this.suspendConfirmationOpen.set(true);
  }

  protected confirmSuspend(): void {
    const id = this.organizationId();
    if (!this.organization.value() || !id || !this.canSuspend() || this.mutationLoading()) return;
    if (this.logoBusy()) return;
    this.runLifecycle(this.organizations.suspend(id), 'suspend');
  }

  protected reactivate(): void {
    const id = this.organizationId();
    if (!id || !this.canSuspend() || this.mutationLoading() || this.logoBusy()) return;
    this.runLifecycle(this.organizations.reactivate(id), 'reactivate');
  }

  private runLifecycle(request: Observable<void>, action: 'suspend' | 'reactivate'): void {
    this.mutationLoading.set(true);
    request.subscribe({
      next: () => {
        this.mutationLoading.set(false);
        this.suspendConfirmationOpen.set(false);
        this.toast.success(
          this.i18n.t(
            action === 'suspend'
              ? 'organization.platform.suspendSuccess'
              : 'organization.platform.reactivateSuccess',
          ),
        );
        this.organization.reload();
      },
      error: (error: unknown) => {
        this.mutationLoading.set(false);
        this.suspendConfirmationOpen.set(false);
        this.toast.error(this.i18n.t(this.lifecycleErrorKey(error, action)));
        if (this.errorKind(error) === 'notFound') this.organization.reload();
      },
    });
  }

  private lifecycleErrorKey(error: unknown, action: 'suspend' | 'reactivate'): string {
    switch (platformOrganizationErrorKind(error)) {
      case 'forbidden':
        return 'organization.platform.forbiddenDescription';
      case 'notFound':
        return 'organization.platform.detailNotFoundDescription';
      default:
        return `organization.platform.${action}Error`;
    }
  }

  private saveErrorKey(error: unknown): string {
    switch (platformOrganizationErrorKind(error)) {
      case 'forbidden':
        return 'organization.platform.forbiddenDescription';
      case 'conflict':
        return 'organization.platform.allowedDomainsConflict';
      case 'notFound':
        return 'organization.platform.detailNotFoundDescription';
      default:
        return 'organization.platform.brand.saveError';
    }
  }
}
