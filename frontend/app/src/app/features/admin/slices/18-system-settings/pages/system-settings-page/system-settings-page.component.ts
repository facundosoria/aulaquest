import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { Observable, catchError, forkJoin, map, of, tap, throwError } from 'rxjs';

import {
  GenericButton,
  GenericConfirmModal,
  GenericEmptyState,
  GenericSelectOption,
  GenericSkeleton,
  GenericTitle,
  GenericSubtitle,
} from '@2026-p4-fe/ui';

import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import {
  DEFAULT_SYSTEM_SETTINGS,
  DefaultChartType,
  SUPPORTED_LANGUAGES,
  SystemSettingKey,
  SystemSettingValueMap,
  SystemSettings,
  SystemSettingsService,
  TypedSystemSetting,
  isDefaultChartType,
} from '../../../../../../core/config/system-settings';
import { I18nPort, TPipe, isSupportedLang } from '../../../../../../core/i18n';
import { OrganizationContextService } from '../../../../../../core/organization/organization-context.service';
import { resetOnOrganizationScopeChange } from '../../../../../../core/organization/organization-scope-reset';
import type { MascotSettings } from '../../../../../../core/mascot/mascot.models';
import { OrganizationScopedStorageService } from '../../../../../../core/organization/organization-scoped-storage.service';
import { organizationBrandName } from '../../../../../../core/organization/organization.models';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import { ApiError, httpStatusOf } from '../../../../../../core/models/problem-details.model';
import { LeaveConfirmable } from '../../../../../../core/guards/unsaved-changes.guard';
import { parameterErrorMessage } from '../../../01-parameters-catalog/data-access/parameter-error-message';
import { parameterDisplayName } from '../../../01-parameters-catalog/data-access/global-parameter.model';
import { PARAMETER_CATALOG_HELP_TOPICS } from '../../../01-parameters-catalog/help-topics';
import { ToastService } from '../../../../../../core/services/toast.service';
import { OrganizationPeriodReportSectionComponent } from '../../../../../organization/pages/organization-period-report-section/organization-period-report-section.component';
import { ParameterCreateDrawerComponent } from '../../../01-parameters-catalog/ui/parameter-create-drawer/parameter-create-drawer.component';
import { ParametersService } from '../../../01-parameters-catalog/data-access/parameters.service';
import {
  ParameterCapability,
  ParameterDefinitionRequest,
  ParameterRejection,
} from '../../../01-parameters-catalog/data-access/parameter-definition-creation.models';

import { GitLinkSettingsService } from '../../data-access/git-link-settings.service';
import { MascotSettingsService } from '../../data-access/mascot-settings.service';
import {
  OrganizationGitField,
  OrganizationGitIntegrationService,
} from '../../data-access/organization-git-integration.service';
import {
  CHART_TYPE_OPTION_KEYS,
  DATE_TIME_FORMATS,
  NUMBER_LOCALES,
  NUMBER_LOCALE_NAME_KEYS,
  REPORT_LIMIT_FIELDS,
  ReportLimitField,
  SettingChange,
  SystemSettingsDraft,
  SystemSettingsErrors,
  TIME_ZONES,
  TIME_ZONE_NAME_KEYS,
  changedSettings,
  dirtyFields,
  extractTimeCycle,
  formatDatePreview,
  formatNumberPreview,
  parseTrustedDevices,
  rebaseDraft,
  sameTrustedDevices,
  toDraft,
  validateInstitutionalDomains,
  validateReportLimits,
  validateTrustedDevices,
  withCurrent,
  zoneOffset,
} from '../../data-access/system-settings-form';
import { TrustedDevicesSettingsService } from '../../data-access/trusted-devices-settings.service';
import { ViewModeSettingsService } from '../../data-access/view-mode-settings.service';
import { PageSizeSettingsService } from '../../data-access/page-size-settings.service';
import { ViewMode } from '../../../../../../core/utils/persisted-view-mode.util';
import { DEFAULT_PAGE_SIZE_OPTIONS, parsePageSize } from '../../../../../../core/pagination';
import { SYSTEM_SETTINGS_HELP_TOPICS } from '../../help-topics';
import {
  GitLinkField,
  MascotField,
  PAGE_SIZE_CUSTOM_OPTION,
  PageSizeField,
  ReportLimitChange,
  SettingFieldChange,
  SettingsPreview,
  SystemSettingsFormComponent,
  TrustedDevicesField,
} from '../../ui/system-settings-form/system-settings-form.component';

/** The organization Git view plus the API detail of a start rejected with a conflict. */
type OrganizationGitView = OrganizationGitField & { detail: string };

/**
 * Outcome of one PUT of a save and, if it failed, why. `change` is the system setting saved
 * (null for the two that live elsewhere); `target` says which kind of PUT it was.
 */
interface SaveResult {
  change: SettingChange | null;
  target: 'setting' | 'gitLink' | 'mascot' | 'trustedDevices' | 'viewMode' | 'pageSize';
  error: unknown;
}

/** Backend callback results accepted by the screen; anything else maps to a generic failure. */
const CALLBACK_RESULTS: ReadonlyMap<string, string> = new Map([
  ['installation_completed', 'completed'],
  ['installation_cancelled', 'cancelled'],
  ['invalid_or_expired_state', 'expired'],
  ['installation_failed', 'failed'],
]);

/** Known 409 detail of the API when the organization already has a pending installation. */
const PENDING_INSTALLATION_DETAIL = 'there is already a pending installation for this organization';

/** Name of the repository linking switch, as the pending-changes summary lists it. */
const GIT_LINK_LABEL_KEY = 'admin.settings.groups.gitLink';

/** Name of the mascot, as the pending-changes summary lists it. */
const MASCOT_LABEL_KEY = 'admin.settings.groups.mascot';

/** Name of the trusted devices maximum, as the pending-changes summary lists it. */
const TRUSTED_DEVICES_LABEL_KEY = 'admin.settings.groups.trustedDevices';

/** A change the admin confirms before it reaches every user: the setting, from and to. */
export interface SensitiveChange {
  label: string;
  from: string;
  to: string;
}

/** Settings that change what every user reads, so saving them asks for a confirmation first. */
const SENSITIVE_FIELDS: readonly (keyof SystemSettingsDraft)[] = ['language', 'timeZone'];

/** Translation key of the name of each setting, as the pending-changes summary lists it. */
const FIELD_LABEL_KEYS: Record<keyof SystemSettingsDraft, string> = {
  organizationLogo: 'admin.settings.fields.organizationLogo.label',
  organizationFavicon: 'admin.settings.fields.organizationFavicon.label',
  language: 'admin.settings.fields.language.label',
  timeZone: 'admin.settings.fields.timeZone.label',
  dateTimeFormat: 'admin.settings.fields.dateTimeFormat.label',
  numberLocale: 'admin.settings.fields.numberLocale.label',
  reportLimits: 'admin.settings.groups.reports',
  institutionalDomains: 'admin.settings.fields.institutionalDomain.label',
  institutionalDomain: 'admin.settings.fields.institutionalDomain.label',
  viewMode: 'admin.settings.fields.viewMode.label',
  pageSize: 'admin.settings.fields.pageSize.label',
  defaultChartType: 'admin.settings.fields.defaultChartType.label',
};

