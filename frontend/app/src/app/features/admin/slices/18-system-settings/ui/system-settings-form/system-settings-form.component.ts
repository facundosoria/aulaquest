import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
  WritableSignal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDisclosure,
  GenericDropdown,
  GenericIcon,
  GenericIconButton,
  GenericImportButton,
  GenericInput,
  GenericMenuItem,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericSpinner,
  GenericSwitch,
  GenericTitle,
} from '@2026-p4-fe/ui';

import {
  ORGANIZATION_FAVICON_ACCEPT,
  ORGANIZATION_LOGO_ACCEPT,
  SUPPORTED_CHART_TYPES,
  normalizeDomainString,
} from '../../../../../../core/config/system-settings';
import { AppDateTimePipe } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { mascotLabel } from '../../../../../../core/mascot/mascot-label';
import { MASCOT_OPTIONS, MascotSettings } from '../../../../../../core/mascot/mascot.models';
import { DEFAULT_FAVICON_SVG } from '../../../../../../core/services/favicon.service';
import { MAX_PAGE_SIZE } from '../../../../../../core/pagination';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { environment } from '../../../../../../../environments/environment';
import { MascotSettingsFieldsComponent } from '../../../../../organization/ui/mascot-settings-fields/mascot-settings-fields.component';

import { OrganizationGitField } from '../../data-access/organization-git-integration.service';
import {
  CHART_TYPE_OPTION_KEYS,
  MAX_PERIOD_DAYS,
  MAX_TRUSTED_DEVICES,
  ReportLimitField,
  SystemSettingsDraft,
  SystemSettingsErrors,
  applyTimeCycle,
  extractTimeCycle,
  isSelectableTimeCycle,
  organizationFaviconType,
  organizationLogoType,
  parseDomainInputs,
  readOrganizationFavicon,
  readOrganizationLogo,
  validateNewDomainInput,
  validateOrganizationFaviconFile,
  validateOrganizationLogoFile,
} from '../../data-access/system-settings-form';
import { SYSTEM_SETTINGS_HELP_TOPICS } from '../../help-topics';

/** A change to one of the select-backed, text-backed or file-backed settings. */
export interface SettingFieldChange {
  field:
    | 'organizationLogo'
    | 'organizationFavicon'
    | 'language'
    | 'timeZone'
    | 'dateTimeFormat'
    | 'numberLocale'
    | 'institutionalDomain'
    | 'viewMode'
    | 'pageSize'
    | 'defaultChartType';
  value: string;
}

/**
 * How the drafted settings look, for the preview beside the form. A value that cannot be shown
 * (an unknown pattern or locale, report limits still invalid) is null.
 */
export interface SettingsPreview {
  language: string;
  timeZone: string;
  date: string | null;
  number: string | null;
  period: { days: string; min: string; max: string } | null;
  institutionalDomains: string[] | null;
  institutionalDomain: string | null;
  /** Whether students must link a repository provider; null while it is not loaded. */
  gitLinkRequired: boolean | null;
  /** Mascot and where it shows; null while it is not loaded. */
  mascot: MascotSettings | null;
  /** Maximum of trusted devices per user (0 = off); null while it is not loaded or invalid. */
  trustedDevices: number | null;
  /** Default view mode (cards vs list). */
  viewMode: string;
  /** Default page size limit. */
  pageSize: string;
  /** Default chart type label. */
  defaultChartType: string;
}

/**
 * The repository linking switch. It lives in users-service, not in the system settings, so it
 * loads and fails on its own; `error` is the translation key of the last failed save.
 */
export type GitLinkField =
  | { status: 'loading' }
  | { status: 'failed' }
  | {
      status: 'ready';
      required: boolean;
      updatedAt: string | null;
      updatedByName: string | null;
      error: string | null;
    };

/**
 * The mascot of the organization. It lives in users-service, not in the system settings, so it
 * loads and fails on its own; `error` is the translation key of the last failed save.
 */