/** Locale of the date previews: month and am/pm names follow the drafted language. */
const previewLocale = (language: string): string => {
  if (language === 'en') return 'en-US';
  if (language === 'pt') return 'pt-BR';
  return 'es-AR';
};

/**
 * Translation key of the message shown next to a setting the backend did not save. The error
 * reaches the page as an `ApiError` (the auth interceptor wraps every failed request) or, in
 * isolation, as an `HttpErrorResponse`; `httpStatusOf` reads the status of both.
 */
export function saveErrorKey(error: unknown): string {
  const status = httpStatusOf(error);
  if (status === 400) return 'admin.settings.errors.rejected';
  if (status === 403) return 'admin.settings.errors.forbidden';
  if (status === 0) return 'admin.settings.errors.network';
  return 'admin.settings.errors.unexpected';
}

/** Translation key of the message shown next to the repository linking switch after a failed save. */
function gitLinkErrorKey(error: unknown): string {
  return error instanceof ApiError && error.slug === 'conflict'
    ? 'admin.settings.gitLink.conflict'
    : 'admin.settings.gitLink.saveError';
}

/** Whether a failed start is the API's known pending-installation conflict. */
function isPendingInstallationConflict(error: unknown): boolean {
  if (httpStatusOf(error) !== 409 || !(error instanceof ApiError)) return false;
  const detail = (error.problem.detail ?? '').trim().replace(/\s+/g, ' ').toLowerCase();
  return detail === PENDING_INSTALLATION_DETAIL;
}

/**
 * ADMIN screen of the system settings (HU19, S3-11): language, time zone, date and number
 * formats and the report limits of the whole platform. Replaces the visual mockup that lived
 * in `pages/global-config-page`. Each changed setting is saved with its own PUT, so a value the
 * backend rejects keeps its error next to the field while the others are applied.
 */
@Component({
  selector: 'app-system-settings-page',
  standalone: true,
  imports: [
    GenericSubtitle,
    GenericButton,
    GenericConfirmModal,
    GenericEmptyState,
    GenericSkeleton,
    GenericTitle,
    HelpHintComponent,
    OrganizationPeriodReportSectionComponent,
    ParameterCreateDrawerComponent,
    SystemSettingsFormComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './system-settings-page.component.html',
  styleUrl: './system-settings-page.component.css',
})
export class SystemSettingsPageComponent implements LeaveConfirmable {
  protected readonly parameterHelp = PARAMETER_CATALOG_HELP_TOPICS;
  private readonly injector = inject(Injector);
  private readonly gitLinkService = inject(GitLinkSettingsService);
  private readonly mascotService = inject(MascotSettingsService);
  private readonly organizationGitService = inject(OrganizationGitIntegrationService);
  private readonly organizationContext = inject(OrganizationContextService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly organizationScope = inject(OrganizationScopedStorageService).scope;
  private readonly trustedDevicesService = inject(TrustedDevicesSettingsService);
  private readonly viewModeService = inject(ViewModeSettingsService);
  private readonly pageSizeService = inject(PageSizeSettingsService);
  private readonly i18n = inject(I18nPort);
  /** Dictionary loads are serialized so an older selection cannot finish last. */
  private languageChange: Promise<void> = Promise.resolve();
  private readonly toast = inject(ToastService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly form = viewChild(SystemSettingsFormComponent);
  private readonly permissions = inject(PermissionsService);
  private readonly parametersService = inject(ParametersService);

  /**
   * The Users git-link switch belongs to the organization: only a session of that organization
   * whose validated snapshot holds `users.organization.write` may read or write it.
   */
  /** The period report of the organization: `backoffice.org-reports.read` of the own organization. */
  protected readonly canExportOrganizationSummary = computed(() =>
    this.permissions.can('exportOrganizationSummary'),
  );
  protected readonly canManageOrganizationGitLink = computed(() =>
    this.permissions.can('manageOrganizationGitLinkSettings'),
  );

  /** The mascot is an organization setting too: it needs `users.organization.write`. */
  protected readonly canManageOrganizationMascot = computed(() =>
    this.permissions.can('manageOrganizationMascotSettings'),
  );

  /** The SYS write owns every settings section; the Git grant only sees its own fieldset. */
  protected readonly canManageSystemSettings = computed(() =>
    this.permissions.can('manageSystemSettings'),
  );

  /**
   * The maximum of trusted devices is an organization setting of Users. It also needs the SYS
   * write: the field lives in that section, and turning it off asks through the save
   * confirmation, which only that section renders. Without both, the field is not shown and
   * nothing is requested, instead of a field that could not be saved.
   */
  protected readonly canManageTrustedDevices = computed(
    () =>
      this.permissions.can('manageOrganizationTrustedDevices') && this.canManageSystemSettings(),
  );
  protected readonly canManageOrganizationGit = computed(() =>
    this.permissions.can('manageOrganizationGit'),
  );
  protected readonly gitOnly = computed(
    () => !this.canManageSystemSettings() && this.canManageOrganizationGit(),
  );

  /**
   * The settings service is created only when this person owns the SYS sections: a Git-only
   * session must not fetch them just because it opened the same screen.
   */
  private readonly systemSettings = computed(() =>
    this.canManageSystemSettings() ? this.injector.get(SystemSettingsService) : null,
  );
  private readonly settingsValues = computed(
    () => this.systemSettings()?.settings() ?? DEFAULT_SYSTEM_SETTINGS,
  );

  /** What the platform shows today as its name and logo; the form previews them as the default. */
  protected readonly currentBrandName = computed(() =>
    organizationBrandName(this.organizationContext.organization()),
  );
  protected readonly currentLogoUrl = computed(() => {
    const logo = this.organizationContext.organization()?.logoUrl?.trim();
    if (!logo) return null;
    return logo;
  });

  /**
   * Creating a parameter is `backoffice.parameters.write`, the same grant as in the parameter
   * catalog, and not the settings grant: the button and drawer follow it on both screens.
   */
  protected readonly canCreateParameters = computed(() => this.permissions.can('manageParameters'));

  /** Parameter creation drawer controls */
  protected readonly isReadOnly = computed(() => !this.canCreateParameters());
  /** The drawer offers only catalog definitions allowed in the active organization scope. */
  protected readonly organizationMode = computed(() => !!this.tokenStore.organizationId());
  protected readonly isCreateDrawerOpen = signal(false);
  protected readonly isCreatingParameter = signal(false);
  protected readonly createParameterError = signal<string | null>(null);

  /** Another organization or account: no open drawer or typed value of the previous one survives. */
  private readonly dropPreviousScope = resetOnOrganizationScopeChange(() => {
    this.isCreateDrawerOpen.set(false);
    this.isCreatingParameter.set(false);
    this.createParameterError.set(null);
    this.capabilityOwner.set('T12_BACKOFFICE');
  });
  protected readonly capabilityOwner = signal('T12_BACKOFFICE');
  protected readonly capabilitiesResource = this.parametersService.capabilitiesResource(() =>
    this.isCreateDrawerOpen() ? this.capabilityOwner() : undefined,
  );
  protected readonly capabilitiesFailed = computed(
    () => this.capabilitiesResource.error() !== undefined,
  );
  protected readonly capabilitiesLoading = computed(() => {
    if (this.capabilitiesFailed()) return false;
    const response = this.capabilitiesResource.value();
    return (
      this.capabilitiesResource.isLoading() ||
      this.capabilitiesResource.status() === 'idle' ||
      (response !== undefined && response.owner_microservice !== this.capabilityOwner())
    );
  });
  protected readonly capabilities = computed<ParameterCapability[]>(() => {
    if (this.capabilitiesLoading() || this.capabilitiesFailed()) return [];
    const response = this.capabilitiesResource.value();
    return response?.owner_microservice === this.capabilityOwner()
      ? response.parameters.filter(
          capability => capability.status === 'OFFERED' && capability.parameter_type === 'SYSTEM',
        )
      : [];
  });
  protected readonly capabilityCatalogVersion = computed<number | null>(() => {
    if (this.capabilitiesLoading() || this.capabilitiesFailed()) return null;
    const response = this.capabilitiesResource.value();
    return response?.owner_microservice === this.capabilityOwner()
      ? (response.catalog_version ?? null)
      : null;
  });
  protected readonly rejectedCapabilities = computed<ParameterRejection[]>(() => {
    if (this.capabilitiesLoading() || this.capabilitiesFailed()) return [];
    const response = this.capabilitiesResource.value();
    return response?.owner_microservice === this.capabilityOwner() ? (response.rejected ?? []) : [];
  });

  protected retryCapabilities(): void {
    this.capabilitiesResource.reload();
  }

  protected openCreateDrawer(): void {
    if (this.isReadOnly()) {
      return;
    }
    this.createParameterError.set(null);
    this.capabilityOwner.set('T12_BACKOFFICE');
    this.isCreateDrawerOpen.set(true);
  }

  protected closeCreateDrawer(): void {
    if (this.isCreatingParameter()) {
      return;
    }
    this.isCreateDrawerOpen.set(false);
    this.createParameterError.set(null);
  }

  protected onCreateParameter(payload: ParameterDefinitionRequest): void {
    if (this.isReadOnly()) {
      this.createParameterError.set(this.i18n.t('admin.backoffice.parameters.create.forbidden'));
      return;
    }
    if (this.isCreatingParameter()) {
      return;
    }
    this.isCreatingParameter.set(true);
    this.createParameterError.set(null);

    this.parametersService
      .createParameter(payload)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.isCreatingParameter.set(false);
          this.isCreateDrawerOpen.set(false);
          this.toast.success(
            this.i18n.t('admin.backoffice.parameters.create.successToast', {
              name: parameterDisplayName({ key: payload.param_key, name: payload.name }),
            }),
          );
          // This screen lists nothing the new parameter could join, but a created setting can
          // change what the settings show: read them again, as the catalog reloads its list.
          this.reloadSettings();
        },
        error: (err: unknown) => {
          this.isCreatingParameter.set(false);
          this.createParameterError.set(
            parameterErrorMessage(err, this.i18n, {
              403: 'admin.backoffice.parameters.create.forbidden',
              409: 'admin.backoffice.parameters.create.conflict',
            }),
          );
        },
      });
  }

  /** One placeholder per group of the form while the settings load. */
  protected readonly skeletonGroups = computed(() => [
    'organization',
    ...(this.canManageOrganizationGitLink() ? ['gitLink'] : []),
    ...(this.canManageOrganizationMascot() ? ['mascot'] : []),
    ...(this.canManageTrustedDevices() ? ['trustedDevices'] : []),
    'region',
    'formats',
    'reports',
    'viewMode',
    'visualization',
  ]);

  /** Help of the screen, beside its heading; the groups' helps live in the form. */
  protected readonly help = SYSTEM_SETTINGS_HELP_TOPICS;

  protected readonly isLoaded = computed(() => this.systemSettings()?.isLoaded() ?? false);
  protected readonly hasLoadError = computed(() => this.systemSettings()?.hasLoadError() ?? false);

  /**
   * What the admin is editing. When the saved settings change, the fields the admin edited keep
   * the edit and the rest follow the new values: a reload must neither wipe an edit nor bring
   * back a value someone else replaced. That only holds inside one organization and account: a
   * new scope starts from its own values, so an edit made for organization A never reaches B.
   */
  protected readonly draft = linkedSignal<
    { settings: SystemSettings; scope: string },
    SystemSettingsDraft
  >({
    source: () => ({ settings: this.settingsValues(), scope: this.organizationScope() }),
    computation: (source, previous) =>
      previous?.source.scope === source.scope
        ? rebaseDraft(previous.value, previous.source.settings, source.settings)
        : toDraft(
            source.settings,
            this.viewModeService.currentDefaultMode(),
            this.pageSizeService.currentDefaultSize(),
          ),
  });

  /**
   * Repository linking lives in users-service, apart from the system settings, but is drafted and
   * saved with them. The resource only exists while the platform capability is validated, so an
   * organization session never calls the endpoint. value() throws once its load failed, so every
   * read goes through hasValue().
   */
  private readonly gitLinkSettings = this.gitLinkService.settingsResource(
    this.canManageOrganizationGitLink,
  );

  /** What the switch shows; null until the stored value arrives. A reload resets it. */
  private readonly gitLinkDraft = linkedSignal(() =>
    this.gitLinkSettings.hasValue() ? this.gitLinkSettings.value().gitLinkRequired : null,
  );

  private readonly gitLinkDirty = computed(
    () =>
      this.canManageOrganizationGitLink() &&
      this.gitLinkSettings.hasValue() &&
      this.gitLinkDraft() !== this.gitLinkSettings.value().gitLinkRequired,
  );

  /** Translation key of the last failed save of the switch. */
  private readonly gitLinkError = signal<string | null>(null);

  protected readonly gitLink = computed<GitLinkField>(() => {
    if (this.gitLinkSettings.hasValue()) {
      const { updatedAt, updatedByName } = this.gitLinkSettings.value();
      return {
        status: 'ready',
        required: this.gitLinkDraft() ?? true,
        updatedAt,
        updatedByName,
        error: this.gitLinkError(),
      };
    }
    return this.gitLinkSettings.isLoading() ? { status: 'loading' } : { status: 'failed' };
  });

  /**
   * The mascot lives in users-service like the repository linking, and is drafted and saved with
   * the rest. The resource only exists with the organization capability. value() throws once its
   * load failed, so every read goes through hasValue().
   */
  private readonly mascotSettings = this.mascotService.settingsResource(
    this.canManageOrganizationMascot,
  );

  /** What the fields show; null until the stored value arrives. A reload resets it. */
  private readonly mascotDraft = linkedSignal<MascotSettings | null>(() =>
    this.mascotSettings.hasValue() ? this.mascotSettings.value() : null,
  );

  private readonly mascotDirty = computed(() => {
    const draft = this.mascotDraft();
    if (!this.canManageOrganizationMascot() || !this.mascotSettings.hasValue() || draft === null) {
      return false;
    }
    const saved = this.mascotSettings.value();
    return (
      draft.mascot !== saved.mascot ||
      draft.onSignIn !== saved.onSignIn ||
      draft.forStudents !== saved.forStudents ||
      draft.forStaff !== saved.forStaff
    );
  });

  /** Translation key of the last failed save of the mascot. */
  private readonly mascotError = signal<string | null>(null);

  protected readonly mascot = computed<MascotField>(() => {
    const draft = this.mascotDraft();
    if (this.mascotSettings.hasValue() && draft !== null) {
      return { status: 'ready', value: draft, error: this.mascotError() };
    }
    return this.mascotSettings.isLoading() ? { status: 'loading' } : { status: 'failed' };
  });

  /**
   * GitHub installation of the organization of the trusted session. It has its own flow, so the
   * resource loads and fails on its own; it only exists with the Git grant and an organization
   * session, and it rejects a response from another tenant.
   */
  private readonly organizationGitResource = this.organizationGitService.integrationResource();
  private readonly organizationGitLinking = signal(false);
  private readonly organizationGitError = signal('');
  private readonly organizationGitDetail = signal('');
  private readonly organizationGitResult = signal('');

  protected readonly organizationGit = computed<OrganizationGitView>(() => {
    const sessionOrganizationId = this.tokenStore.organizationId();
    const value = this.organizationGitResource.hasValue()
      ? this.organizationGitResource.value()
      : undefined;
    // Never show the installation of the previous tenant while its replacement loads.
    const current = value?.organizationId === sessionOrganizationId ? value : undefined;
    const failed =
      !!this.organizationGitResource.error() &&
      httpStatusOf(this.organizationGitResource.error()) !== 404;
    const state =
      current?.status === 'ACTIVE' ? (current.enabled ? 'linked' : 'disabled') : 'attention';
    return {
      loading: this.organizationGitResource.isLoading(),
      failed,
      organization: current?.organization?.trim() ?? '',
      state,
      linking: this.organizationGitLinking(),
      disabled:
        !this.canManageOrganizationGit() ||
        this.dirty() ||
        !!this.form()?.newDomain().trim() ||
        this.saving() ||
        this.organizationGitLinking() ||
        this.organizationGitResource.isLoading() ||
        failed,
      message: this.organizationGitError(),
      detail: this.organizationGitDetail(),
      // A callback query is feedback only; the GET remains the source of linked state.
      result: this.organizationGitResult(),
    };
  });

  /**
   * The maximum of trusted devices is an organization setting of users-service, apart from the
   * system settings, but is drafted and saved with them. The resource only exists with the
   * organization capability, and value() throws once its load failed, so every read goes through
   * hasValue().
   */
  private readonly trustedDevicesSetting = this.trustedDevicesService.settingResource(
    this.canManageTrustedDevices,
  );

  /** What the field shows, as text; null until the stored value arrives. A reload resets it. */
  private readonly trustedDevicesDraft = linkedSignal<string | null>(() =>
    this.trustedDevicesSetting.hasValue()
      ? String(this.trustedDevicesSetting.value().devices)
      : null,
  );

  /** Set on blur and on a save attempt, so the problem of the typed value shows from then on. */
  private readonly trustedDevicesTouched = signal(false);

  /** Translation key of the last failed save of the maximum. */
  private readonly trustedDevicesSaveError = signal<string | null>(null);

  /**
   * Whether the typed maximum is not the stored one; a value that is not a number counts. A
   * session that lost the capability has nothing pending, so a leftover draft never sends a PUT.
   */
  private readonly trustedDevicesDirty = computed(() => {
    const draft = this.trustedDevicesDraft();
    return (
      this.canManageTrustedDevices() &&
      this.trustedDevicesSetting.hasValue() &&
      draft !== null &&
      !sameTrustedDevices(draft, this.trustedDevicesSetting.value().devices)
    );
  });

  private readonly trustedDevicesProblem = computed(() => {
    const draft = this.trustedDevicesDraft();
    return draft === null ? null : validateTrustedDevices(draft);
  });

  protected readonly trustedDevices = computed<TrustedDevicesField>(() => {
    if (this.trustedDevicesSetting.hasValue()) {
      const problem = this.trustedDevicesTouched() ? this.trustedDevicesProblem() : null;
      return {
        status: 'ready',
        value: this.trustedDevicesDraft() ?? '',
        error: problem ?? this.trustedDevicesSaveError(),
      };
    }
    return this.trustedDevicesSetting.isLoading() ? { status: 'loading' } : { status: 'failed' };
  });

  /** Errors the backend answered on the last save, by field. */
  private readonly saveErrors = signal<SystemSettingsErrors>({});

  /** Limits the admin already left: their problems show; the one being typed waits for blur. */
  private readonly touchedLimits = signal<ReadonlySet<ReportLimitField>>(new Set());

  /** Set by a save attempt: from then on every limit shows its problem. */
  private readonly showAllLimitErrors = signal(false);

  /** Set on blur and on a save attempt, so the domain error shows from then on. */
  private readonly domainTouched = signal(false);

  protected readonly saving = signal(false);

  /**
   * Asks, in the kit's confirmation dialog, before a change that reaches every user (language,
   * time zone). The dialog starts on its cancel button, since the change is global.
   */
  private readonly confirmingSave = signal(false);

  /**
   * The confirmation shows while there is still a language or time zone change to confirm, and
   * never while a save runs: the kit dialog has no disabled state for its confirm button.
   */
  protected readonly showConfirmation = computed(
    () => this.confirmingSave() && !this.saving() && this.sensitiveChanges().length > 0,
  );

  /** "Descartar cambios" was pressed: the changes go only once the admin confirms it. */
  protected readonly confirmingDiscard = signal(false);

  /** A navigation held back by unsaved changes, waiting for the admin's answer. */
  protected readonly pendingLeave = signal<string | null>(null);
  private leaveConfirmed = false;

  /** When this session last saved, in the platform's time zone; null before the first save. */
  private readonly lastSavedAt = signal<Date | null>(null);

  /** Set when the page goes away: a save still in flight then reports by toast only. */
  private destroyed = false;

  private readonly limitErrors = computed(() => validateReportLimits(this.draft().reportLimits));
  private readonly domainError = computed(() =>
    validateInstitutionalDomains(this.draft().institutionalDomains),
  );

  protected readonly errors = computed<SystemSettingsErrors>(() => {
    const shown: SystemSettingsErrors = { ...this.saveErrors() };
    const limitErrors = this.limitErrors();
    const touched = this.touchedLimits();
    for (const field of REPORT_LIMIT_FIELDS) {
      if (limitErrors[field] && (this.showAllLimitErrors() || touched.has(field))) {
        shown[field] = limitErrors[field];
      }
    }
    const domainError = this.domainError();
    if (domainError && this.domainTouched()) {
      shown.institutionalDomains = domainError;
      shown.institutionalDomain = domainError;
    }
    return shown;
  });

  private readonly pendingFields = computed(() => dirtyFields(this.draft(), this.settingsValues()));

  private readonly viewModeDirty = computed(
    () => this.draft().viewMode !== this.viewModeService.currentDefaultMode(),
  );

  private readonly pageSizeDirty = computed(
    () => this.draft().pageSize !== this.pageSizeService.currentDefaultSize(),
  );

  /**
   * Text typed in "Other..." while the admin uses it; null when a listed size is picked. Another
   * organization starts a new draft, so it closes too.
   */
  private readonly pageSizeCustom = linkedSignal<string, string | null>({
    source: this.organizationScope,
    computation: () => null,
  });

  /** A typed amount outside `1..MAX_PAGE_SIZE` blocks the save, so it never falls back silently. */
  private readonly pageSizeProblem = computed(() => {
    const custom = this.pageSizeCustom();
    return custom !== null && parsePageSize(custom, 0) === 0
      ? 'admin.settings.errors.customPageSize'
      : null;
  });

  protected readonly pageSizeField = computed<PageSizeField>(() => ({
    custom: this.pageSizeCustom(),
    error: this.pageSizeProblem(),
  }));

  protected readonly dirty = computed(
    () =>
      this.pendingFields().length > 0 ||
      this.gitLinkDirty() ||
      this.mascotDirty() ||
      this.trustedDevicesDirty() ||
      this.viewModeDirty() ||
      this.pageSizeDirty() ||
      this.pageSizeProblem() !== null,
  );

  /** "Sin guardar: Zona horaria oficial y Período de los reportes." */
  protected readonly pendingSummary = computed(() => {
    const names = this.pendingFields().map(field => this.i18n.t(FIELD_LABEL_KEYS[field]));
    if (this.gitLinkDirty()) names.push(this.i18n.t(GIT_LINK_LABEL_KEY));
    if (this.mascotDirty()) names.push(this.i18n.t(MASCOT_LABEL_KEY));
    if (this.trustedDevicesDirty()) names.push(this.i18n.t(TRUSTED_DEVICES_LABEL_KEY));
    if (this.viewModeDirty()) names.push(this.i18n.t(FIELD_LABEL_KEYS.viewMode));
    if (this.pageSizeDirty() || this.pageSizeProblem() !== null) {
      names.push(this.i18n.t(FIELD_LABEL_KEYS.pageSize));
    }
    if (names.length === 0) return '';
    const list =
      names.length === 1
        ? names[0]
        : this.i18n.t('admin.settings.actions.listJoin', {
            first: names.slice(0, -1).join(', '),
            last: names[names.length - 1],
          });
    return this.i18n.t('admin.settings.actions.pending', { list });
  });

  /** "Guardado a las 14:52" once this session saved, so the result outlives the toast. */
  protected readonly savedNote = computed(() => {
    const savedAt = this.lastSavedAt();
    if (!savedAt) return '';
    const { language, timeZone, dateTimeFormat } = this.settingsValues();
    // The clock of SYS-03, 24-hour unless it was set to 12: the language alone would show AM/PM in
    // English.
    const hourCycle = extractTimeCycle(dateTimeFormat) === '12h' ? 'h12' : 'h23';
    let time: string;
    try {
      time = new Intl.DateTimeFormat(previewLocale(language), {
        hour: '2-digit',
        minute: '2-digit',
        hourCycle,
        timeZone,
      }).format(savedAt);
    } catch {
      time = new Intl.DateTimeFormat(previewLocale(language), {
        hour: '2-digit',
        minute: '2-digit',
        hourCycle,
      }).format(savedAt);
    }
    return this.i18n.t('admin.settings.actions.savedAt', { time });
  });

  /** How the drafted settings look, beside the form; the period only while the limits are valid. */
  protected readonly preview = computed<SettingsPreview>(() => {
    const draft = this.draft();
    const { minDays, defaultDays, maxDays } = draft.reportLimits;
    const trustedDevicesDraft = this.trustedDevicesDraft();
    return {
      language: this.optionLabel('language', draft.language),
      timeZone: this.optionLabel('timeZone', draft.timeZone),
      date: formatDatePreview(draft.dateTimeFormat, draft.timeZone, previewLocale(draft.language)),
      number: formatNumberPreview(draft.numberLocale),
      period:
        Object.keys(this.limitErrors()).length === 0
          ? { days: defaultDays.trim(), min: minDays.trim(), max: maxDays.trim() }
          : null,
      institutionalDomains: this.domainError() === null ? draft.institutionalDomains : null,
      institutionalDomain: this.domainError() === null ? draft.institutionalDomain.trim() : null,
      gitLinkRequired: this.canManageOrganizationGitLink() ? this.gitLinkDraft() : null,
      mascot: this.canManageOrganizationMascot() ? this.mascotDraft() : null,
      trustedDevices:
        trustedDevicesDraft === null ? null : parseTrustedDevices(trustedDevicesDraft),
      viewMode: this.i18n.t('admin.settings.viewMode.' + draft.viewMode),
      pageSize: this.i18n.t('admin.settings.preview.pageSizeValue', { size: draft.pageSize }),
      defaultChartType: this.chartTypeLabel(draft.defaultChartType),
    };
  });

  protected readonly viewModeOptions = computed<GenericSelectOption[]>(() => [
    { value: 'cards', label: this.i18n.t('admin.settings.viewMode.cards') },
    { value: 'list', label: this.i18n.t('admin.settings.viewMode.list') },
  ]);

  protected readonly pageSizeOptions = computed<GenericSelectOption[]>(() => {
    const baseOptions = DEFAULT_PAGE_SIZE_OPTIONS;
    const current = this.draft().pageSize;
    const options: GenericSelectOption[] = baseOptions.map(size => ({
      value: String(size),
      label: String(size),
    }));
    if (!baseOptions.includes(current)) {
      options.push({ value: String(current), label: String(current) });
      options.sort((a, b) => Number(a.value) - Number(b.value));
    }
    options.push({
      value: PAGE_SIZE_CUSTOM_OPTION,
      label: this.i18n.t('admin.settings.fields.pageSize.other'),
    });
    return options;
  });

  protected readonly languageOptions = computed<GenericSelectOption[]>(() =>
    withCurrent(SUPPORTED_LANGUAGES, this.draft().language).map(language => ({
      value: language,
      label: this.labelOr(`admin.settings.languages.${language}`, language),
    })),
  );

  protected readonly timeZoneOptions = computed<GenericSelectOption[]>(() => {
    // Offsets of today: a zone with daylight saving time shows the one in force now.
    const now = new Date();
    return withCurrent(TIME_ZONES, this.settingsValues().timeZone).map(zone => ({
      value: zone,
      label: this.i18n.t('admin.settings.timeZoneOption', {
        offset: this.formatOffset(zoneOffset(zone, now)),
        name: this.timeZoneName(zone),
      }),
    }));
  });

  protected readonly dateTimeFormatOptions = computed<GenericSelectOption[]>(() => {
    const { timeZone, language } = this.draft();
    return withCurrent(DATE_TIME_FORMATS, this.settingsValues().dateTimeFormat).map(pattern => ({
      value: pattern,
      // The admin picks how a date looks; the pattern only shows when it cannot be previewed.
      label: formatDatePreview(pattern, timeZone, previewLocale(language)) ?? pattern,
    }));
  });

  protected readonly numberLocaleOptions = computed<GenericSelectOption[]>(() =>
    withCurrent(NUMBER_LOCALES, this.settingsValues().numberLocale).map(locale => {
      const name = this.numberLocaleName(locale);
      const sample = formatNumberPreview(locale);
      return {
        value: locale,
        label: sample ? this.i18n.t('admin.settings.numberLocaleOption', { name, sample }) : name,
      };
    }),
  );

  /**
   * Language and time zone changes, as the confirmation lists them, and turning trusted devices
   * off: it removes the devices of every user of the organization, who cannot get them back.
   */
  protected readonly sensitiveChanges = computed<SensitiveChange[]>(() => {
    const saved = toDraft(this.settingsValues());
    const draft = this.draft();
    const changes = SENSITIVE_FIELDS.filter(field => draft[field] !== saved[field]).map(field => ({
      label: this.i18n.t(FIELD_LABEL_KEYS[field]),
      from: this.optionLabel(field, saved[field] as string),
      to: this.optionLabel(field, draft[field] as string),
    }));
    // Dirty already implies a loaded value; reading it through hasValue() keeps the text honest
    // even if that ever changes.
    const stored = this.trustedDevicesSetting.hasValue()
      ? this.trustedDevicesSetting.value().devices
      : null;
    if (
      stored !== null &&
      this.trustedDevicesDirty() &&
      parseTrustedDevices(this.trustedDevicesDraft() ?? '') === 0
    ) {
      changes.push({
        label: this.i18n.t(TRUSTED_DEVICES_LABEL_KEY),
        from: String(stored),
        to: this.i18n.t('admin.settings.preview.trustedDevicesOff'),
      });
    }
    return changes;
  });

  constructor() {
    // The GitHub callback only reports a result; the GET stays the source of linked state.
    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(params => {
      const result = params.get('result');
      if (!result) return;
      const key = CALLBACK_RESULTS.get(result) ?? 'failed';
      this.organizationGitResult.set(`admin.settings.organizationGit.results.${key}`);
      this.organizationGitResource.reload();
      void this.router.navigate([], {
        relativeTo: this.route,
        queryParams: { result: null },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      });
    });

    // Another organization means another installation: drop the feedback of A at once. The first
    // run only records the current identity, so it never eats the callback result read above.
    let lastIdentity: string | null | undefined;
    effect(() => {
      const identity = this.identity();
      if (lastIdentity === undefined) {
        lastIdentity = identity;
        return;
      }
      if (identity === lastIdentity || identity === null) return;
      lastIdentity = identity;
      untracked(() => {
        this.organizationGitLinking.set(false);
        this.organizationGitError.set('');
        this.organizationGitDetail.set('');
        this.organizationGitResult.set('');
      });
    });

    // Warns before the tab is closed or reloaded with unsaved changes. In-app navigation is
    // covered by the leave guard; the browser shows its own text for this event.
    effect(onCleanup => {
      if (!this.dirty() || typeof window === 'undefined') return;
      const handler = (event: BeforeUnloadEvent): void => {
        event.preventDefault();
        event.returnValue = '';
      };
      window.addEventListener('beforeunload', handler);
      onCleanup(() => window.removeEventListener('beforeunload', handler));
    });
    this.destroyRef.onDestroy(() => (this.destroyed = true));
  }

  private reloadSettings(): void {
    this.systemSettings()?.reload();
  }

  private updateSetting<K extends SystemSettingKey>(
    key: K,
    value: SystemSettingValueMap[K],
  ): Observable<TypedSystemSetting<K>> {
    const service = this.systemSettings();
    if (!service) {
      return throwError(() => new Error('System settings are not available for this session.'));
    }
    return service.update(key, value);
  }

  protected retry(): void {
    this.reloadSettings();
  }

  protected retryGitLink(): void {
    this.gitLinkSettings.reload();
  }

  protected retryMascot(): void {
    this.mascotSettings.reload();
  }

  protected retryOrganizationGit(): void {
    this.organizationGitResource.reload();
  }

  protected linkOrganizationGit(): void {
    if (this.organizationGit().disabled) return;
    const returnPath = this.returnPath();
    if (!returnPath) {
      this.organizationGitDetail.set('');
      this.organizationGitError.set('admin.settings.organizationGit.startError');
      return;
    }
    const startedFor = this.identity();
    this.organizationGitLinking.set(true);
    this.organizationGitError.set('');
    this.organizationGitDetail.set('');
    this.organizationGitResult.set('');
    this.organizationGitService
      .startInstallation(returnPath)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response => {
          this.organizationGitLinking.set(false);
          // A flow started in organization A must not be continued from B.
          if (this.identity() !== startedFor || !this.canManageOrganizationGit()) return;
          try {
            const url = new URL(response.authorizationUrl);
            if (
              url.protocol !== 'https:' ||
              !['github.com', 'www.github.com'].includes(url.hostname) ||
              url.username ||
              url.password
            ) {
              throw new Error('Invalid authorization URL');
            }
            this.redirectToGithub(url.href);
          } catch {
            this.organizationGitError.set('admin.settings.organizationGit.startError');
          }
        },
        error: (error: unknown) => {
          this.organizationGitLinking.set(false);
          if (this.identity() !== startedFor) return;
          const status = httpStatusOf(error);
          if (status === 403) {
            this.organizationGitDetail.set('');
            this.organizationGitError.set('admin.settings.organizationGit.forbidden');
            return;
          }
          // The known pending conflict follows the language; any other 409 falls back to the
          // translated generic error, so a backend detail never reaches the screen.
          if (isPendingInstallationConflict(error)) {
            this.organizationGitDetail.set('');
            this.organizationGitError.set('admin.settings.organizationGit.pendingInstallation');
            return;
          }
          this.organizationGitDetail.set('');
          this.organizationGitError.set('admin.settings.organizationGit.startError');
        },
      });
  }

  /** Organization of the current URL and session; a change means a different installation. */
  private identity(): string | null {
    const slug = this.organizationContext.slug();
    const organizationId = this.tokenStore.organizationId();
    return slug && organizationId ? `${slug}:${organizationId}` : null;
  }

  /** Relative path of this screen, persisted by Backoffice with the installation flow. */
  private returnPath(): string | null {
    const slug = this.organizationContext.slug();
    return slug ? `/o/${encodeURIComponent(slug)}/admin/settings` : null;
  }

  /** Same-tab installation; Backoffice owns the callback and its configured return URL. */
  redirectToGithub(url: string): void {
    window.location.assign(url);
  }

  protected onGitLinkChange(required: boolean): void {
    if (!this.canManageOrganizationGitLink()) return;
    this.gitLinkDraft.set(required);
    this.gitLinkError.set(null);
  }

  protected onMascotChange(settings: MascotSettings): void {
    if (!this.canManageOrganizationMascot()) return;
    this.mascotDraft.set(settings);
    this.mascotError.set(null);
  }

  protected retryTrustedDevices(): void {
    this.trustedDevicesSetting.reload();
  }

  protected onTrustedDevicesChange(text: string): void {
    if (!this.canManageTrustedDevices() || !this.trustedDevicesSetting.hasValue()) return;
    this.trustedDevicesDraft.set(text);
    this.trustedDevicesSaveError.set(null);
  }

  /** A valid typed amount becomes the drafted size; an invalid one stays with its error. */
  protected onPageSizeCustomChange(text: string): void {
    this.pageSizeCustom.set(text);
    const size = parsePageSize(text, 0);
    if (size > 0) {
      this.draft.update(draft => ({ ...draft, pageSize: size }));
    }
  }

  /** The maximum lost focus: from now on its problem shows, and clears as soon as it is fixed. */
  protected onTrustedDevicesBlur(): void {
    this.trustedDevicesTouched.set(true);
  }

  protected onFieldChange({ field, value }: SettingFieldChange): void {
    if (field === 'viewMode') {
      this.draft.update(draft => ({ ...draft, viewMode: value as ViewMode }));
    } else if (field === 'defaultChartType') {
      if (isDefaultChartType(value)) {
        this.draft.update(draft => ({ ...draft, defaultChartType: value }));
      }
    } else if (field === 'pageSize') {
      const size = parsePageSize(value, 0);
      if (size > 0) {
        this.pageSizeCustom.set(null);
        this.draft.update(draft => ({ ...draft, pageSize: size }));
      }
    } else {
      this.draft.update(draft => ({ ...draft, [field]: value }));
    }
    if (field === 'language' && isSupportedLang(value)) {
      this.languageChange = this.languageChange
        .then(() => this.i18n.setLang(value))
        .catch(() => {
          this.toast.error(this.i18n.t('admin.settings.errors.languageChange'));
        });
    }
    this.clearSaveError(field);
  }

  protected onLimitChange({ field, value }: ReportLimitChange): void {
    this.draft.update(draft => ({
      ...draft,
      reportLimits: { ...draft.reportLimits, [field]: value },
    }));
    this.clearSaveError('reportLimits');
  }

  /** A limit was left: from now on its problem shows, and clears as soon as it is fixed. */
  protected onLimitBlur(field: ReportLimitField): void {
    if (!this.touchedLimits().has(field)) {
      this.touchedLimits.update(touched => new Set([...touched, field]));
    }
  }

  /** The institutional domains list was updated (added or removed). */
  protected onDomainsChange(domains: string[]): void {
    this.draft.update(draft => ({
      ...draft,
      institutionalDomains: domains,
      institutionalDomain: domains[0] ?? '',
    }));
    this.clearSaveError('institutionalDomains');
    this.clearSaveError('institutionalDomain');
  }

  /** The institutional domain field lost focus: its validation error shows from now on. */
  protected onDomainBlur(): void {
    this.domainTouched.set(true);
  }

  /** "Descartar cambios" drops every unsaved change, so it asks first. */
  protected requestDiscard(): void {
    if (this.dirty() && !this.saving()) {
      this.confirmingDiscard.set(true);
    }
  }

  /** The admin confirmed: the fields go back to what is saved. */
  protected confirmDiscard(): void {
    this.confirmingDiscard.set(false);
    this.discard();
    // The discard button turns disabled under the focus: move it to the status line.
    this.form()?.focusStatus();
  }

  /** Back to editing, with every change kept. */
  protected cancelDiscard(): void {
    this.confirmingDiscard.set(false);
  }

  protected discard(): void {
    this.draft.set(
      toDraft(
        this.settingsValues(),
        this.viewModeService.currentDefaultMode(),
        this.pageSizeService.currentDefaultSize(),
      ),
    );
    if (this.gitLinkSettings.hasValue()) {
      this.gitLinkDraft.set(this.gitLinkSettings.value().gitLinkRequired);
    }
    if (this.mascotSettings.hasValue()) {
      this.mascotDraft.set(this.mascotSettings.value());
    }
    if (this.trustedDevicesSetting.hasValue()) {
      this.trustedDevicesDraft.set(String(this.trustedDevicesSetting.value().devices));
    }
    this.resetFeedback();
  }

  /** Validates, then saves, asking first when the change reaches every user. */
  protected save(): void {
    if (this.saving()) return;
    this.form()?.commitPendingDomainInput();
    const hasLimitErrors = Object.keys(this.limitErrors()).length > 0;
    const domainError = this.domainError();
    const trustedDevicesInvalid =
      this.trustedDevicesDirty() && this.trustedDevicesProblem() !== null;
    const pageSizeInvalid = this.pageSizeProblem() !== null;
    if (hasLimitErrors || domainError || trustedDevicesInvalid || pageSizeInvalid) {
      if (hasLimitErrors) {
        this.showAllLimitErrors.set(true);
      }
      if (domainError) {
        this.domainTouched.set(true);
      }
      if (trustedDevicesInvalid) {
        this.trustedDevicesTouched.set(true);
      }
      this.form()?.focusFirstInvalid();
      return;
    }
    if (
      changedSettings(this.draft(), this.settingsValues()).length === 0 &&
      !this.gitLinkDirty() &&
      !this.mascotDirty() &&
      !this.trustedDevicesDirty() &&
      !this.viewModeDirty() &&
      !this.pageSizeDirty()
    ) {
      return;
    }
    if (this.sensitiveChanges().length > 0) {
      // The confirmation takes focus when it opens, so a keyboard or screen reader user meets
      // the question right away.
      this.confirmingSave.set(true);
      return;
    }
    this.applyChanges();
  }

  /**
   * The confirmation leaves the page with the button that had focus, so focus moves to the
   * status line, which stays on screen and says what is pending while the save runs.
   */
  protected confirmSave(): void {
    this.confirmingSave.set(false);
    if (this.saving()) return;
    this.form()?.focusStatus();
    this.applyChanges();
  }

  /** Hides the question and puts focus back on the save button, where the admin was. */
  protected cancelSave(): void {
    this.confirmingSave.set(false);
    this.form()?.focusSave();
  }

  /**
   * Asked by the route guard before any navigation leaves the page. Unsaved changes hold the
   * navigation back and open a confirmation; confirming resumes it. Changes being saved are not
   * unsaved: the save goes on after the page leaves and its toast reports the result.
   * @param targetUrl the URL the router was heading to
   */
  canLeave(targetUrl: string): boolean {
    if (this.leaveConfirmed || this.saving() || !this.dirty()) return true;
    if (!this.pendingLeave()) {
      this.confirmingSave.set(false);
      this.pendingLeave.set(targetUrl);
    }
    return false;
  }

  /** Leaves through the held navigation; the changes are dropped only if it succeeds. */
  protected confirmLeave(): void {
    const url = this.pendingLeave();
    this.pendingLeave.set(null);
    if (url === null) return;
    // The flag clears once the resumed navigation settles, so a second guard run inside the
    // same navigation still sees it, without leaving the page unguarded afterwards.
    this.leaveConfirmed = true;
    void this.router.navigateByUrl(url).finally(() => {
      this.leaveConfirmed = false;
    });
  }

  protected cancelLeave(): void {
    this.pendingLeave.set(null);
  }

  private applyChanges(): void {
    const changes = changedSettings(this.draft(), this.settingsValues());
    const requests: Observable<SaveResult>[] = changes.map(change =>
      this.updateSetting(change.key, change.value).pipe(
        map((): SaveResult => ({ change, target: 'setting', error: null })),
        catchError((error: unknown) => of<SaveResult>({ change, target: 'setting', error })),
      ),
    );
    const gitLinkRequired = this.gitLinkDraft();
    if (this.canManageOrganizationGitLink() && this.gitLinkDirty() && gitLinkRequired !== null) {
      requests.push(
        this.gitLinkService.update(gitLinkRequired).pipe(
          // The answer carries who changed it and when, so it replaces the stored value as is.
          tap(saved => this.gitLinkSettings.set(saved)),
          map((): SaveResult => ({ change: null, target: 'gitLink', error: null })),
          catchError((error: unknown) =>
            of<SaveResult>({ change: null, target: 'gitLink', error }),
          ),
        ),
      );
    }
    const mascot = this.mascotDraft();
    if (this.canManageOrganizationMascot() && this.mascotDirty() && mascot !== null) {
      requests.push(
        this.mascotService.update(mascot).pipe(
          // The answer carries the value stored, so it replaces the stored value as is.
          tap(saved => {
            this.mascotSettings.set(saved);
            // The admin saving it is never a student: the "other roles" place is theirs. Without
            // this they would see the old mascot everywhere until they reload.
            this.tokenStore.patchClaims({ mascot: saved.forStaff ? saved.mascot : 'NONE' });
            // The sign-in screen reads the cached public context of the organization.
            this.organizationContext.refresh();
          }),
          map((): SaveResult => ({ change: null, target: 'mascot', error: null })),
          catchError((error: unknown) => of<SaveResult>({ change: null, target: 'mascot', error })),
        ),
      );
    }
    const trustedDevices = parseTrustedDevices(this.trustedDevicesDraft() ?? '');
    if (this.trustedDevicesDirty() && trustedDevices !== null) {
      requests.push(
        this.trustedDevicesService.update(trustedDevices).pipe(
          // The answer carries the value in force, so it replaces the stored value as is.
          tap(saved => this.trustedDevicesSetting.set(saved)),
          map((): SaveResult => ({ change: null, target: 'trustedDevices', error: null })),
          catchError((error: unknown) =>
            of<SaveResult>({ change: null, target: 'trustedDevices', error }),
          ),
        ),
      );
    }
    if (this.viewModeDirty()) {
      const mode = this.draft().viewMode;
      requests.push(
        this.viewModeService.update(mode).pipe(
          map((): SaveResult => ({ change: null, target: 'viewMode', error: null })),
          catchError((error: unknown) =>
            of<SaveResult>({ change: null, target: 'viewMode', error }),
          ),
        ),
      );
    }
    if (this.pageSizeDirty()) {
      const size = this.draft().pageSize;
      requests.push(
        this.pageSizeService.update(size).pipe(
          map((): SaveResult => ({ change: null, target: 'pageSize', error: null })),
          catchError((error: unknown) =>
            of<SaveResult>({ change: null, target: 'pageSize', error }),
          ),
        ),
      );
    }
    if (requests.length === 0) return;

    const attempted = this.draft();
    this.saving.set(true);
    this.saveErrors.set({});
    this.gitLinkError.set(null);
    this.mascotError.set(null);
    this.trustedDevicesSaveError.set(null);
    // Not cut when the page goes away: an aborted PUT may already be applied on the server, and
    // only a finished one lets the service record the new value for the rest of the front.
    forkJoin(requests).subscribe(results => this.applyResults(results, attempted));
  }

  private applyResults(results: SaveResult[], attempted: SystemSettingsDraft): void {
    this.saving.set(false);
    const failed = results.filter(result => result.error !== null);
    const failedSettings = failed.filter(
      (result): result is SaveResult & { change: SettingChange } => result.change !== null,
    );

    // The rejected values stay in their fields, so the admin can fix them instead of typing
    // them again.
    this.draft.update(draft => {
      const next = { ...draft };
      for (const { change } of failedSettings) {
        Object.assign(next, { [change.field]: attempted[change.field] });
      }
      return next;
    });
    this.saveErrors.set(
      Object.fromEntries(
        failedSettings.map(({ change, error }) => [change.field, saveErrorKey(error)]),
      ),
    );

    // A rejected switch keeps its value too; on a conflict the reload shows what is stored now.
    const gitLinkFailure = failed.find(result => result.target === 'gitLink');
    if (gitLinkFailure) {
      const key = gitLinkErrorKey(gitLinkFailure.error);
      this.gitLinkError.set(key);
      if (key === 'admin.settings.gitLink.conflict') this.gitLinkSettings.reload();
    }

    // A rejected mascot keeps its value too, with its error next to the fields.
    if (failed.some(result => result.target === 'mascot')) {
      this.mascotError.set('admin.settings.mascot.saveError');
    }

    // A rejected maximum keeps the typed value, with its error next to the field.
    const trustedDevicesFailure = failed.find(result => result.target === 'trustedDevices');
    if (trustedDevicesFailure) {
      this.trustedDevicesSaveError.set(saveErrorKey(trustedDevicesFailure.error));
    }

    if (failed.length === 0) {
      // The saved size is now one of the select options: the custom field closes.
      this.pageSizeCustom.set(null);
      this.touchedLimits.set(new Set());
      this.showAllLimitErrors.set(false);
      this.domainTouched.set(false);
      this.trustedDevicesTouched.set(false);
      this.lastSavedAt.set(new Date());
      this.toast.success(
        this.i18n.t('admin.settings.messages.saved'),
        this.i18n.t('admin.settings.messages.savedDetail'),
      );
      // The save button turns disabled under the focus: move it to the note that says it saved.
      if (!this.destroyed) this.form()?.focusStatus();
      return;
    }
    if (failed.length < results.length) {
      this.lastSavedAt.set(new Date());
      this.toast.warning(
        this.i18n.t('admin.settings.messages.partial'),
        this.i18n.t('admin.settings.messages.partialDetail'),
      );
    } else {
      this.toast.error(
        this.i18n.t('admin.settings.messages.failed'),
        this.i18n.t('admin.settings.messages.failedDetail'),
      );
    }
    if (!this.destroyed) this.form()?.focusFirstInvalid();
  }

  private resetFeedback(): void {
    this.saveErrors.set({});
    this.gitLinkError.set(null);
    this.mascotError.set(null);
    this.trustedDevicesSaveError.set(null);
    this.trustedDevicesTouched.set(false);
    this.touchedLimits.set(new Set());
    this.showAllLimitErrors.set(false);
    this.domainTouched.set(false);
    this.pageSizeCustom.set(null);
  }

  private clearSaveError(field: keyof SystemSettingsDraft): void {
    if (this.saveErrors()[field]) {
      this.saveErrors.update(({ [field]: _cleared, ...rest }) => rest);
    }
  }

  /** The label a select shows for a value, for the confirmation's from and to. */
  private optionLabel(field: keyof SystemSettingsDraft, value: string): string {
    if (field === 'language') return this.labelOr(`admin.settings.languages.${value}`, value);
    if (field === 'timeZone') {
      return this.i18n.t('admin.settings.timeZoneOption', {
        offset: this.formatOffset(zoneOffset(value, new Date())),
        name: this.timeZoneName(value),
      });
    }
    return value;
  }

  private timeZoneName(zone: string): string {
    const key = TIME_ZONE_NAME_KEYS[zone];
    return key ? this.labelOr(`admin.settings.timeZones.${key}`, zone) : zone;
  }

  private numberLocaleName(locale: string): string {
    const key = NUMBER_LOCALE_NAME_KEYS[locale];
    return key ? this.labelOr(`admin.settings.numberLocales.${key}`, locale) : locale;
  }

  private chartTypeLabel(value: DefaultChartType): string {
    const key = CHART_TYPE_OPTION_KEYS[value];
    return this.labelOr(key, value);
  }

  private labelOr(key: string, fallback: string): string {
    return this.i18n.has(key) ? this.i18n.t(key) : fallback;
  }

  /** "-0300" → "-03:00". */
  private formatOffset(offset: string): string {
    return `${offset.slice(0, 3)}:${offset.slice(3)}`;
  }
}