export type MascotField =
  | { status: 'loading' }
  | { status: 'failed' }
  | { status: 'ready'; value: MascotSettings; error: string | null };

/**
 * The maximum of trusted devices (PAR-27). It lives in the parameters registry, not in the system
 * settings, so it loads and fails on its own; `value` is what the field shows (text until it is
 * saved) and `error` the translation key of its problem, if it has one to show.
 */
export type TrustedDevicesField =
  | { status: 'loading' }
  | { status: 'failed' }
  | { status: 'ready'; value: string; error: string | null };

/** Value of the page size select that opens the custom amount field. */
export const PAGE_SIZE_CUSTOM_OPTION = 'custom';

/**
 * The custom amount of the default page size. `custom` is the typed text while the admin uses
 * "Other..." (null otherwise) and `error` the translation key of its problem, if it has one.
 */
export interface PageSizeField {
  custom: string | null;
  error: string | null;
}

/** A change to one of the report limits. */
export interface ReportLimitChange {
  field: ReportLimitField;
  value: string;
}

/**
 * Form of the system settings (HU19): language and region, formats, and the report limits.
 * Presentational: the page owns the draft, the validation and the saving.
 */
@Component({
  selector: 'app-system-settings-form',
  standalone: true,
  imports: [
    AppDateTimePipe,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericDisclosure,
    GenericDropdown,
    GenericIcon,
    GenericIconButton,
    GenericImportButton,
    GenericInput,
    GenericSelect,
    GenericSkeleton,
    GenericSpinner,
    GenericSwitch,
    GenericTitle,
    HelpHintComponent,
    MascotSettingsFieldsComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './system-settings-form.component.html',
  styleUrl: './system-settings-form.component.css',
})
export class SystemSettingsFormComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);
  private readonly status = viewChild<ElementRef<HTMLElement>>('status');
  private readonly limitsError = viewChild<string, ElementRef<HTMLElement>>('limitsError', {
    read: ElementRef,
  });
  private readonly gitLinkError = viewChild<string, ElementRef<HTMLElement>>('gitLinkError', {
    read: ElementRef,
  });
  private readonly mascotError = viewChild<string, ElementRef<HTMLElement>>('mascotError', {
    read: ElementRef,
  });

  readonly draft = input.required<SystemSettingsDraft>();
  readonly errors = input<SystemSettingsErrors>({});
  readonly languageOptions = input.required<GenericSelectOption[]>();
  readonly timeZoneOptions = input.required<GenericSelectOption[]>();
  readonly dateTimeFormatOptions = input.required<GenericSelectOption[]>();
  readonly numberLocaleOptions = input.required<GenericSelectOption[]>();
  readonly viewModeOptions = input<GenericSelectOption[]>([]);
  readonly pageSizeOptions = input<GenericSelectOption[]>([]);
  readonly pageSize = input<PageSizeField>({ custom: null, error: null });
  /** How the drafted settings look; shown beside the form, with the actions. */
  readonly preview = input.required<SettingsPreview>();
  readonly dirty = input(false);
  readonly saving = input(false);
  /** What is pending, named by setting; empty when nothing changed. */
  readonly pendingSummary = input('');
  /** When this session last saved; empty before the first save. */
  readonly savedNote = input('');
  /** Whether this person owns the SYS sections; without it only the Git fieldset is rendered. */
  readonly showSystemSettings = input(true);
  readonly organizationGit = input<OrganizationGitField & { detail: string }>({
    loading: true,
    failed: false,
    organization: '',
    state: 'attention',
    linking: false,
    disabled: true,
    message: '',
    detail: '',
    result: '',
  });
  /** The organization Git grant: the page only offers the fieldset with its capability. */
  readonly showOrganizationGit = input(false);
  readonly organizationGitLink = output<void>();
  readonly organizationGitRetry = output<void>();
  readonly gitLink = input<GitLinkField>({ status: 'loading' });
  /** The Users switch is a platform policy: the page only offers it with its capability. */
  readonly showGitLink = input(false);
  readonly mascot = input<MascotField>({ status: 'loading' });
  /** The mascot is an organization policy: the page only offers it with its capability. */
  readonly showMascot = input(false);
  readonly showTrustedDevices = input(false);
  readonly trustedDevices = input<TrustedDevicesField>({ status: 'loading' });

  /** Clock cycle of the chosen date-time pattern; `none` when it shows only the date. */
  readonly timeCycle = computed(() => extractTimeCycle(this.draft().dateTimeFormat));

  /** The cycle selector only applies to a pattern that shows the time. */
  readonly timeCycleDisabled = computed(() => this.saving() || this.timeCycle() === 'none');

  /**
   * Options to select 24-hour vs 12-hour clock format. A date-only pattern adds the `none`
   * option, so the disabled selector says why there is no cycle to pick.
   */
  readonly timeCycleOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const options: GenericSelectOption[] = [
      {
        value: '24h',
        label: this.i18n.t('admin.settings.fields.timeCycle.format24'),
      },
      {
        value: '12h',
        label: this.i18n.t('admin.settings.fields.timeCycle.format12'),
      },
    ];
    if (this.timeCycle() === 'none') {
      options.push({ value: 'none', label: this.i18n.t('admin.settings.fields.timeCycle.none') });
    }
    return options;
  });

  /** Options for the default chart type selector (SYS-09). */
  readonly chartTypeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return SUPPORTED_CHART_TYPES.map(chartType => ({
      value: chartType,
      label: this.i18n.t(CHART_TYPE_OPTION_KEYS[chartType]),
    }));
  });

  /** Name the platform shows today (organization name); the preview never invents one. */
  readonly currentBrandName = input('');
  /** Logo the platform shows today when no system logo is drafted; null when it has none. */
  readonly currentLogoUrl = input<string | null>(null);

  /** Favicon of the browser tab while no custom one is drafted: the institutional asset. */
  protected readonly defaultFavicon = DEFAULT_FAVICON_SVG;

  private readonly platformBrandName = this.i18n.translate(
    'organization.platform.navigation.brand',
  );
  protected readonly brandName = computed(
    () => this.currentBrandName().trim() || this.platformBrandName(),
  );

  private readonly logoPicker = viewChild<ElementRef<HTMLElement>>('logoPicker');
  private readonly faviconPicker = viewChild<ElementRef<HTMLElement>>('faviconPicker');

  private readonly uploadLogoLabel = this.i18n.translate(
    'admin.settings.fields.organizationLogo.upload',
  );
  private readonly changeLogoLabel = this.i18n.translate(
    'admin.settings.fields.organizationLogo.change',
  );
  private readonly removeLogoLabel = this.i18n.translate(
    'admin.settings.fields.organizationLogo.remove',
  );
  private readonly uploadFaviconLabel = this.i18n.translate(
    'admin.settings.fields.organizationFavicon.upload',
  );
  private readonly changeFaviconLabel = this.i18n.translate(
    'admin.settings.fields.organizationFavicon.change',
  );
  private readonly removeFaviconLabel = this.i18n.translate(
    'admin.settings.fields.organizationFavicon.remove',
  );

  /** Menu of the logo: pick a file (opens the hidden picker) or remove the drafted one. */
  protected readonly logoMenu = computed<GenericMenuItem[]>(() => [
    {
      id: 'add',
      label: this.draft().organizationLogo ? this.changeLogoLabel() : this.uploadLogoLabel(),
      disabled: this.saving(),
    },
    {
      id: 'remove',
      label: this.removeLogoLabel(),
      danger: true,
      disabled: this.saving() || !this.draft().organizationLogo,
    },
  ]);

  /** Menu of the favicon: pick a file (opens the hidden picker) or remove the drafted one. */
  protected readonly faviconMenu = computed<GenericMenuItem[]>(() => [
    {
      id: 'add',
      label: this.draft().organizationFavicon
        ? this.changeFaviconLabel()
        : this.uploadFaviconLabel(),
      disabled: this.saving(),
    },
    {
      id: 'remove',
      label: this.removeFaviconLabel(),
      danger: true,
      disabled: this.saving() || !this.draft().organizationFavicon,
    },
  ]);

  /** "Subir" opens the hidden picker inside the click, so the browser allows the file dialog. */
  protected onLogoAction(item: GenericMenuItem): void {
    if (item.id === 'remove') {
      this.removeLogo();
      return;
    }
    this.logoPicker()?.nativeElement.querySelector<HTMLInputElement>('input[type="file"]')?.click();
  }

  protected onFaviconAction(item: GenericMenuItem): void {
    if (item.id === 'remove') {
      this.removeFavicon();
      return;
    }
    this.faviconPicker()
      ?.nativeElement.querySelector<HTMLInputElement>('input[type="file"]')
      ?.click();
  }

  /** `accept` of the logo picker: SVG, PNG and WebP. */
  readonly logoAccept = ORGANIZATION_LOGO_ACCEPT;

  /** The logo field is offered only when its flag is on (SYS-07). */
  readonly logoEnabled = environment.organizationLogoEnabled;

  /**
   * Problem of the last picked logo, as a translation key. It resets when the draft's logo
   * changes, so a kept or discarded pick never leaves a stale error behind.
   */
  protected readonly logoError = linkedSignal<string, string | null>({
    source: () => this.draft().organizationLogo,
    computation: () => null,
  });

  /** `accept` of the favicon picker: SVG, PNG, WebP and ICO. */
  readonly faviconAccept = ORGANIZATION_FAVICON_ACCEPT;

  /**
   * Problem of the last picked favicon, as a translation key. It resets when the draft's favicon
   * changes, so a kept or discarded pick never leaves a stale error behind.
   */
  protected readonly faviconError = linkedSignal<string, string | null>({
    source: () => this.draft().organizationFavicon,
    computation: () => null,
  });

  /** Candidate domain typed into the add-domain input. */
  readonly newDomain = signal('');
  readonly newDomainError = signal<string | null>(null);

  readonly fieldChange = output<SettingFieldChange>();
  readonly gitLinkChange = output<boolean>();
  readonly gitLinkRetry = output<void>();
  readonly mascotChange = output<MascotSettings>();
  readonly mascotRetry = output<void>();
  readonly trustedDevicesChange = output<string>();
  /** The field lost focus: the page starts showing its problem from then on. */
  readonly trustedDevicesBlur = output<void>();
  readonly trustedDevicesRetry = output<void>();
  /** Text typed in the custom page size field; the page validates it. */
  readonly pageSizeCustomChange = output<string>();
  readonly limitChange = output<ReportLimitChange>();
  /** A limit lost focus: the page starts showing its problem from then on. */
  readonly limitBlur = output<ReportLimitField>();
  readonly domainsChange = output<string[]>();
  readonly domainBlur = output<void>();
  readonly save = output<void>();
  readonly discard = output<void>();

  protected readonly maxDays = MAX_PERIOD_DAYS;
  protected readonly maxTrustedDevices = MAX_TRUSTED_DEVICES;
  /** Help of the concepts of this screen (language, time zone, report period). */
  readonly help = input(SYSTEM_SETTINGS_HELP_TOPICS);

  /*
   * Open state of each collapsible group. Organization, the first one, starts open and the rest
   * closed (overlays-and-disclosure skill, section 2). A group opens by itself when one of its
   * fields shows a problem, so a rejected save never leaves its error out of sight.
   */
  protected readonly organizationOpen = this.openOnProblem(true, () => {
    const errors = this.errors();
    return anyProblem(
      errors.organizationLogo,
      errors.organizationFavicon,
      errors.institutionalDomains,
      this.logoError(),
      this.faviconError(),
      this.newDomainError(),
    );
  });
  /*
   * The GitHub installation also opens while its "Link" action is pending, which the skill forbids
   * hiding, and while it has a warning, a failure or the result of a link to tell.
   */
  protected readonly organizationGitOpen = this.openOnProblem(false, () => {
    const git = this.organizationGit();
    if (git.loading) return false;
    return (
      git.failed ||
      !git.organization ||
      git.state !== 'linked' ||
      anyProblem(git.detail, git.message, git.result)
    );
  });
  protected readonly gitLinkOpen = this.openOnProblem(false, () => {
    const field = this.gitLink();
    return field.status === 'failed' || (field.status === 'ready' && field.error !== null);
  });
  protected readonly mascotOpen = this.openOnProblem(false, () => {
    const field = this.mascot();
    return field.status === 'failed' || (field.status === 'ready' && field.error !== null);
  });
  protected readonly trustedDevicesOpen = this.openOnProblem(false, () => {
    const field = this.trustedDevices();
    return field.status === 'failed' || (field.status === 'ready' && field.error !== null);
  });
  protected readonly regionOpen = this.openOnProblem(false, () =>
    anyProblem(this.errors().language, this.errors().timeZone),
  );
  protected readonly viewModeOpen = this.openOnProblem(
    false,
    () => this.pageSize().error !== null || Boolean(this.errors().defaultChartType),
  );
  protected readonly maxPageSize = MAX_PAGE_SIZE;

  /** The select shows "Other..." while the admin types a custom amount. */
  protected readonly pageSizeSelectValue = computed(() => {
    const field = this.pageSize();
    return field.custom === null ? String(this.draft().pageSize) : PAGE_SIZE_CUSTOM_OPTION;
  });

  protected onPageSizeSelectChange(value: string): void {
    if (value === PAGE_SIZE_CUSTOM_OPTION) {
      this.pageSizeCustomChange.emit(String(this.draft().pageSize));
    } else {
      this.fieldChange.emit({ field: 'pageSize', value });
    }
  }
  protected readonly formatsOpen = this.openOnProblem(false, () =>
    anyProblem(this.errors().dateTimeFormat, this.errors().numberLocale),
  );
  protected readonly reportsOpen = this.openOnProblem(false, () => {
    const errors = this.errors();
    return anyProblem(errors.minDays, errors.defaultDays, errors.maxDays, errors.reportLimits);
  });
  protected readonly visualizationOpen = this.openOnProblem(false, () =>
    anyProblem(this.errors().defaultChartType),
  );

  /**
   * What each group holds while it is closed: the drafted values, joined with a middle dot as in the
   * course settings, so nobody has to open a group to check it. A value that cannot be shown yet
   * (still loading, or invalid) falls back to the group's description.
   */
  protected readonly summaries = computed(() => {
    this.i18n.lang();
    const preview = this.preview();
    const describe = (group: string, parts: (string | null)[]): string =>
      parts.filter(Boolean).join(' · ') ||
      this.i18n.t(`admin.settings.groups.descriptions.${group}`);
    const domains = this.draft().institutionalDomains;
    const trustedDevices = preview.trustedDevices;
    const git = this.organizationGit();
    const gitLinkRequired = preview.gitLinkRequired;
    return {
      organization: describe('organization', [
        domains.length > 0
          ? domains.join(', ')
          : this.i18n.t('admin.settings.fields.institutionalDomain.unrestricted'),
      ]),
      organizationGit: describe(
        'organizationGit',
        git.loading || git.failed
          ? []
          : git.organization
            ? [git.organization, this.i18n.t(`admin.settings.organizationGit.states.${git.state}`)]
            : [this.i18n.t('admin.settings.preview.organizationGitUnlinked')],
      ),
      gitLink: describe('gitLink', [
        gitLinkRequired === null
          ? null
          : this.i18n.t(
              gitLinkRequired
                ? 'admin.settings.preview.gitLinkRequired'
                : 'admin.settings.preview.gitLinkOptional',
            ),
      ]),
      mascot: describe('mascot', this.mascotSummary(preview.mascot)),
      trustedDevices: describe('trustedDevices', [
        trustedDevices === null
          ? null
          : trustedDevices === 0
            ? this.i18n.t('admin.settings.preview.trustedDevicesOff')
            : this.i18n.t('admin.settings.preview.trustedDevicesValue', { count: trustedDevices }),
      ]),
      region: describe('region', [preview.language, preview.timeZone]),
      viewMode: describe('viewMode', [preview.viewMode, preview.pageSize]),
      formats: describe('formats', [preview.date, preview.number]),
      reports: describe('reports', [
        preview.period ? this.i18n.t('admin.settings.preview.periodValue', preview.period) : null,
      ]),
      visualization: describe('visualization', [preview.defaultChartType]),
    };
  });

  /** What the closed mascot group says: the mascot and where it shows. */
  private mascotSummary(mascot: MascotSettings | null): string[] {
    if (mascot === null) return [];
    if (mascot.mascot === 'NONE') return [this.i18n.t('mascot.settings.summary.off')];
    const option = MASCOT_OPTIONS.find(item => item.kind === mascot.mascot);
    const places = [
      mascot.onSignIn ? this.i18n.t('mascot.settings.summary.onSignIn') : null,
      mascot.forStudents ? this.i18n.t('mascot.settings.summary.forStudents') : null,
      mascot.forStaff ? this.i18n.t('mascot.settings.summary.forStaff') : null,
    ].filter(place => place !== null);
    return [
      option ? mascotLabel(this.i18n, option) : mascot.mascot,
      places.length > 0 ? places.join(', ') : this.i18n.t('mascot.settings.summary.noPlaces'),
    ];
  }

  /** Open state that the admin toggles and that turns open whenever `problem` starts. */
  private openOnProblem(initial: boolean, problem: () => boolean): WritableSignal<boolean> {
    return linkedSignal<boolean, boolean>({
      source: problem,
      computation: (hasProblem, previous) => hasProblem || (previous?.value ?? initial),
    });
  }

  protected onTimeCycleChange(newCycle: string): void {
    if (!isSelectableTimeCycle(newCycle)) return;
    const pattern = this.draft().dateTimeFormat;
    const updated = applyTimeCycle(pattern, newCycle);
    if (updated !== pattern) {
      this.fieldChange.emit({ field: 'dateTimeFormat', value: updated });
    }
  }

  /** Pick whose read is the latest: an older read that finishes later is dropped. */
  private logoPick = 0;

  protected onLogoSelected(files: File[]): void {
    const file = files[0];
    if (!file) return;
    const pick = ++this.logoPick;
    const type = organizationLogoType(file);
    const error = validateOrganizationLogoFile(file);
    if (error || !type) {
      this.logoError.set(error ?? 'admin.settings.errors.logoFormat');
      return;
    }
    this.logoError.set(null);
    // A discard while the file is read changes the draft's logo: the read no longer applies.
    const logoAtPick = this.draft().organizationLogo;
    void readOrganizationLogo(file, type)
      .then(dataUrl => {
        if (pick === this.logoPick && this.draft().organizationLogo === logoAtPick) {
          this.fieldChange.emit({ field: 'organizationLogo', value: dataUrl });
        }
      })
      .catch(() => {
        if (pick === this.logoPick) this.logoError.set('admin.settings.errors.logoReadFailed');
      });
  }

  protected removeLogo(): void {
    // A read still in flight must not bring the removed logo back.
    this.logoPick++;
    this.fieldChange.emit({ field: 'organizationLogo', value: '' });
  }

  /** Pick whose read is the latest: an older read that finishes later is dropped. */
  private faviconPick = 0;

  protected onFaviconSelected(files: File[]): void {
    const file = files[0];
    if (!file) return;
    const pick = ++this.faviconPick;
    const type = organizationFaviconType(file);
    const error = validateOrganizationFaviconFile(file);
    if (error || !type) {
      this.faviconError.set(error ?? 'admin.settings.errors.faviconFormat');
      return;
    }
    this.faviconError.set(null);
    const faviconAtPick = this.draft().organizationFavicon;
    void readOrganizationFavicon(file, type)
      .then(dataUrl => {
        if (pick === this.faviconPick && this.draft().organizationFavicon === faviconAtPick) {
          this.fieldChange.emit({ field: 'organizationFavicon', value: dataUrl });
        }
      })
      .catch(() => {
        if (pick === this.faviconPick) {
          this.faviconError.set('admin.settings.errors.faviconReadFailed');
        }
      });
  }

  protected removeFavicon(): void {
    this.faviconPick++;
    this.fieldChange.emit({ field: 'organizationFavicon', value: '' });
  }

  protected onNewDomainInput(value: string): void {
    this.newDomain.set(value);
    if (this.newDomainError()) {
      this.newDomainError.set(null);
    }
  }

  protected addDomain(): void {
    const raw = this.newDomain().trim();
    if (!raw) return;

    const parsed = parseDomainInputs(raw);
    if (parsed.length === 0) return;

    const current = [...this.draft().institutionalDomains];
    for (const item of parsed) {
      const err = validateNewDomainInput(item, current);
      if (err) {
        this.newDomainError.set(err);
        return;
      }
      current.push(item);
    }

    this.domainsChange.emit(current);
    this.newDomain.set('');
    this.newDomainError.set(null);
  }

  protected removeDomain(domainToRemove: string): void {
    const updated = this.draft().institutionalDomains.filter(
      d => normalizeDomainString(d) !== normalizeDomainString(domainToRemove),
    );
    this.domainsChange.emit(updated);
  }

  /**
   * If the user typed a valid domain in the add-input but didn't click "Agregar" before saving,
   * commits it. If candidate was invalid or duplicate, leaves it without blocking saving valid domains.
   */
  commitPendingDomainInput(): void {
    const raw = this.newDomain().trim();
    if (!raw) return;

    const parsed = parseDomainInputs(raw);
    if (parsed.length === 0) return;

    const current = [...this.draft().institutionalDomains];
    let allValid = true;
    for (const item of parsed) {
      const err = validateNewDomainInput(item, current);
      if (err) {
        allValid = false;
        break;
      }
      current.push(item);
    }

    if (allValid) {
      this.domainsChange.emit(current);
      this.newDomain.set('');
      this.newDomainError.set(null);
    }
  }

  protected onSubmit(event: Event): void {
    event.preventDefault();
    this.commitPendingDomainInput();
    if (!this.saving()) {
      this.save.emit();
    }
  }

  /**
   * Moves focus to the first control marked invalid, once the errors are on screen. A period or a
   * switch the backend rejected marks no single field, so focus then goes to its message.
   */
  focusFirstInvalid(): void {
    afterNextRender(
      () => {
        const invalid = this.host.nativeElement.querySelector<HTMLElement>('[aria-invalid="true"]');
        (
          invalid ??
          this.limitsError()?.nativeElement ??
          this.gitLinkError()?.nativeElement ??
          this.mascotError()?.nativeElement
        )?.focus();
      },
      { injector: this.injector },
    );
  }

  /** Moves focus back to the save button, e.g. when the admin steps back from a confirmation. */
  focusSave(): void {
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('button[type="submit"]')?.focus(),
      { injector: this.injector },
    );
  }

  /** Moves focus to the status line, so the result of a save is read where the admin is. */
  focusStatus(): void {
    afterNextRender(() => this.status()?.nativeElement.focus(), { injector: this.injector });
  }
}

/** Whether any of the messages of a group is set: an empty message is no problem. */
function anyProblem(...messages: (string | null | undefined)[]): boolean {
  return messages.some(Boolean);
}
