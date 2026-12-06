import '@angular/compiler';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  ActivatedRoute,
  ParamMap,
  Router,
  convertToParamMap,
  provideRouter,
} from '@angular/router';
import { By } from '@angular/platform-browser';
import { Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi, type MockInstance } from 'vitest';

import {
  MAX_ORGANIZATION_LOGO_BYTES,
  SystemSettingKey,
  SystemSettingValueMap,
  SystemSettingsService,
  TypedSystemSetting,
} from '../../../../../../core/config/system-settings';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../../../../../../core/config/system-settings/system-settings.testing';
import { I18nPort } from '../../../../../../core/i18n';
import {
  englishI18n,
  portugueseI18n,
  provideSpanishI18n,
  spanishI18n,
} from '../../../../../../core/i18n/i18n-testing';
import { OrganizationContextService } from '../../../../../../core/organization/organization-context.service';
import { OrganizationScopedStorageService } from '../../../../../../core/organization/organization-scoped-storage.service';
import type { MascotSettings } from '../../../../../../core/mascot/mascot.models';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import { ApiError, ProblemDetails } from '../../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../../core/services/toast.service';
import {
  MicroserviceCapabilitiesResponse,
  ParameterCapability,
  ParameterDefinitionRequest,
} from '../../../01-parameters-catalog/data-access/parameter-definition-creation.models';
import { ParametersService } from '../../../01-parameters-catalog/data-access/parameters.service';
import { ParameterCreateDrawerComponent } from '../../../01-parameters-catalog/ui/parameter-create-drawer/parameter-create-drawer.component';

import {
  GitLinkSettings,
  GitLinkSettingsService,
} from '../../data-access/git-link-settings.service';
import { MascotSettingsService } from '../../data-access/mascot-settings.service';
import {
  OrganizationGitIntegration,
  OrganizationGitIntegrationService,
} from '../../data-access/organization-git-integration.service';
import {
  TrustedDevicesSetting,
  TrustedDevicesSettingsService,
} from '../../data-access/trusted-devices-settings.service';
import { SystemSettingsPageComponent, saveErrorKey } from './system-settings-page.component';
import {
  DEFAULT_VIEW_MODE_STORAGE_KEY,
  persistDefaultViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';
import { DEFAULT_PAGE_SIZE_STORAGE_KEY } from '../../../../../../core/pagination';

/** A collapsible group by its key. */
const groupKey = (group: HTMLElement): string | null => group.dataset['settingsGroup'] ?? null;

/** Accessible name of a group: the text of its heading, which `aria-labelledby` points to. */
const groupName = (group: HTMLElement): string | undefined =>
  group.querySelector(`[id="${group.getAttribute('aria-labelledby')}"]`)?.textContent?.trim();

describe('SystemSettingsPageComponent', () => {
  let fixture: ComponentFixture<SystemSettingsPageComponent>;
  let settings: SystemSettingsStub;
  let toast: {
    success: ReturnType<typeof vi.fn>;
    warning: ReturnType<typeof vi.fn>;
    error: ReturnType<typeof vi.fn>;
  };
  let parametersService: {
    createParameter: ReturnType<typeof vi.fn>;
    capabilitiesResource: ReturnType<typeof vi.fn>;
  };
  /** The capabilities lookup the page reads, driven by the specs of the creation drawer. */
  let capabilitiesStub: {
    value: ReturnType<typeof signal<MicroserviceCapabilitiesResponse | undefined>>;
    isLoading: ReturnType<typeof signal<boolean>>;
    status: ReturnType<typeof signal<string>>;
    error: ReturnType<typeof signal<unknown>>;
    reload: ReturnType<typeof vi.fn>;
  };
  let element: HTMLElement;

  /** The Users switch only loads for a platform session with the capability. */
  let gitLinkEnabled: ReturnType<typeof signal<boolean>>;
  let trustedDevicesEnabled: ReturnType<typeof signal<boolean>>;
  /** The stored repository linking setting; `undefined` stands for a failed load. */
  let gitLinkStored: ReturnType<typeof signal<GitLinkSettings | undefined>>;
  let gitLinkReload: ReturnType<typeof vi.fn>;
  let gitLinkUpdate: ReturnType<typeof vi.fn>;
  let mascotEnabled: ReturnType<typeof signal<boolean>>;
  let mascotStored: ReturnType<typeof signal<MascotSettings | undefined>>;
  let mascotReload: ReturnType<typeof vi.fn>;
  let mascotUpdate: ReturnType<typeof vi.fn>;
  let patchClaims: ReturnType<typeof vi.fn>;
  let refreshContext: ReturnType<typeof vi.fn>;

  /** The stored maximum of trusted devices (PAR-27); `undefined` stands for a failed load. */
  let trustedStored: ReturnType<typeof signal<TrustedDevicesSetting | undefined>>;
  let trustedReload: ReturnType<typeof vi.fn>;
  let trustedUpdate: ReturnType<typeof vi.fn>;

  /** Which settings sections the session may use. */
  let canManageSystemSettings: ReturnType<typeof signal<boolean>>;
  let canManageOrganizationGit: ReturnType<typeof signal<boolean>>;
  let canManageParameters: ReturnType<typeof signal<boolean>>;
  let canExportOrganizationSummary: ReturnType<typeof signal<boolean>>;
  let organizationScope: ReturnType<typeof signal<string>>;

  /** The organization Git installation and its flow. */
  const ORG_A = '00000000-0000-4000-8000-000000000001';
  const ORG_B = '00000000-0000-4000-8000-000000000002';
  let organizationGitStored: ReturnType<typeof signal<OrganizationGitIntegration | undefined>>;
  let organizationGitError: ReturnType<typeof signal<unknown>>;
  let organizationGitLoading: ReturnType<typeof signal<boolean>>;
  let organizationGitReload: ReturnType<typeof vi.fn>;
  let organizationGitStart: ReturnType<typeof vi.fn>;
  let organizationSlug: ReturnType<typeof signal<string | null>>;
  let sessionOrganizationId: ReturnType<typeof signal<string | null>>;
  let queryParams: Subject<ParamMap>;

  const organizationGit: OrganizationGitIntegration = {
    provider: 'GITHUB',
    organization: 'org-login',
    organizationId: ORG_A,
    apiBaseUrl: 'https://api.github.com',
    installationId: 123,
    enabled: true,
    status: 'ACTIVE',
    updatedAt: '2026-10-24T12:00:00Z',
  };

  beforeEach(() => {
    gitLinkEnabled = signal(false);
    trustedDevicesEnabled = signal(true);
    gitLinkStored = signal<GitLinkSettings | undefined>({
      gitLinkRequired: true,
      updatedAt: '2026-10-19T10:00:00Z',
      updatedBy: '0b6f5c2e-7d1a-4c3b-9e8f-1a2b3c4d5e6f',
      updatedByName: 'Ada Lovelace',
    });
    gitLinkReload = vi.fn();
    gitLinkUpdate = vi.fn((gitLinkRequired: boolean) =>
      of({
        gitLinkRequired,
        updatedAt: '2026-10-19T12:00:00Z',
        updatedBy: '5d9e8f7a-6b5c-4d3e-8f2a-9b8c7d6e5f4a',
        updatedByName: 'Grace Hopper',
      }),
    );
    mascotEnabled = signal(false);
    mascotStored = signal<MascotSettings | undefined>({
      mascot: 'NONE',
      onSignIn: false,
      forStudents: false,
      forStaff: false,
    });
    mascotReload = vi.fn();
    mascotUpdate = vi.fn((settings: MascotSettings) => of(settings));
    patchClaims = vi.fn();
    refreshContext = vi.fn();
    trustedStored = signal<TrustedDevicesSetting | undefined>({ devices: 5 });
    trustedReload = vi.fn();
    trustedUpdate = vi.fn((devices: number) => of({ devices }));
    canManageSystemSettings = signal(true);
    canManageOrganizationGit = signal(true);
    canManageParameters = signal(true);
    canExportOrganizationSummary = signal(false);
    organizationScope = signal('tpi:o:org-a:u:ana:');
    organizationGitStored = signal<OrganizationGitIntegration | undefined>(organizationGit);
    organizationGitError = signal<unknown>(null);
    organizationGitLoading = signal(false);
    organizationGitReload = vi.fn();
    organizationGitStart = vi.fn().mockReturnValue(
      of({
        authorizationUrl: 'https://github.com/apps/example/installations/new',
        expiresAt: '',
      }),
    );
    organizationSlug = signal<string | null>('org-a');
    sessionOrganizationId = signal<string | null>(ORG_A);
    queryParams = new Subject<ParamMap>();
    persistDefaultViewMode('cards');
    // A size saved by an earlier test would leak into the next one through localStorage.
    localStorage.removeItem(DEFAULT_PAGE_SIZE_STORAGE_KEY);
    // The platform has no default institution; these specs start from an organization with one.
    settings = createSystemSettingsStub({ institutionalDomains: ['institucion.edu'] });
    toast = { success: vi.fn(), warning: vi.fn(), error: vi.fn() };
    capabilitiesStub = {
      value: signal<MicroserviceCapabilitiesResponse | undefined>(undefined),
      isLoading: signal(false),
      status: signal('idle'),
      error: signal<unknown>(undefined),
      reload: vi.fn(),
    };
    parametersService = {
      createParameter: vi.fn().mockReturnValue(of({ param_key: 'test.param' })),
      capabilitiesResource: vi.fn().mockReturnValue(capabilitiesStub),
    };
    TestBed.configureTestingModule({
      imports: [SystemSettingsPageComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: settings },
        { provide: ToastService, useValue: toast },
        { provide: ParametersService, useValue: parametersService },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean => {
              if (capability === 'manageOrganizationGitLinkSettings') return gitLinkEnabled();
              if (capability === 'manageOrganizationMascotSettings') return mascotEnabled();
              if (capability === 'manageOrganizationTrustedDevices') return trustedDevicesEnabled();
              if (capability === 'manageParameters') return canManageParameters();
              if (capability === 'manageSystemSettings') return canManageSystemSettings();
              if (capability === 'manageOrganizationGit') return canManageOrganizationGit();
              if (capability === 'exportOrganizationSummary') return canExportOrganizationSummary();
              return true;
            },
          },
        },
        {
          provide: OrganizationGitIntegrationService,
          useValue: {
            integrationResource: (): unknown => ({
              hasValue: (): boolean =>
                organizationGitError() === null && organizationGitStored() !== undefined,
              value: organizationGitStored,
              error: organizationGitError,
              isLoading: organizationGitLoading,
              reload: organizationGitReload,
            }),
            startInstallation: organizationGitStart,
          },
        },
        {
          provide: OrganizationContextService,
          useValue: {
            slug: (): string | null => organizationSlug(),
            organization: (): null => null,
            refresh: refreshContext,
          },
        },
        {
          provide: OrganizationScopedStorageService,
          useValue: { scope: organizationScope.asReadonly() },
        },
        {
          provide: TokenStoreService,
          useValue: {
            organizationId: (): string | null => sessionOrganizationId(),
            patchClaims,
          },
        },
        {
          provide: ActivatedRoute,
          useValue: { queryParamMap: queryParams.asObservable() },
        },
        {
          provide: GitLinkSettingsService,
          useValue: {
            // Like a real httpResource: value() throws once the load failed.
            settingsResource: (enabled: () => boolean): unknown => ({
              value: (): GitLinkSettings => {
                const stored = gitLinkStored();
                if (!enabled() || stored === undefined) {
                  throw new Error('Resource is in an error state');
                }
                return stored;
              },
              hasValue: (): boolean => enabled() && gitLinkStored() !== undefined,
              isLoading: (): boolean => false,
              set: (value: GitLinkSettings): void => gitLinkStored.set(value),
              reload: gitLinkReload,
            }),
            update: gitLinkUpdate,
          },
        },
        {
          provide: MascotSettingsService,
          useValue: {
            // Like a real httpResource: value() throws once the load failed.
            settingsResource: (enabled: () => boolean): unknown => ({
              value: (): MascotSettings => {
                const stored = mascotStored();
                if (!enabled() || stored === undefined) {
                  throw new Error('Resource is in an error state');
                }
                return stored;
              },
              hasValue: (): boolean => enabled() && mascotStored() !== undefined,
              isLoading: (): boolean => false,
              set: (value: MascotSettings): void => mascotStored.set(value),
              reload: mascotReload,
            }),
            update: mascotUpdate,
          },
        },
        {
          provide: TrustedDevicesSettingsService,
          useValue: {
            // Like a real httpResource: value() throws once the load failed.
            settingResource: (): unknown => ({
              value: (): TrustedDevicesSetting => {
                const stored = trustedStored();
                if (stored === undefined) throw new Error('Resource is in an error state');
                return stored;
              },
              hasValue: (): boolean => trustedStored() !== undefined,
              isLoading: (): boolean => false,
              set: (value: TrustedDevicesSetting): void => trustedStored.set(value),
              reload: trustedReload,
            }),
            update: trustedUpdate,
          },
        },
      ],
    });
    fixture = TestBed.createComponent(SystemSettingsPageComponent);
    element = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  afterEach(() => {
    // The default view and page size are global preferences of the browser: left in the
    // localStorage the whole test process shares, they change what every later spec starts on.
    localStorage.removeItem(DEFAULT_VIEW_MODE_STORAGE_KEY);
    localStorage.removeItem(DEFAULT_PAGE_SIZE_STORAGE_KEY);
  });

  it('shows the current brand name and the default favicon in empty previews', () => {
    expect(
      Array.from(element.querySelectorAll<HTMLElement>('.logo-placeholder')).map(placeholder =>
        placeholder.textContent?.trim(),
      ),
    ).toEqual(['Plataforma']);
    expect(element.querySelector('.preview-brand-name')?.textContent?.trim()).toBe('Plataforma');
    expect(element.querySelector('.favicon-default')?.getAttribute('src')).toContain('favicon.svg');
    expect(element.querySelector('.preview-favicon img')?.getAttribute('src')).toContain(
      'favicon.svg',
    );
  });

  it('keeps the first groups beside the preview and formats and reports below them', () => {
    const ids = (selector: string): (string | null)[] =>
      Array.from(element.querySelectorAll<HTMLElement>(selector)).map(groupKey);
    // Repository linking is platform-only: without that capability the group is not rendered.
    expect(ids('.groups:not(.groups-wide) > fieldset')).toEqual([
      'organization',
      'organizationGit',
      'trustedDevices',
      'region',
    ]);
    expect(ids('.groups-wide > fieldset')).toEqual(['formats', 'reports', 'viewMode']);
    expect(element.querySelector('.summary .preview-brand-name')?.textContent).toContain(
      'Plataforma',
    );
    expect(
      Array.from(element.querySelectorAll('.group-description')).every(p => p.textContent?.trim()),
    ).toBe(true);
  });

  it('puts the actions after every field in the DOM, so the keyboard reaches Save last', () => {
    const follows = (anchor: Element, other: Element): boolean =>
      Boolean(anchor.compareDocumentPosition(other) & Node.DOCUMENT_POSITION_FOLLOWING);
    const summary = element.querySelector('.summary')!;
    const actions = element.querySelector('.summary .actions')!;

    expect(follows(element.querySelector('.groups:not(.groups-wide)')!, summary)).toBe(true);
    expect(follows(element.querySelector('.groups-wide')!, summary)).toBe(true);
    // The sticky preview needs its own stretched block: a grid area alone does not bound it.
    expect(summary.parentElement?.classList.contains('summary-column')).toBe(true);

    const fieldsAfterActions = Array.from(
      element.querySelectorAll<HTMLElement>('input, select, textarea, button'),
    ).filter(control => follows(actions, control) && !summary.contains(control));
    expect(fieldsAfterActions).toEqual([]);
  });

  const selects = (): HTMLSelectElement[] => Array.from(element.querySelectorAll('select'));
  /**
   * Text and number controls; the logo picker's hidden file input and the read-only GitHub
   * organization are not part of the editable SYS fields.
   */
  const inputs = (): HTMLInputElement[] =>
    Array.from(element.querySelectorAll('input')).filter(
      input => input.type !== 'file' && input.getAttribute('role') !== 'switch' && !input.disabled,
    );
  const gitLinkSwitch = (): HTMLInputElement =>
    element.querySelector<HTMLInputElement>('input[role="switch"]')!;
  const organizationGitGroup = (): HTMLElement =>
    element.querySelector<HTMLElement>('fieldset[data-settings-group="organizationGit"]')!;
  const organizationGitButton = (): HTMLButtonElement =>
    organizationGitGroup().querySelector<HTMLButtonElement>('.organization-git-action button')!;
  const toggleGitLink = (): void => {
    gitLinkSwitch().click();
    fixture.detectChanges();
  };
  // Number inputs in page order: the domain, the trusted devices maximum, then the three limits.
  const domainInput = (): HTMLInputElement => inputs()[0];
  const trustedDevicesInput = (): HTMLInputElement =>
    element.querySelector<HTMLInputElement>(
      'fieldset[data-settings-group="trustedDevices"] input',
    )!;
  const limitInputs = (): HTMLInputElement[] => inputs().slice(2);
  const logoInput = (): HTMLInputElement =>
    element.querySelector<HTMLInputElement>('generic-import-button input[type="file"]')!;
  /** Opens the nth dropdown of the identity fields (0 = logo, 1 = favicon) and returns an item. */
  const menuItem = (dropdown: number, label: string): HTMLButtonElement => {
    const triggers = Array.from(
      element.querySelectorAll<HTMLButtonElement>('.logo-actions generic-dropdown button'),
    );
    triggers[dropdown].click();
    fixture.detectChanges();
    return Array.from(document.querySelectorAll<HTMLButtonElement>('[role="menuitem"]')).find(
      item => item.textContent?.includes(label),
    )!;
  };
  const pickLogo = async (file: File): Promise<void> => {
    const input = logoInput();
    Object.defineProperty(input, 'files', { value: [file], configurable: true });
    input.dispatchEvent(new Event('change'));
    await settle();
  };
  const domainBadges = (): HTMLElement[] =>
    Array.from(element.querySelectorAll('.domain-badge-item'));
  const button = (text: string): HTMLButtonElement =>
    Array.from(element.querySelectorAll('button')).find(b => b.textContent?.includes(text))!;
  const dialog = (): HTMLElement | null => element.querySelector('[role="alertdialog"]');
  /** The question asked before a change reaches every user (the kit's confirmation dialog). */
  const confirmation = (): HTMLElement | null =>
    element.querySelector('generic-confirm-modal.save-confirmation [role="alertdialog"]');
  /** Presses «Descartar cambios» and confirms it in the question that asks first. */
  const discardChanges = (): void => {
    button('Descartar cambios').click();
    fixture.detectChanges();
    Array.from(
      element.querySelectorAll<HTMLButtonElement>(
        'generic-confirm-modal.discard-confirmation button',
      ),
    )
      .find(b => b.textContent?.includes('Descartar cambios'))!
      .click();
    fixture.detectChanges();
  };

  const choose = (select: HTMLSelectElement, value: string): void => {
    select.value = value;
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  };
  const type = (input: HTMLInputElement, value: string): void => {
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };
  const leave = (input: HTMLInputElement): void => {
    input.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    fixture.detectChanges();
  };
  const settle = async (): Promise<void> => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };
  const submit = async (): Promise<void> => {
    element.querySelector('form')!.dispatchEvent(new Event('submit'));
    await settle();
  };

  it('shows a placeholder while the settings load', () => {
    settings.isLoaded.set(false);
    settings.isLoading.set(true);
    fixture.detectChanges();

    expect(element.querySelector('form')).toBeNull();
    expect(element.querySelector('[aria-busy="true"]')).not.toBeNull();
  });

  it('offers to retry when the settings could not be loaded', () => {
    const reload = vi.spyOn(settings, 'reload');
    settings.isLoaded.set(false);
    settings.hasLoadError.set(true);
    fixture.detectChanges();

    expect(element.textContent).toContain('No se pudo cargar la configuración');
    button('Reintentar').click();
    expect(reload).toHaveBeenCalled();
  });

  it('shows the saved settings with readable choices and nothing to save', () => {
    expect(selects().map(select => select.value)).toEqual([
      'es',
      'America/Argentina/Cordoba',
      'dd/MM/yyyy HH:mm',
      '24h',
      'es-AR',
      'cards',
      '10',
      'donut',
    ]);
    expect(domainBadges().map(b => b.textContent?.trim())).toContain('institucion.edu');
    expect(domainInput().placeholder).toBe('ej. frc.utn.edu.ar, gmail.com');
    expect(limitInputs().map(input => input.value)).toEqual(['7', '30', '180']);
    expect(selects()[1].selectedOptions[0].textContent).toContain(
      'GMT-03:00 · Córdoba (Argentina)',
    );
    expect(selects()[2].selectedOptions[0].textContent).toContain('25/10/2026 14:45');
    expect(selects()[4].selectedOptions[0].textContent).toContain(
      'Español (Argentina) · 1.234.567,89',
    );
    expect(element.textContent).toContain('No hay cambios sin guardar.');
    expect(button('Guardar cambios').disabled).toBe(true);
  });

  it('names what is pending as soon as a setting changes', () => {
    choose(selects()[2], 'yyyy-MM-dd HH:mm');
    type(limitInputs()[1], '45');

    expect(element.textContent).toContain(
      'Sin guardar: Formato de fecha y hora y Período de los reportes.',
    );
    expect(button('Guardar cambios').disabled).toBe(false);
  });

  describe('time cycle', () => {
    // Selects in page order: language, time zone, date format, number locale, then the cycle.
    const dateFormatSelect = (): HTMLSelectElement => selects()[2];
    const timeCycleSelect = (): HTMLSelectElement => selects()[3];

    it('starts on the 24-hour clock', () => {
      expect(timeCycleSelect().value).toBe('24h');
      expect(timeCycleSelect().disabled).toBe(false);
    });

    it('switches between 24h and 12h updating the pattern, and back to the original', () => {
      choose(timeCycleSelect(), '12h');
      expect(dateFormatSelect().value).toBe('dd/MM/yyyy hh:mm a');
      expect(element.textContent).toContain('Sin guardar: Formato de fecha y hora.');

      choose(timeCycleSelect(), '24h');
      expect(dateFormatSelect().value).toBe('dd/MM/yyyy HH:mm');
      expect(element.textContent).toContain('No hay cambios sin guardar.');
    });

    it('follows a 12-hour format picked in the format selector', () => {
      choose(dateFormatSelect(), 'yyyy-MM-dd hh:mm a');

      expect(timeCycleSelect().value).toBe('12h');
    });

    it('is off for a date-only format, which keeps its pattern', () => {
      choose(dateFormatSelect(), 'dd/MM/yyyy');

      expect(timeCycleSelect().disabled).toBe(true);
      expect(timeCycleSelect().value).toBe('none');
      expect(timeCycleSelect().selectedOptions[0].textContent).toContain('Sin hora');
      expect(dateFormatSelect().value).toBe('dd/MM/yyyy');
    });
  });

  it('saves only the changed settings, confirms it and keeps a saved note', async () => {
    const update = vi.spyOn(settings, 'update');
    choose(selects()[4], 'en-US');
    type(limitInputs()[1], '14');

    await submit();

    expect(update.mock.calls).toEqual([
      ['SYS-04', 'en-US'],
      ['SYS-05', { minDays: 7, defaultDays: 14, maxDays: 180 }],
    ]);
    expect(toast.success).toHaveBeenCalledWith(
      'Configuración guardada',
      'Los cambios ya se aplican en toda la plataforma.',
    );
    expect(element.textContent).toContain('Guardado a las');
    expect(button('Guardar cambios').disabled).toBe(true);
  });

  it('asks for confirmation before a language or time zone change reaches every user', async () => {
    const update = vi.spyOn(settings, 'update');
    choose(selects()[0], 'en');

    await submit();

    expect(update).not.toHaveBeenCalled();
    expect(confirmation()?.querySelector('h2')?.textContent?.trim()).toBe(
      '¿Aplicar el cambio a toda la plataforma?',
    );
    expect(confirmation()?.textContent).toContain('Antes: Español');
    expect(confirmation()?.textContent).toContain('Después: English');
    // A global change: the focus starts on the safe button, so Enter does not apply it.
    expect(document.activeElement).toBe(button('Seguir editando'));

    button('Aplicar a toda la plataforma').click();
    await settle();

    expect(update.mock.calls).toEqual([['SYS-01', 'en']]);
    expect(confirmation()).toBeNull();
    // The confirmation left with the focused button: focus lands on the status line, not <body>.
    expect(document.activeElement).toBe(element.querySelector('.actions-note'));
  });

  it('switches the platform language when the default language select changes', async () => {
    const i18n = TestBed.inject(I18nPort);

    choose(selects()[0], 'en');
    await settle();
    await vi.waitFor(() => expect(i18n.lang()).toBe('en'));

    choose(selects()[0], 'es');
    await settle();
    await vi.waitFor(() => expect(i18n.lang()).toBe('es'));
  });

  it('finishes rapid language changes in selection order without saving SYS-01', async () => {
    const i18n = TestBed.inject(I18nPort);
    const original = i18n.setLang.bind(i18n);
    let finishEnglish!: () => void;
    const pending = new Promise<void>(resolve => (finishEnglish = resolve));
    const change = vi.spyOn(i18n, 'setLang').mockImplementation(async language => {
      if (language === 'en') await pending;
      await original(language);
    });
    const update = vi.spyOn(settings, 'update');

    choose(selects()[0], 'en');
    await settle();
    choose(selects()[0], 'es');
    await settle();
    expect(change.mock.calls).toEqual([['en']]);

    finishEnglish();
    await settle();
    await vi.waitFor(() => expect(change.mock.calls).toEqual([['en'], ['es']]));
    await vi.waitFor(() => expect(i18n.lang()).toBe('es'));
    expect(i18n.lang()).toBe('es');
    expect(update).not.toHaveBeenCalled();
  });

  it('reports a dictionary failure and allows the next language change', async () => {
    const i18n = TestBed.inject(I18nPort);
    const change = vi.spyOn(i18n, 'setLang').mockRejectedValueOnce(new Error('dictionary offline'));
    const update = vi.spyOn(settings, 'update');

    choose(selects()[0], 'en');
    await settle();

    expect(i18n.lang()).toBe('es');
    expect(selects()[0].value).toBe('en');
    await vi.waitFor(() =>
      expect(toast.error).toHaveBeenCalledWith(
        'No se pudo cambiar el idioma de esta sesión. Elegí el idioma de nuevo para reintentar.',
      ),
    );
    expect(update).not.toHaveBeenCalled();

    choose(selects()[0], 'es');
    await settle();
    await vi.waitFor(() => expect(change.mock.calls).toEqual([['en'], ['es']]));
    expect(i18n.lang()).toBe('es');
  });

  it('keeps editing when the confirmation is cancelled, with Esc as well', async () => {
    const update = vi.spyOn(settings, 'update');
    choose(selects()[1], 'UTC');
    await submit();

    button('Seguir editando').click();
    await settle();

    expect(update).not.toHaveBeenCalled();
    expect(confirmation()).toBeNull();
    expect(selects()[1].value).toBe('UTC');
    expect(document.activeElement).toBe(button('Guardar cambios'));

    await submit();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await settle();

    expect(confirmation()).toBeNull();
  });

  it('never offers to apply the change again while a save is running', async () => {
    const pending = new Subject<TypedSystemSetting<SystemSettingKey>>();
    const update = vi.spyOn(settings, 'update').mockReturnValue(pending);
    choose(selects()[0], 'en');
    await submit();
    button('Aplicar a toda la plataforma').click();
    await settle();

    await submit();

    expect(confirmation()).toBeNull();
    expect(update).toHaveBeenCalledTimes(1);
  });

  it('drops the confirmation when the language or time zone change is undone', async () => {
    choose(selects()[0], 'en');
    await submit();

    choose(selects()[0], 'es');

    expect(confirmation()).toBeNull();
  });

  it('waits for the admin to leave a limit before pointing at its problem', () => {
    type(limitInputs()[1], '3');

    expect(limitInputs()[1].getAttribute('aria-invalid')).toBeNull();

    leave(limitInputs()[1]);

    expect(limitInputs()[1].getAttribute('aria-invalid')).toBe('true');
    expect(limitInputs()[0].getAttribute('aria-invalid')).toBeNull();
    expect(element.textContent).toContain(
      'El período por defecto no puede ser menor que el mínimo.',
    );

    type(limitInputs()[1], '30');

    expect(limitInputs()[1].getAttribute('aria-invalid')).toBeNull();
  });

  it('validates institutional domains, allows adding and removing multiple domains, and saves SYS-06', async () => {
    const update = vi.spyOn(settings, 'update');

    // Add a second domain with leading @ and comma separated
    type(domainInput(), '  @frc.utn.edu.ar, @gmail.com  ');
    button('Agregar').click();
    await settle();

    expect(domainBadges().map(b => b.textContent?.trim())).toEqual([
      'institucion.edu',
      'frc.utn.edu.ar',
      'gmail.com',
    ]);

    // Try adding duplicate domain
    type(domainInput(), 'GMAIL.COM');
    button('Agregar').click();
    await settle();
    expect(element.textContent).toContain('Ese dominio ya está en la lista.');

    // Remove the original domain
    const removeButtons = Array.from(
      element.querySelectorAll<HTMLButtonElement>('.domain-remove-btn'),
    );
    removeButtons[0].click();
    await settle();

    expect(domainBadges().map(b => b.textContent?.trim())).toEqual(['frc.utn.edu.ar', 'gmail.com']);

    await submit();
    expect(update.mock.calls).toEqual([['SYS-06', ['frc.utn.edu.ar', 'gmail.com']]]);
  });

  it('auto-commits pending valid domain typed in the input when submitting', async () => {
    const update = vi.spyOn(settings, 'update');
    type(domainInput(), '  @custom.edu.ar  ');

    await submit();
    expect(update.mock.calls).toEqual([['SYS-06', ['institucion.edu', 'custom.edu.ar']]]);
  });

  it('saves an empty list when every domain is removed: no restriction, no error', async () => {
    const update = vi.spyOn(settings, 'update');
    const removeButtons = Array.from(
      element.querySelectorAll<HTMLButtonElement>('.domain-remove-btn'),
    );
    removeButtons[0].click();
    await settle();

    expect(domainBadges()).toEqual([]);
    expect(element.textContent).toContain(
      'Sin restricción: se aceptan correos de cualquier dominio.',
    );
    expect(element.textContent).not.toContain(
      'Tenés que configurar al menos un dominio institucional.',
    );

    await submit();
    expect(update.mock.calls).toEqual([['SYS-06', []]]);
  });

  it('previews a picked logo and saves it under SYS-07', async () => {
    const update = vi.spyOn(settings, 'update');

    await pickLogo(new File(['png'], 'logo.png', { type: 'image/png' }));
    await vi.waitFor(() =>
      expect(element.querySelector('.logo-preview img')?.getAttribute('src')).toMatch(
        /^data:image\/png;base64,/,
      ),
    );
    expect(button('Guardar cambios').disabled).toBe(false);

    await submit();
    expect(update).toHaveBeenCalledTimes(1);
    expect(update.mock.calls[0][0]).toBe('SYS-07');
    expect(update.mock.calls[0][1]).toMatch(/^data:image\/png;base64,/);
  });

  it('accepts a logo the browser reports without a type, by its extension', async () => {
    await pickLogo(new File(['<svg/>'], 'logo.svg', { type: '' }));

    await vi.waitFor(() =>
      expect(element.querySelector('.logo-preview img')?.getAttribute('src')).toMatch(
        /^data:image\/svg\+xml;base64,/,
      ),
    );
    expect(element.textContent).not.toContain('El archivo debe ser SVG, PNG o WebP.');
  });

  it('rejects a logo that is not SVG, PNG or WebP, or that exceeds 512 KB', async () => {
    const update = vi.spyOn(settings, 'update');

    await pickLogo(new File(['gif'], 'logo.gif', { type: 'image/gif' }));
    expect(element.textContent).toContain('El archivo debe ser SVG, PNG o WebP.');

    const oversized = new File(['png'], 'logo.png', { type: 'image/png' });
    Object.defineProperty(oversized, 'size', { value: MAX_ORGANIZATION_LOGO_BYTES + 1 });
    await pickLogo(oversized);
    expect(element.textContent).toContain('El archivo supera el tamaño máximo de 512 KB.');
    expect(update).not.toHaveBeenCalled();
  });

  it('removes the configured logo and saves null', async () => {
    settings.settings.set({
      ...settings.settings(),
      organizationLogo: 'data:image/png;base64,iVBORw0KGgo=',
    });
    fixture.detectChanges();
    const update = vi.spyOn(settings, 'update');

    menuItem(0, 'Quitar logotipo').click();
    await settle();
    expect(element.querySelector('.logo-field:first-child .logo-preview img')).toBeNull();

    await submit();
    expect(update.mock.calls).toEqual([['SYS-07', null]]);
  });

  it('removes the configured favicon and saves null', async () => {
    settings.settings.set({
      ...settings.settings(),
      organizationFavicon: 'data:image/x-icon;base64,AAABAA==',
    });
    fixture.detectChanges();
    const update = vi.spyOn(settings, 'update');

    menuItem(1, 'Quitar favicon').click();
    await settle();

    await submit();
    expect(update.mock.calls).toEqual([['SYS-08', null]]);
  });

  it('blocks the save and marks both fields of the broken rule', async () => {
    const update = vi.spyOn(settings, 'update');
    type(limitInputs()[1], '200');

    await submit();

    expect(update).not.toHaveBeenCalled();
    expect(element.textContent).toContain(
      'El período por defecto no puede ser mayor que el máximo.',
    );
    expect(limitInputs()[1].getAttribute('aria-invalid')).toBe('true');
    expect(limitInputs()[2].getAttribute('aria-invalid')).toBe('true');
  });

  it('keeps a rejected value next to its error while applying the others', async () => {
    const applied = settings.update.bind(settings);
    settings.update = <K extends SystemSettingKey>(
      key: K,
      value: SystemSettingValueMap[K],
    ): Observable<TypedSystemSetting<K>> =>
      key === 'SYS-02'
        ? throwError(() => new HttpErrorResponse({ status: 400 }))
        : applied(key, value);
    choose(selects()[0], 'en');
    choose(selects()[1], 'UTC');

    await submit();
    button('Aplicar a toda la plataforma').click();
    await settle();

    expect(settings.settings().language).toBe('en');
    expect(selects()[1].value).toBe('UTC');
    expect(selects()[1].getAttribute('aria-invalid')).toBe('true');
    expect(element.textContent).toContain('El servidor no aceptó este valor.');
    expect(toast.warning).toHaveBeenCalled();
  });

  it('moves focus to the message of a period the server rejected, and says nothing was saved', async () => {
    settings.update = (): Observable<never> =>
      throwError(() => new HttpErrorResponse({ status: 400 }));
    type(limitInputs()[2], '200');

    await submit();

    const callout = element.querySelector<HTMLElement>('generic-callout[tone="danger"]');
    expect(callout?.textContent).toContain('El servidor no aceptó este valor.');
    expect(document.activeElement).toBe(callout);
    expect(toast.error).toHaveBeenCalledWith(
      'No se guardaron los cambios',
      'La plataforma sigue con la configuración anterior. Revisá los campos marcados e intentá de nuevo.',
    );
  });

  it('discards the changes back to the saved settings', () => {
    choose(selects()[0], 'en');
    discardChanges();

    expect(selects()[0].value).toBe('es');
    expect(button('Guardar cambios').disabled).toBe(true);
  });

  it('asks before discarding, and keeps the changes when the admin goes back', () => {
    choose(selects()[0], 'en');

    button('Descartar cambios').click();
    fixture.detectChanges();

    expect(element.textContent).toContain('¿Descartar los cambios sin guardar?');
    expect(selects()[0].value).toBe('en');

    Array.from(
      element.querySelectorAll<HTMLButtonElement>(
        'generic-confirm-modal.discard-confirmation button',
      ),
    )
      .find(b => b.textContent?.includes('Seguir editando'))!
      .click();
    fixture.detectChanges();

    expect(selects()[0].value).toBe('en');
    expect(button('Guardar cambios').disabled).toBe(false);
  });

  it('holds a navigation back while there are unsaved changes', async () => {
    const page = fixture.componentInstance;
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

    expect(page.canLeave('/admin/parameters')).toBe(true);

    choose(selects()[2], 'yyyy-MM-dd HH:mm');

    expect(page.canLeave('/admin/parameters')).toBe(false);
    fixture.detectChanges();
    expect(dialog()?.textContent).toContain('¿Salir sin guardar la configuración?');

    button('Salir sin guardar').click();
    await settle();

    expect(navigate).toHaveBeenCalledWith('/admin/parameters');
  });

  it('writes the saved time on the 24-hour clock of SYS-03, even in English', () => {
    const page = fixture.componentInstance as unknown as {
      lastSavedAt: { set: (at: Date) => void };
      savedNote: () => string;
    };
    // 17:52 UTC is 14:52 in Córdoba, the zone of the settings.
    page.lastSavedAt.set(new Date('2026-11-03T17:52:00Z'));

    settings.settings.update(saved => ({ ...saved, language: 'en' }));
    expect(page.savedNote()).toContain('14:52');
    expect(page.savedNote()).not.toMatch(/AM|PM/i);

    settings.settings.update(saved => ({ ...saved, dateTimeFormat: 'dd/MM/yyyy hh:mm a' }));
    expect(page.savedNote()).toMatch(/02:52\s?PM/i);
  });

  it('keeps unsaved edits when the saved settings reload', () => {
    choose(selects()[2], 'yyyy-MM-dd HH:mm');

    settings.settings.update(saved => ({ ...saved, numberLocale: 'en-US' }));
    fixture.detectChanges();

    expect(selects()[2].value).toBe('yyyy-MM-dd HH:mm');
  });

  it('takes what another admin saved meanwhile for the fields this admin did not edit', async () => {
    const update = vi.spyOn(settings, 'update');
    choose(selects()[2], 'yyyy-MM-dd HH:mm');

    settings.settings.update(saved => ({ ...saved, numberLocale: 'en-US', language: 'en' }));
    fixture.detectChanges();

    expect(selects()[4].value).toBe('en-US');
    expect(selects()[0].value).toBe('en');
    expect(element.textContent).toContain('Sin guardar: Formato de fecha y hora.');

    await submit();

    expect(confirmation()).toBeNull();
    expect(update.mock.calls).toEqual([['SYS-03', 'yyyy-MM-dd HH:mm']]);
  });

  it('lets the admin leave while saving, and the save still finishes and reports', async () => {
    const page = fixture.componentInstance;
    const answer = new Subject<TypedSystemSetting<'SYS-03'>>();
    settings.update = <K extends SystemSettingKey>(): Observable<TypedSystemSetting<K>> =>
      answer as unknown as Observable<TypedSystemSetting<K>>;
    choose(selects()[2], 'yyyy-MM-dd HH:mm');
    await submit();

    expect(page.canLeave('/admin/parameters')).toBe(true);
    expect(dialog()).toBeNull();

    // A save cut by the page's destruction would never answer, and never toast.
    fixture.destroy();
    answer.next({ key: 'SYS-03', value: 'yyyy-MM-dd HH:mm', version: 2 });
    answer.complete();

    expect(toast.success).toHaveBeenCalledWith(
      'Configuración guardada',
      'Los cambios ya se aplican en toda la plataforma.',
    );
  });

  it('keeps the Users git-link switch out of an organization session and calls no endpoint', () => {
    const http = TestBed.inject(HttpTestingController);

    expect(element.querySelector('input[role="switch"]')).toBeNull();
    expect(element.textContent).not.toContain('Vinculación de repositorios');
    http.expectNone('/api/users/admin/settings/git-link');
    http.expectNone('/api/backoffice/git-integrations/global-repository');
  });

  describe('organization GitHub integration in settings', () => {
    const redirect = (): MockInstance =>
      vi.spyOn(fixture.componentInstance, 'redirectToGithub').mockImplementation(() => undefined);

    /** A GET that answers 404: the only state that offers the first link. */
    const showUnlinked = (): void => {
      organizationGitStored.set(undefined);
      organizationGitError.set(new HttpErrorResponse({ status: 404 }));
      fixture.detectChanges();
    };

    it('places the canonical installation between organization and the SYS groups', () => {
      const groups = Array.from(element.querySelectorAll<HTMLFieldSetElement>('fieldset'));
      const labels = groups.map(groupKey);

      expect(labels.indexOf('organizationGit')).toBe(labels.indexOf('organization') + 1);
      expect(organizationGitGroup().textContent).toContain('Organización de GitHub');
      expect(organizationGitGroup().querySelector<HTMLInputElement>('input')?.value).toBe(
        'org-login',
      );
      expect(organizationGitGroup().textContent).toContain('Vinculada');
      expect(organizationGitGroup().querySelector('.organization-git-action button')).toBeNull();
    });

    it.each([
      ['linked', true, 'ACTIVE', 'Vinculada'],
      ['disabled', false, 'ACTIVE', 'Deshabilitada'],
      ['needs attention', true, 'INACTIVE', 'Requiere atención'],
    ])(
      'keeps the %s installation visible without offering to link again',
      (_stateName, enabled, status, stateLabel) => {
        organizationGitStored.set({ ...organizationGit, enabled, status });
        fixture.detectChanges();

        expect(organizationGitGroup().querySelector<HTMLInputElement>('input')?.value).toBe(
          'org-login',
        );
        expect(organizationGitGroup().textContent).toContain(stateLabel);
        expect(organizationGitGroup().querySelector('.organization-git-action button')).toBeNull();

        organizationGitError.set(new HttpErrorResponse({ status: 404 }));
        organizationGitStored.set(undefined);
        fixture.detectChanges();

        expect(organizationGitButton().textContent).toContain('Vincular GitHub');
      },
    );

    it('treats 404 as not configured and offers the first link', () => {
      showUnlinked();

      expect(organizationGitGroup().textContent).not.toContain('No pudimos leer');
      expect(organizationGitButton().textContent).toContain('Vincular GitHub');
      expect(organizationGitButton().disabled).toBe(false);
    });

    it('shows a failed read with retry and blocks linking', () => {
      organizationGitStored.set(undefined);
      organizationGitError.set(new HttpErrorResponse({ status: 503 }));
      fixture.detectChanges();

      expect(organizationGitGroup().textContent).toContain(
        'No pudimos leer la conexión con GitHub.',
      );
      expect(organizationGitButton().disabled).toBe(true);
      organizationGitGroup().querySelector<HTMLButtonElement>('generic-callout button')!.click();
      expect(organizationGitReload).toHaveBeenCalledTimes(1);
    });

    it('starts the installation with the current settings return path', () => {
      const navigate = redirect();
      showUnlinked();

      organizationGitButton().click();

      expect(organizationGitStart).toHaveBeenCalledWith('/o/org-a/admin/settings');
      expect(navigate).toHaveBeenCalledWith('https://github.com/apps/example/installations/new');
    });

    it('does not start twice while the POST is in flight', () => {
      const pending = new Subject<{ authorizationUrl: string; expiresAt: string }>();
      organizationGitStart.mockReturnValue(pending);
      redirect();
      showUnlinked();

      organizationGitButton().click();
      fixture.detectChanges();
      organizationGitButton().click();

      expect(organizationGitStart).toHaveBeenCalledTimes(1);
    });

    it('ignores an installation started in the previous organization', () => {
      const pending = new Subject<{ authorizationUrl: string; expiresAt: string }>();
      organizationGitStart.mockReturnValue(pending);
      const navigate = redirect();
      showUnlinked();

      organizationGitButton().click();
      fixture.detectChanges();
      sessionOrganizationId.set(ORG_B);
      fixture.detectChanges();
      pending.next({
        authorizationUrl: 'https://github.com/apps/example/installations/new',
        expiresAt: '',
      });
      fixture.detectChanges();

      expect(navigate).not.toHaveBeenCalled();
      expect(organizationGitButton().textContent).toContain('Vincular GitHub');
    });

    it('maps the known pending installation conflict to a translated message', () => {
      showUnlinked();
      organizationGitStart.mockReturnValue(
        throwError(
          () =>
            new ApiError(
              {
                status: 409,
                detail: 'There is already a pending installation for this organization',
              } as ProblemDetails,
              null,
            ),
        ),
      );

      organizationGitButton().click();
      fixture.detectChanges();

      expect(organizationGitGroup().textContent).toContain(
        'Ya hay una vinculación en curso para esta organización',
      );
      expect(organizationGitGroup().textContent).not.toContain(
        'There is already a pending installation',
      );
      expect(organizationGitGroup().textContent).not.toContain('No pudimos iniciar la vinculación');
    });

    it('follows the language of the known pending conflict without repeating the POST', async () => {
      const i18n = TestBed.inject(I18nPort);
      const texts = { es: spanishI18n(), en: englishI18n(), pt: portugueseI18n() };
      vi.spyOn(i18n, 't').mockImplementation((key, params) => {
        const lang = i18n.lang();
        const port = lang === 'en' ? texts.en : lang === 'pt' ? texts.pt : texts.es;
        return port.t(key, params);
      });
      showUnlinked();
      organizationGitStart.mockReturnValue(
        throwError(
          () =>
            new ApiError(
              {
                status: 409,
                detail: 'There is already a pending installation for this organization',
              } as ProblemDetails,
              null,
            ),
        ),
      );

      organizationGitButton().click();
      fixture.detectChanges();

      await i18n.setLang('en');
      await settle();
      expect(organizationGitGroup().textContent).toContain(
        'There is already a connection in progress for this organization',
      );

      await i18n.setLang('pt');
      await settle();
      expect(organizationGitGroup().textContent).toContain(
        'Já há uma vinculação em andamento para esta organização',
      );
      expect(organizationGitStart).toHaveBeenCalledTimes(1);
    });

    it('falls back to the generic error when the conflict has no detail', () => {
      showUnlinked();
      organizationGitStart.mockReturnValue(
        throwError(() => new ApiError({ status: 409 } as ProblemDetails, null)),
      );

      organizationGitButton().click();
      fixture.detectChanges();

      expect(organizationGitGroup().textContent).toContain(
        'No pudimos iniciar la vinculación. Intentá de nuevo.',
      );
    });

    it('never renders an unknown conflict detail and uses the translated fallback', () => {
      showUnlinked();
      organizationGitStart.mockReturnValue(
        throwError(
          () =>
            new ApiError(
              { status: 409, detail: '<strong>pending</strong>' } as ProblemDetails,
              null,
            ),
        ),
      );

      organizationGitButton().click();
      fixture.detectChanges();

      expect(organizationGitGroup().querySelector('strong')).toBeNull();
      expect(organizationGitGroup().textContent).not.toContain('<strong>pending</strong>');
      expect(organizationGitGroup().textContent).not.toContain('pending');
      expect(organizationGitGroup().textContent).toContain(
        'No pudimos iniciar la vinculación. Intentá de nuevo.',
      );
      expect(organizationGitGroup().textContent).not.toContain(
        'Ya hay una vinculación en curso para esta organización',
      );
    });

    it('maps a forbidden start to the permission message', () => {
      showUnlinked();
      organizationGitStart.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 403 })),
      );

      organizationGitButton().click();
      fixture.detectChanges();

      expect(organizationGitGroup().textContent).toContain(
        'No tenés permiso para vincular GitHub en esta organización.',
      );
    });

    it('rejects an unsafe authorization URL without navigating', () => {
      showUnlinked();
      organizationGitStart.mockReturnValue(
        of({ authorizationUrl: 'https://example.com/install', expiresAt: '' }),
      );
      const navigate = redirect();

      organizationGitButton().click();
      fixture.detectChanges();

      expect(navigate).not.toHaveBeenCalled();
      expect(organizationGitGroup().textContent).toContain(
        'No pudimos iniciar la vinculación. Intentá de nuevo.',
      );
    });

    it.each([
      ['installation_completed', 'La organización de GitHub fue vinculada correctamente'],
      ['installation_cancelled', 'Cancelaste la instalación'],
      ['invalid_or_expired_state', 'venció o ya se usó'],
      ['installation_failed', 'No pudimos completar la vinculación'],
    ])('handles the callback result %s as feedback only', (result, text) => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      queryParams.next(convertToParamMap({ result, unrelated: 'keep' }));
      fixture.detectChanges();

      expect(organizationGitGroup().textContent).toContain(text);
      expect(organizationGitReload).toHaveBeenCalledTimes(1);
      expect(navigate).toHaveBeenCalledWith(
        [],
        expect.objectContaining({
          queryParams: { result: null },
          queryParamsHandling: 'merge',
          replaceUrl: true,
        }),
      );
    });

    it('clears the previous organization feedback when the session changes', () => {
      queryParams.next(convertToParamMap({ result: 'installation_completed' }));
      fixture.detectChanges();
      expect(organizationGitGroup().textContent).toContain(
        'La organización de GitHub fue vinculada correctamente',
      );

      organizationSlug.set('org-b');
      fixture.detectChanges();

      expect(organizationGitGroup().textContent).not.toContain(
        'La organización de GitHub fue vinculada correctamente',
      );
    });

    it('never shows the installation of the previous organization while another loads', () => {
      sessionOrganizationId.set(ORG_B);
      fixture.detectChanges();

      expect(organizationGitGroup().querySelector('input')).toBeNull();
      expect(organizationGitGroup().textContent).not.toContain('org-login');
      expect(organizationGitButton().textContent).toContain('Vincular GitHub');
    });

    it('never starts an installation without a validated slug', () => {
      showUnlinked();
      organizationSlug.set(null);

      organizationGitButton().click();
      fixture.detectChanges();

      expect(organizationGitStart).not.toHaveBeenCalled();
      expect(organizationGitGroup().textContent).toContain(
        'No pudimos iniciar la vinculación. Intentá de nuevo.',
      );
    });

    it('shows only the Git fieldset to a Git-only ADMIN, with no SYS or Users request', () => {
      const http = TestBed.inject(HttpTestingController);
      canManageSystemSettings.set(false);
      canManageOrganizationGit.set(true);
      fixture.detectChanges();

      expect(organizationGitGroup()).not.toBeNull();
      expect(element.querySelector('fieldset[data-settings-group="organization"]')).toBeNull();
      expect(element.querySelector('fieldset[data-settings-group="trustedDevices"]')).toBeNull();
      expect(element.querySelector('fieldset[data-settings-group="region"]')).toBeNull();
      expect(element.querySelector('.summary')).toBeNull();
      expect(element.querySelector('input[role="switch"]')).toBeNull();
      expect(element.querySelector('select')).toBeNull();
      http.expectNone('/api/users/admin/settings/git-link');
      http.expectNone('/api/backoffice/git-integrations/global-repository');
    });
  });

  describe('Users organization mascot', () => {
    const show = (): void => {
      mascotEnabled.set(true);
      fixture.detectChanges();
    };
    const group = (): HTMLElement =>
      element.querySelector<HTMLElement>('fieldset[data-settings-group="mascot"]')!;
    const mascotSelect = (): HTMLSelectElement => group().querySelector('select')!;
    const places = (): HTMLInputElement[] =>
      Array.from(group().querySelectorAll<HTMLInputElement>('input[type="checkbox"]'));
    const preview = (): string =>
      (element.querySelector('.summary .preview')?.textContent ?? '').replace(/\s+/g, ' ');
    const closedSummary = (): string | undefined => {
      const toggle = group().querySelector<HTMLButtonElement>('h2 button[aria-expanded]')!;
      return element
        .querySelector(`[id="${toggle.getAttribute('aria-describedby')}"]`)
        ?.textContent?.trim();
    };

    it('is not offered without the organization capability', () => {
      fixture.detectChanges();

      expect(element.querySelector('fieldset[data-settings-group="mascot"]')).toBeNull();
      expect(mascotUpdate).not.toHaveBeenCalled();
    });

    it('starts on "no mascot" with the three places off, and says so under its closed title', () => {
      show();

      expect(group().textContent).toContain('Mascota');
      expect(mascotSelect().value).toBe('NONE');
      expect(places()).toHaveLength(3);
      expect(places().every(box => !box.checked && box.disabled)).toBe(true);
      expect(closedSummary()).toBe('Sin mascota');
      expect(preview()).toMatch(/Mascota\s*Sin mascota/);
    });

    it('checks the three places when a mascot is picked and waits for the save button', async () => {
      show();

      choose(mascotSelect(), 'ROBOT');

      expect(places().every(box => box.checked && !box.disabled)).toBe(true);
      expect(element.textContent).toContain('Sin guardar: Mascota.');
      expect(closedSummary()).toBe(
        'Robot · inicio de sesión, estudiantes, profesores, administradores y gestores',
      );
      expect(mascotUpdate).not.toHaveBeenCalled();

      await submit();

      expect(mascotUpdate).toHaveBeenCalledWith({
        mascot: 'ROBOT',
        onSignIn: true,
        forStudents: true,
        forStaff: true,
      });
      expect(toast.success).toHaveBeenCalled();
      expect(button('Guardar cambios').disabled).toBe(true);
    });

    it('updates the mascot the admin sees without waiting for a reload', async () => {
      show();
      choose(mascotSelect(), 'ROBOT');

      await submit();

      expect(patchClaims).toHaveBeenCalledWith({ mascot: 'ROBOT' });
    });

    it('saves a mascot that only the UI kit draws, named in the closed summary', async () => {
      show();

      choose(mascotSelect(), 'DATABASE');

      expect(closedSummary()).toContain('Base de datos');

      await submit();

      expect(mascotUpdate).toHaveBeenCalledWith({
        mascot: 'DATABASE',
        onSignIn: true,
        forStudents: true,
        forStaff: true,
      });
      expect(patchClaims).toHaveBeenCalledWith({ mascot: 'DATABASE' });
    });

    it('reads the public context of the organization again so the sign-in screen is not stale', async () => {
      show();
      choose(mascotSelect(), 'ROBOT');

      await submit();

      expect(refreshContext).toHaveBeenCalledTimes(1);
    });

    it('gives the admin no mascot when the other roles place was unchecked', async () => {
      show();
      choose(mascotSelect(), 'ROBOT');
      places()[2].click();
      fixture.detectChanges();

      await submit();

      expect(patchClaims).toHaveBeenCalledWith({ mascot: 'NONE' });
    });

    it('leaves the session mascot alone when the save is rejected', async () => {
      mascotUpdate.mockReturnValue(throwError(() => new Error('boom')));
      show();
      choose(mascotSelect(), 'ROBOT');

      await submit();

      expect(patchClaims).not.toHaveBeenCalled();
      expect(refreshContext).not.toHaveBeenCalled();
    });

    it('saves only the places that stay checked', async () => {
      show();
      choose(mascotSelect(), 'ROBOT');

      places()[2].click();
      fixture.detectChanges();
      await submit();

      expect(mascotUpdate).toHaveBeenCalledWith({
        mascot: 'ROBOT',
        onSignIn: true,
        forStudents: true,
        forStaff: false,
      });
    });

    it('saves it together with the other changed settings', async () => {
      const update = vi.spyOn(settings, 'update');
      show();
      choose(mascotSelect(), 'ROBOT');
      // The mascot select now comes before the region and format ones.
      choose(selects()[5], 'en-US');

      expect(element.textContent).toContain('Sin guardar: Formato de números y Mascota.');

      await submit();

      expect(update.mock.calls).toEqual([['SYS-04', 'en-US']]);
      expect(mascotUpdate).toHaveBeenCalledTimes(1);
    });

    it('goes back to the stored value when the changes are discarded', () => {
      show();
      choose(mascotSelect(), 'ROBOT');

      discardChanges();

      expect(mascotSelect().value).toBe('NONE');
      expect(button('Guardar cambios').disabled).toBe(true);
    });

    it('holds a navigation back while the mascot is unsaved', () => {
      show();
      choose(mascotSelect(), 'ROBOT');

      expect(fixture.componentInstance.canLeave('/admin/parameters')).toBe(false);
    });

    it('keeps the choice and tells the failure next to the fields when the save is rejected', async () => {
      mascotUpdate.mockReturnValue(throwError(() => new Error('boom')));
      show();
      choose(mascotSelect(), 'ROBOT');

      await submit();

      expect(group().textContent).toContain('No se pudo guardar');
      expect(mascotSelect().value).toBe('ROBOT');
      expect(toast.error).toHaveBeenCalled();
    });

    it('offers a retry when the stored value cannot be read', () => {
      mascotStored.set(undefined);
      show();

      expect(group().textContent).toContain('No se pudo cargar esta opción');
      group().querySelector<HTMLButtonElement>('generic-callout generic-button button')!.click();
      expect(mascotReload).toHaveBeenCalled();
    });

    it('stops offering the group when the capability is lost', () => {
      show();
      mascotEnabled.set(false);
      fixture.detectChanges();

      expect(element.querySelector('fieldset[data-settings-group="mascot"]')).toBeNull();
    });
  });

  describe('Users organization git-link switch', () => {
    const show = (): void => {
      gitLinkEnabled.set(true);
      fixture.detectChanges();
    };
    const group = (): HTMLElement =>
      element.querySelector<HTMLElement>('fieldset[data-settings-group="gitLink"]')!;
    const preview = (): string =>
      (element.querySelector('.summary .preview')?.textContent ?? '').replace(/\s+/g, ' ');

    it('shows the stored value, who changed it last and how it reads in the preview', () => {
      show();

      expect(group().textContent).toContain('Vinculación de repositorios');
      expect(gitLinkSwitch().checked).toBe(true);
      expect(group().textContent).toContain('Ada Lovelace');
      expect(group().textContent).not.toContain('0b6f5c2e-7d1a-4c3b-9e8f-1a2b3c4d5e6f');
      expect(preview()).toContain('Vinculación de repositorios Obligatoria');
    });

    it('never shows the author id when the name is missing', () => {
      gitLinkStored.set({
        gitLinkRequired: true,
        updatedAt: '2026-10-19T10:00:00Z',
        updatedBy: '0b6f5c2e-7d1a-4c3b-9e8f-1a2b3c4d5e6f',
        updatedByName: null,
      });
      show();

      expect(group().textContent).toContain('un administrador');
      expect(group().textContent).not.toContain('0b6f5c2e-7d1a-4c3b-9e8f-1a2b3c4d5e6f');
    });

    it('waits for the save button like every other setting', async () => {
      const update = vi.spyOn(settings, 'update');
      show();
      toggleGitLink();

      expect(gitLinkUpdate).not.toHaveBeenCalled();
      expect(element.textContent).toContain('Sin guardar: Vinculación de repositorios.');
      expect(preview()).toContain('Vinculación de repositorios Opcional');

      await submit();

      expect(gitLinkUpdate).toHaveBeenCalledWith(false);
      expect(update).not.toHaveBeenCalled();
      expect(toast.success).toHaveBeenCalled();
      expect(gitLinkSwitch().checked).toBe(false);
      expect(group().textContent).toContain('Grace Hopper');
      expect(button('Guardar cambios').disabled).toBe(true);
    });

    it('saves it together with the other changed settings', async () => {
      const update = vi.spyOn(settings, 'update');
      show();
      toggleGitLink();
      choose(selects()[4], 'en-US');

      expect(element.textContent).toContain(
        'Sin guardar: Formato de números y Vinculación de repositorios.',
      );

      await submit();

      expect(update.mock.calls).toEqual([['SYS-04', 'en-US']]);
      expect(gitLinkUpdate).toHaveBeenCalledWith(false);
    });

    it('goes back to the stored value when the changes are discarded', () => {
      show();
      toggleGitLink();
      discardChanges();

      expect(gitLinkSwitch().checked).toBe(true);
      expect(button('Guardar cambios').disabled).toBe(true);
    });

    it('holds a navigation back while the switch is unsaved', () => {
      show();
      toggleGitLink();

      expect(fixture.componentInstance.canLeave('/admin/parameters')).toBe(false);
    });

    it('explains a concurrent change and shows the current value', async () => {
      gitLinkUpdate.mockReturnValue(
        throwError(() => new ApiError({ status: 409 } as ProblemDetails, 'conflict')),
      );
      show();
      toggleGitLink();

      await submit();

      expect(gitLinkReload).toHaveBeenCalled();
      expect(group().textContent).toContain(
        'Otra persona cambió esta opción al mismo tiempo. Mostramos el valor actual.',
      );
      expect(toast.error).toHaveBeenCalled();
    });

    it('keeps the rejected value next to its error when the save fails', async () => {
      gitLinkUpdate.mockReturnValue(throwError(() => new Error('boom')));
      show();
      toggleGitLink();

      await submit();

      expect(gitLinkSwitch().checked).toBe(false);
      expect(group().textContent).toContain('No se pudo guardar. Intentá de nuevo.');
    });

    it('offers to retry inside its group when it cannot be loaded, and the rest still works', () => {
      gitLinkStored.set(undefined);
      show();

      expect(element.querySelector('input[role="switch"]')).toBeNull();
      expect(group().textContent).toContain('No se pudo cargar esta opción.');
      expect(selects().length).toBe(8);
      expect(preview()).toContain('Vinculación de repositorios — ');

      button('Reintentar').click();
      expect(gitLinkReload).toHaveBeenCalled();
    });

    it('never writes a stale switch after the capability disappears', async () => {
      show();
      toggleGitLink();
      gitLinkEnabled.set(false);
      fixture.detectChanges();

      await submit();

      expect(gitLinkUpdate).not.toHaveBeenCalled();
      expect(element.querySelector('input[role="switch"]')).toBeNull();
    });
  });

  it('names the page with the only h1 and each group with an h2, skipping no level', () => {
    // GIVEN
    const headings = Array.from(element.querySelectorAll('[role="heading"]'));

    // WHEN
    const levels = headings.map(heading => Number(heading.getAttribute('aria-level')));

    // THEN
    expect(headings[0].textContent?.trim()).toBe('Configuración del sistema');
    expect(levels[0]).toBe(1);
    expect(levels.slice(1).length).toBeGreaterThan(0);
    expect(levels.slice(1).every(level => level === 2)).toBe(true);
  });

  describe('trusted devices of the organization', () => {
    const group = (): HTMLElement =>
      element.querySelector<HTMLElement>('fieldset[data-settings-group="trustedDevices"]')!;
    const summary = (): string =>
      (element.querySelector('.summary .preview')?.textContent ?? '').replace(/\s+/g, ' ');

    it('shows the stored maximum with its range, beside the other settings', () => {
      expect(groupName(group())).toBe('Dispositivos de confianza');
      expect(trustedDevicesInput().value).toBe('5');
      expect(trustedDevicesInput().min).toBe('0');
      expect(trustedDevicesInput().max).toBe('10');
      expect(group().textContent).toContain('Máximo de dispositivos por usuario');
      expect(group().textContent).toContain('entre 0 y 10');
      expect(group().textContent).toContain('Con 0 la función se desactiva.');
      expect(summary()).toContain('Dispositivos de confianza Hasta 5 por usuario');
      expect(button('Guardar cambios').disabled).toBe(true);
    });

    it('names it as pending as soon as the maximum changes', () => {
      type(trustedDevicesInput(), '3');

      expect(element.textContent).toContain('Sin guardar: Dispositivos de confianza.');
      expect(button('Guardar cambios').disabled).toBe(false);
    });

    it('is not a change to type the stored value again, even written differently', () => {
      type(trustedDevicesInput(), '05');

      expect(element.textContent).toContain('No hay cambios sin guardar.');
      expect(button('Guardar cambios').disabled).toBe(true);
    });

    it('saves the new maximum as a number and shows the stored one afterwards', async () => {
      type(trustedDevicesInput(), '3');

      await submit();

      expect(trustedUpdate.mock.calls).toEqual([[3]]);
      expect(trustedStored()).toEqual({ devices: 3 });
      expect(trustedDevicesInput().value).toBe('3');
      expect(toast.success).toHaveBeenCalled();
      expect(element.textContent).toContain('Guardado a las');
      expect(button('Guardar cambios').disabled).toBe(true);
    });

    it('asks first before saving 0, which removes the devices of every user', async () => {
      type(trustedDevicesInput(), '0');
      expect(summary()).toContain('Dispositivos de confianza Desactivados');

      await submit();

      expect(trustedUpdate).not.toHaveBeenCalled();
      expect(confirmation()?.textContent).toContain('Dispositivos de confianza');
      expect(confirmation()?.textContent).toContain('Antes: 5');
      expect(confirmation()?.textContent).toContain('Después: Desactivados');

      button('Aplicar a toda la plataforma').click();
      await settle();

      expect(trustedUpdate.mock.calls).toEqual([[0]]);
    });

    it('does not ask when the maximum only goes down, since most devices stay', async () => {
      type(trustedDevicesInput(), '1');

      await submit();

      expect(confirmation()).toBeNull();
      expect(trustedUpdate.mock.calls).toEqual([[1]]);
    });

    it('is not shown, nor read, without the organization capability', () => {
      trustedDevicesEnabled.set(false);
      fixture.detectChanges();

      expect(group()).toBeNull();
      expect(summary()).not.toContain('Dispositivos de confianza');
    });

    it('is not shown to a Git-only session, which could not confirm turning it off', () => {
      canManageSystemSettings.set(false);
      canManageOrganizationGit.set(true);
      fixture.detectChanges();

      expect(element.querySelector('app-system-settings-form')).not.toBeNull();
      expect(group()).toBeNull();
    });

    it('sends no PUT for a draft left behind when the capability is lost', async () => {
      type(trustedDevicesInput(), '3');
      expect(element.textContent).toContain('Sin guardar: Dispositivos de confianza.');

      trustedDevicesEnabled.set(false);
      fixture.detectChanges();
      await submit();

      expect(trustedUpdate).not.toHaveBeenCalled();
    });

    it('saves it together with the system settings that changed, each with its own PUT', async () => {
      const update = vi.spyOn(settings, 'update');
      choose(selects()[4], 'en-US');
      type(trustedDevicesInput(), '2');

      await submit();

      expect(update.mock.calls).toEqual([['SYS-04', 'en-US']]);
      expect(trustedUpdate.mock.calls).toEqual([[2]]);
    });

    it('does not send the maximum when only another setting changed', async () => {
      choose(selects()[4], 'en-US');

      await submit();

      expect(trustedUpdate).not.toHaveBeenCalled();
    });

    it.each(['11', '-1', '100'])('waits for the admin to leave %s before pointing at it', value => {
      type(trustedDevicesInput(), value);
      expect(trustedDevicesInput().getAttribute('aria-invalid')).toBeNull();

      leave(trustedDevicesInput());

      expect(trustedDevicesInput().getAttribute('aria-invalid')).toBe('true');
      expect(group().textContent).toContain(
        'Ingresá un número entero de dispositivos entre 0 y 10.',
      );

      type(trustedDevicesInput(), '10');

      expect(trustedDevicesInput().getAttribute('aria-invalid')).toBeNull();
    });

    it('does not save a maximum out of range: it points at the field instead', async () => {
      type(trustedDevicesInput(), '11');

      await submit();

      expect(trustedUpdate).not.toHaveBeenCalled();
      expect(trustedDevicesInput().getAttribute('aria-invalid')).toBe('true');
      expect(document.activeElement).toBe(trustedDevicesInput());
    });

    it('does not save an empty maximum', async () => {
      type(trustedDevicesInput(), '');

      await submit();

      expect(trustedUpdate).not.toHaveBeenCalled();
      expect(group().textContent).toContain('Ingresá un número entero de dispositivos');
    });

    it('keeps the rejected value next to the server message when it answers 400', async () => {
      trustedUpdate.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400 })));
      type(trustedDevicesInput(), '4');

      await submit();

      expect(trustedDevicesInput().value).toBe('4');
      expect(trustedDevicesInput().getAttribute('aria-invalid')).toBe('true');
      expect(group().textContent).toContain('El servidor no aceptó este valor.');
      expect(toast.error).toHaveBeenCalled();
    });

    it('explains that only an administrator can change it when the server answers 403', async () => {
      trustedUpdate.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
      type(trustedDevicesInput(), '4');

      await submit();

      expect(group().textContent).toContain(
        'Solo un administrador puede cambiar la configuración.',
      );
    });

    it('clears the server message as soon as the admin edits the value again', async () => {
      trustedUpdate.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400 })));
      type(trustedDevicesInput(), '4');
      await submit();

      type(trustedDevicesInput(), '3');

      expect(group().textContent).not.toContain('El servidor no aceptó este valor.');
    });

    it('reports a partial save when the settings are saved but the maximum is rejected', async () => {
      trustedUpdate.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400 })));
      choose(selects()[4], 'en-US');
      type(trustedDevicesInput(), '4');

      await submit();

      expect(toast.warning).toHaveBeenCalled();
      expect(group().textContent).toContain('El servidor no aceptó este valor.');
    });

    it('shows the generic message and keeps the value when the server fails unexpectedly', async () => {
      trustedUpdate.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
      type(trustedDevicesInput(), '4');

      await submit();

      expect(trustedDevicesInput().value).toBe('4');
      expect(trustedDevicesInput().getAttribute('aria-invalid')).toBe('true');
      expect(group().textContent).toContain('No se pudo guardar este valor.');
    });

    it('keeps the maximum saved when another setting is rejected while it is applied', async () => {
      const applied = settings.update.bind(settings);
      settings.update = <K extends SystemSettingKey>(
        key: K,
        value: SystemSettingValueMap[K],
      ): Observable<TypedSystemSetting<K>> =>
        key === 'SYS-02'
          ? throwError(() => new HttpErrorResponse({ status: 400 }))
          : applied(key, value);
      choose(selects()[1], 'UTC');
      type(trustedDevicesInput(), '4');

      await submit();
      button('Aplicar a toda la plataforma').click();
      await settle();

      expect(trustedUpdate.mock.calls).toEqual([[4]]);
      expect(trustedDevicesInput().value).toBe('4');
      expect(selects()[1].getAttribute('aria-invalid')).toBe('true');
      expect(toast.warning).toHaveBeenCalled();
    });

    it('drops the edit and its problem when the changes are discarded', () => {
      type(trustedDevicesInput(), '11');
      leave(trustedDevicesInput());

      discardChanges();

      expect(trustedDevicesInput().value).toBe('5');
      expect(trustedDevicesInput().getAttribute('aria-invalid')).toBeNull();
      expect(element.textContent).toContain('No hay cambios sin guardar.');
    });

    it('holds a navigation back while the maximum has unsaved changes', () => {
      type(trustedDevicesInput(), '3');

      expect(fixture.componentInstance.canLeave('/admin/parameters')).toBe(false);
    });

    it('follows the draft in the preview, and shows a dash while it is not valid', () => {
      type(trustedDevicesInput(), '7');
      expect(summary()).toContain('Dispositivos de confianza Hasta 7 por usuario');

      type(trustedDevicesInput(), '11');
      expect(summary()).toMatch(/Dispositivos de confianza\s*—/);
    });

    it('offers to retry inside its group when it cannot be loaded, and the rest still works', () => {
      trustedStored.set(undefined);
      fixture.detectChanges();

      expect(group().textContent).toContain(
        'No se pudo cargar el máximo de dispositivos de confianza.',
      );
      // Language, time zone, date format, number locale, time cycle, view mode, page size and chart type: all still there.
      expect(selects().length).toBe(8);
      expect(summary()).toMatch(/Dispositivos de confianza\s*—/);

      button('Reintentar').click();
      expect(trustedReload).toHaveBeenCalled();
    });
  });

  describe('help', () => {
    const triggers = (): HTMLButtonElement[] =>
      Array.from(
        element.querySelectorAll<HTMLButtonElement>('app-help-hint button[aria-haspopup]'),
      );

    it('explains the screen and each group of settings, one help per heading', () => {
      // GIVEN / WHEN
      const labels = triggers().map(button => button.getAttribute('aria-label'));

      // THEN
      expect(labels).toEqual([
        'Ayuda: Configuración del sistema',
        'Ayuda: Parámetros globales',
        'Ayuda: Organización',
        'Ayuda: Integración con GitHub',
        'Ayuda: Dispositivos de confianza',
        'Ayuda: Idioma y región',
        'Ayuda: Formatos',
        'Ayuda: Período de los reportes',
        'Ayuda: Modo de visualización',
      ]);
    });

    it('keeps each help beside its heading, out of headings, labels and group names', () => {
      // GIVEN
      const buttons = triggers();
      const groups = Array.from(element.querySelectorAll<HTMLFieldSetElement>('fieldset'));

      // WHEN / THEN
      for (const button of buttons) {
        expect(button.closest('h1, h2, h3, legend, label')).toBeNull();
      }

      expect(groups.map(groupKey)).toEqual([
        'organization',
        'organizationGit',
        'trustedDevices',
        'region',
        'formats',
        'reports',
        'viewMode',
      ]);

      for (const group of groups) {
        const heading = element.querySelector(`#${group.getAttribute('aria-labelledby')}`);
        // A collapsible group is named by its title alone, without the help or the summary.
        expect(groupName(group)).toBe(heading?.textContent?.trim());
        expect(group.getAttribute('role')).toBe('group');
        expect(group.querySelector('legend')).toBeNull();
        const help = group.querySelector('app-help-hint[disclosureBadges]');
        expect(help?.tagName).toBe('APP-HELP-HINT');
      }
    });

    it('drops the descriptions under the headings: the helps carry them now', () => {
      // GIVEN / WHEN
      const hints = element.querySelector('.page-subtitle, .group-hint');
      const text = element.textContent;

      // THEN
      expect(hints).toBeNull();
      expect(text).not.toContain('Los cambios se aplican apenas los guardás');
    });
  });

  describe('collapsible groups', () => {
    const keys = [
      'organization',
      'organizationGit',
      'trustedDevices',
      'region',
      'formats',
      'reports',
      'viewMode',
    ];
    const toggle = (key: string): HTMLButtonElement =>
      element.querySelector<HTMLButtonElement>(
        `fieldset[data-settings-group="${key}"] h2 button[aria-expanded]`,
      )!;
    const summaryOf = (key: string): string | undefined =>
      element
        .querySelector(`[id="${toggle(key).getAttribute('aria-describedby')}"]`)
        ?.textContent?.trim();

    it('opens Organization, the first group, and closes the rest', () => {
      // GIVEN / WHEN
      const expanded = keys.map(key => toggle(key).getAttribute('aria-expanded'));

      // THEN
      expect(expanded).toEqual(['true', 'false', 'false', 'false', 'false', 'false', 'false']);
    });

    it('tells the default view mode and page size under its closed title', () => {
      // THEN
      expect(summaryOf('viewMode')).toBe('Tarjetas · 10 por página');
      expect(toggle('viewMode').getAttribute('aria-expanded')).toBe('false');
    });

    it('tells the GitHub installation and the repository linking under their closed titles', () => {
      // GIVEN
      gitLinkEnabled.set(true);

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(summaryOf('organizationGit')).toBe('org-login · Vinculada');
      expect(summaryOf('gitLink')).toBe('Obligatoria');
      expect(toggle('organizationGit').getAttribute('aria-expanded')).toBe('false');
      expect(toggle('gitLink').getAttribute('aria-expanded')).toBe('false');
    });

    it('follows the drafted switch in the summary of the closed repository linking', () => {
      // GIVEN
      gitLinkEnabled.set(true);
      fixture.detectChanges();

      // WHEN
      toggleGitLink();

      // THEN
      expect(summaryOf('gitLink')).toBe('Opcional');
    });

    it('opens the GitHub installation by itself while its link is pending', () => {
      // GIVEN
      organizationGitStored.set(undefined);
      organizationGitError.set(new HttpErrorResponse({ status: 404 }));

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(toggle('organizationGit').getAttribute('aria-expanded')).toBe('true');
      expect(organizationGitButton().closest('[hidden]')).toBeNull();
    });

    it.each([
      ['needs attention', { status: 'INACTIVE' }],
      ['is disabled', { enabled: false }],
    ])('opens the GitHub installation by itself when it %s', (_state, change) => {
      // GIVEN
      organizationGitStored.set({ ...organizationGit, ...change });

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(toggle('organizationGit').getAttribute('aria-expanded')).toBe('true');
    });

    it('opens the GitHub installation by itself when it cannot be read', () => {
      // GIVEN
      organizationGitStored.set(undefined);
      organizationGitError.set(new HttpErrorResponse({ status: 503 }));

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(toggle('organizationGit').getAttribute('aria-expanded')).toBe('true');
      expect(summaryOf('organizationGit')).toBeUndefined();
    });

    it('opens the repository linking by itself when it cannot be loaded', () => {
      // GIVEN
      gitLinkStored.set(undefined);
      gitLinkEnabled.set(true);

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(toggle('gitLink').getAttribute('aria-expanded')).toBe('true');
    });

    it('opens the repository linking by itself when its save fails', async () => {
      // GIVEN
      gitLinkUpdate.mockReturnValue(throwError(() => new Error('boom')));
      gitLinkEnabled.set(true);
      fixture.detectChanges();
      toggleGitLink();
      expect(toggle('gitLink').getAttribute('aria-expanded')).toBe('false');

      // WHEN
      await submit();

      // THEN
      expect(toggle('gitLink').getAttribute('aria-expanded')).toBe('true');
      expect(element.textContent).toContain('No se pudo guardar. Intentá de nuevo.');
    });

    it('tells the drafted values of each closed group under its title', () => {
      // GIVEN / WHEN
      const region = summaryOf('region');

      // THEN
      expect(region).toBe('Español · GMT-03:00 · Córdoba (Argentina)');
      expect(summaryOf('trustedDevices')).toBe('Hasta 5 por usuario');
      expect(summaryOf('formats')).toContain('1.234.567,89');
      expect(summaryOf('reports')).toContain('días');
      // Open, the button names the group only: the description is in the body instead.
      expect(toggle('organization').hasAttribute('aria-describedby')).toBe(false);
    });

    it('follows the draft in the summary of a closed group', () => {
      // GIVEN
      choose(selects()[0], 'en');

      // WHEN
      const region = summaryOf('region');

      // THEN
      expect(region).not.toContain('Español');
      expect(toggle('region').getAttribute('aria-expanded')).toBe('false');
    });

    it('opens and closes a group from its title', () => {
      // GIVEN
      toggle('formats').click();
      fixture.detectChanges();
      expect(toggle('formats').getAttribute('aria-expanded')).toBe('true');

      // WHEN
      toggle('formats').click();
      fixture.detectChanges();

      // THEN
      expect(toggle('formats').getAttribute('aria-expanded')).toBe('false');
    });

    it('opens a closed group by itself when the server rejects one of its fields', async () => {
      // GIVEN
      const applied = settings.update.bind(settings);
      settings.update = <K extends SystemSettingKey>(
        key: K,
        value: SystemSettingValueMap[K],
      ): Observable<TypedSystemSetting<K>> =>
        key === 'SYS-02'
          ? throwError(() => new HttpErrorResponse({ status: 400 }))
          : applied(key, value);
      choose(selects()[1], 'UTC');
      expect(toggle('region').getAttribute('aria-expanded')).toBe('false');

      // WHEN
      await submit();
      button('Aplicar a toda la plataforma').click();
      await settle();

      // THEN
      expect(toggle('region').getAttribute('aria-expanded')).toBe('true');
      expect(selects()[1].getAttribute('aria-invalid')).toBe('true');
      expect(toggle('formats').getAttribute('aria-expanded')).toBe('false');
    });

    it('opens the report period when the admin leaves a limit with a problem', () => {
      // GIVEN
      type(limitInputs()[1], '3');

      // WHEN
      leave(limitInputs()[1]);

      // THEN
      expect(toggle('reports').getAttribute('aria-expanded')).toBe('true');
    });
  });

  describe('preview', () => {
    const preview = (): string =>
      (element.querySelector('.summary .preview')?.textContent ?? '').replace(/\s+/g, ' ');

    it('shows how the saved settings look, beside the form', () => {
      expect(preview()).toContain('institucion.edu');
      expect(preview()).toContain('Español');
      expect(preview()).toContain('GMT-03:00 · Córdoba (Argentina)');
      expect(preview()).toContain('25/10/2026 14:45');
      expect(preview()).toContain('1.234.567,89');
      expect(preview()).toContain('30 días (entre 7 y 180)');
      expect(preview()).toContain('Tarjetas');
    });

    it('follows the draft as the admin changes it', () => {
      choose(selects()[2], 'yyyy-MM-dd HH:mm');
      choose(selects()[4], 'en-US');
      type(limitInputs()[1], '45');

      expect(preview()).toContain('2026-10-25 14:45');
      expect(preview()).toContain('1,234,567.89');
      expect(preview()).toContain('45 días (entre 7 y 180)');
    });

    it('hides the period while the limits are not valid', () => {
      type(limitInputs()[1], '500');

      expect(preview()).not.toContain('días (entre');
    });

    it('says there is no restriction in the domain preview once every domain is removed', async () => {
      const removeButtons = Array.from(
        element.querySelectorAll<HTMLButtonElement>('.domain-remove-btn'),
      );
      removeButtons[0].click();
      await settle();

      expect(preview()).toContain('Dominios institucionales Sin restricción');
      expect(preview()).not.toMatch(/Dominios institucionales\s*—/);
    });

    it('keeps the actions in the preview and asks outside it, so the preview never scrolls', async () => {
      choose(selects()[0], 'en');
      await submit();

      const summary = element.querySelector('.summary')!;
      expect(summary.contains(button('Guardar cambios'))).toBe(true);
      expect(confirmation()).not.toBeNull();
      expect(summary.contains(confirmation())).toBe(false);
    });
  });

  describe('default view mode setting', () => {
    it('marks the form dirty when view mode changes and saves the new preference', async () => {
      expect(selects()[5].value).toBe('cards');
      expect(element.textContent).toContain('No hay cambios sin guardar.');

      choose(selects()[5], 'list');
      fixture.detectChanges();

      expect(element.textContent).toContain('Sin guardar: Modo de visualización predeterminado.');
      expect(button('Guardar cambios').disabled).toBe(false);

      await submit();

      expect(toast.success).toHaveBeenCalled();
      expect(element.textContent).toContain('Guardado a las');
    });

    it('discards view mode changes back to current default mode', () => {
      choose(selects()[5], 'list');
      fixture.detectChanges();
      expect(selects()[5].value).toBe('list');

      discardChanges();

      expect(selects()[5].value).toBe('cards');
      expect(element.textContent).toContain('No hay cambios sin guardar.');
    });
  });

  describe('default page size setting', () => {
    const pageSizeSelect = (): HTMLSelectElement => selects()[6];
    const customInput = (): HTMLInputElement | null =>
      element.querySelector<HTMLInputElement>(
        'fieldset[data-settings-group="viewMode"] input[type="number"]',
      );
    const storedDefault = (): string | null => localStorage.getItem(DEFAULT_PAGE_SIZE_STORAGE_KEY);

    it('marks the form dirty when another listed size is picked and saves it', async () => {
      // GIVEN
      expect(pageSizeSelect().value).toBe('10');

      // WHEN
      choose(pageSizeSelect(), '30');

      // THEN
      expect(element.textContent).toContain('Sin guardar: Límite de paginado predeterminado');
      await submit();
      expect(toast.success).toHaveBeenCalled();
      expect(storedDefault()).toBe('30');
      expect(pageSizeSelect().value).toBe('30');
      expect(element.textContent).toContain('Guardado a las');
    });

    it('"Otro..." opens the custom field, saves a valid amount and closes the field', async () => {
      // GIVEN
      expect(customInput()).toBeNull();

      // WHEN
      choose(pageSizeSelect(), 'custom');
      type(customInput()!, '37');
      await submit();

      // THEN: the saved amount becomes an option of the select
      expect(toast.success).toHaveBeenCalled();
      expect(storedDefault()).toBe('37');
      expect(customInput()).toBeNull();
      expect(pageSizeSelect().value).toBe('37');
    });

    it.each(['500', '0'])('an amount of %s shows its error and blocks the save', async amount => {
      // GIVEN
      choose(pageSizeSelect(), 'custom');

      // WHEN
      type(customInput()!, amount);

      // THEN: the save is offered, but it stops on the field instead of saving another size
      expect(customInput()!.getAttribute('aria-invalid')).toBe('true');
      expect(element.textContent).toContain('Ingresá un número entero entre 1 y 100.');
      expect(button('Guardar cambios').disabled).toBe(false);
      await submit();
      expect(toast.success).not.toHaveBeenCalled();
      expect(storedDefault()).toBeNull();
    });

    it('discard closes the custom field and goes back to the stored default', () => {
      // GIVEN
      choose(pageSizeSelect(), 'custom');
      type(customInput()!, '37');
      expect(element.textContent).toContain('Sin guardar: Límite de paginado predeterminado');

      // WHEN
      discardChanges();

      // THEN
      expect(customInput()).toBeNull();
      expect(pageSizeSelect().value).toBe('10');
      expect(element.textContent).toContain('No hay cambios sin guardar.');
    });
  });

  describe('default chart type setting (SYS-09)', () => {
    const chartTypeSelect = (): HTMLSelectElement => {
      const selects = element.querySelectorAll<HTMLSelectElement>(
        'fieldset[data-settings-group="viewMode"] select',
      );
      return selects[selects.length - 1];
    };
    const preview = (): string =>
      (element.querySelector('.summary .preview')?.textContent ?? '').replace(/\s+/g, ' ');

    it('displays the visualization group with a distinct heading from viewMode, options, and preview row', () => {
      const viewModeGroup = element.querySelector<HTMLElement>(
        'fieldset[data-settings-group="viewMode"]',
      )!;
      expect(groupName(viewModeGroup)).toBe('Modo de visualización');
      expect(chartTypeSelect().value).toBe('donut');
      expect(
        Array.from(chartTypeSelect().options).map(option => ({
          value: option.value,
          label: option.textContent?.trim(),
        })),
      ).toEqual([
        { value: 'donut', label: 'Torta' },
        { value: 'bar', label: 'Barras' },
        { value: 'bar-horizontal', label: 'Horizontal' },
        { value: 'table', label: 'Tabla accesible' },
      ]);
      expect(preview()).toMatch(/Tipo de gráfico predeterminado\s*Torta/);
    });

    it('marks the form dirty when default chart type changes, updates preview, and saves SYS-09', async () => {
      const update = vi.spyOn(settings, 'update');

      choose(chartTypeSelect(), 'bar-horizontal');

      expect(element.textContent).toContain('Sin guardar: Tipo de gráfico predeterminado.');
      expect(preview()).toMatch(/Tipo de gráfico predeterminado\s*Horizontal/);
      expect(button('Guardar cambios').disabled).toBe(false);

      await submit();

      expect(update.mock.calls).toEqual([['SYS-09', 'bar-horizontal']]);
      expect(toast.success).toHaveBeenCalled();
      expect(button('Guardar cambios').disabled).toBe(true);
    });

    it('discards default chart type changes back to the saved setting', () => {
      choose(chartTypeSelect(), 'bar');
      expect(chartTypeSelect().value).toBe('bar');

      discardChanges();

      expect(chartTypeSelect().value).toBe('donut');
      expect(preview()).toMatch(/Tipo de gráfico predeterminado\s*Torta/);
      expect(element.textContent).toContain('No hay cambios sin guardar.');
    });

    it('opens viewMode group automatically when backend rejects SYS-09', async () => {
      choose(chartTypeSelect(), 'bar');
      vi.spyOn(settings, 'update').mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 400, error: { key: 'SYS-09' } })),
      );

      await submit();

      const viewModeToggle = element.querySelector<HTMLButtonElement>(
        'fieldset[data-settings-group="viewMode"] h2 button[aria-expanded]',
      )!;
      expect(viewModeToggle.getAttribute('aria-expanded')).toBe('true');
    });
  });

  it('maps each failed save to the message the admin can act on', () => {
    expect(saveErrorKey(new HttpErrorResponse({ status: 400 }))).toBe(
      'admin.settings.errors.rejected',
    );
    expect(saveErrorKey(new HttpErrorResponse({ status: 403 }))).toBe(
      'admin.settings.errors.forbidden',
    );
    expect(saveErrorKey(new HttpErrorResponse({ status: 0 }))).toBe(
      'admin.settings.errors.network',
    );
    expect(saveErrorKey(new Error('boom'))).toBe('admin.settings.errors.unexpected');
  });

  it('maps the ApiError the interceptor throws the same way as the HttpErrorResponse', () => {
    const apiError = (status: number): ApiError => new ApiError({ status } as ProblemDetails, null);

    expect(saveErrorKey(apiError(400))).toBe('admin.settings.errors.rejected');
    expect(saveErrorKey(apiError(403))).toBe('admin.settings.errors.forbidden');
    expect(saveErrorKey(apiError(0))).toBe('admin.settings.errors.network');
    for (const status of [404, 409, 500]) {
      expect(saveErrorKey(apiError(status))).toBe('admin.settings.errors.unexpected');
    }
  });

  it('falls back to the generic message for a status without its own message', () => {
    for (const status of [404, 409, 500]) {
      expect(saveErrorKey(new HttpErrorResponse({ status }))).toBe(
        'admin.settings.errors.unexpected',
      );
    }
  });

  describe('dynamic capabilities of the creation drawer', () => {
    const capability = (
      param_key: string,
      parameter_type: 'COURSE' | 'SYSTEM',
      status = 'OFFERED',
    ): ParameterCapability => ({
      param_key,
      name: param_key,
      parameter_type,
      value_type: 'INTEGER',
      default_value: 1,
      readiness: 'READY',
      status,
      drift: false,
    });

    const openDrawer = (): ParameterCreateDrawerComponent => {
      Array.from(element.querySelectorAll<HTMLElement>('generic-button'))
        .find(button => button.textContent?.includes('Crear configuración'))
        ?.click();
      fixture.detectChanges();
      return fixture.debugElement.query(By.directive(ParameterCreateDrawerComponent))
        .componentInstance as ParameterCreateDrawerComponent;
    };

    it('asks Backoffice for its capabilities only while the drawer is open', () => {
      const owner = parametersService.capabilitiesResource.mock.calls[0][0] as () =>
        string | undefined;

      expect(owner()).toBeUndefined();

      openDrawer();

      expect(owner()).toBe('T12_BACKOFFICE');
    });

    it('keeps the drawer owner and the page owner in sync, starting from Backoffice', () => {
      const drawer = openDrawer();

      expect(drawer.ownerMicroservice()).toBe('T12_BACKOFFICE');

      drawer.ownerMicroservice.set('T07_LLM');
      fixture.detectChanges();

      expect(
        (
          fixture.componentInstance as unknown as { capabilityOwner: () => string }
        ).capabilityOwner(),
      ).toBe('T07_LLM');
      const owner = parametersService.capabilitiesResource.mock.calls[0][0] as () =>
        string | undefined;
      expect(owner()).toBe('T07_LLM');
    });

    it('resets the owner to Backoffice every time the drawer is reopened', () => {
      const drawer = openDrawer();
      drawer.ownerMicroservice.set('T07_LLM');
      fixture.detectChanges();
      drawer.cancelled.emit();
      fixture.detectChanges();

      const reopened = openDrawer();

      expect(reopened.ownerMicroservice()).toBe('T12_BACKOFFICE');
    });

    it('hands the drawer the catalog version of the owner it asked for, and none while loading', () => {
      const drawer = openDrawer();

      expect(drawer.catalogVersion()).toBeNull();

      capabilitiesStub.status.set('resolved');
      capabilitiesStub.value.set({
        owner_microservice: 'T12_BACKOFFICE',
        catalog_version: 3,
        parameters: [],
        rejected: [],
      });
      fixture.detectChanges();

      expect(drawer.catalogVersion()).toBe(3);
    });

    it('hands the drawer only the offered system capabilities, with the screen classification locked', () => {
      const drawer = openDrawer();
      capabilitiesStub.status.set('resolved');
      capabilitiesStub.value.set({
        owner_microservice: 'T12_BACKOFFICE',
        catalog_version: 3,
        parameters: [
          capability('t12.system.timeout', 'SYSTEM'),
          capability('t12.system.old', 'SYSTEM', 'DEPRECATED'),
          capability('t12.course.limit', 'COURSE'),
        ],
        rejected: [{ param_key: 't12.bad', code: 'INVALID_RULES' }],
      });
      fixture.detectChanges();

      expect(drawer.capabilities().map(item => item.param_key)).toEqual(['t12.system.timeout']);
      expect(drawer.rejectedCapabilities()).toEqual([
        { param_key: 't12.bad', code: 'INVALID_RULES' },
      ]);
      expect(drawer.defaultClassification()).toBe('SYSTEM');
    });

    it('says the lookup is loading until it answers, and that it failed when it errors', () => {
      const drawer = openDrawer();

      expect(drawer.capabilitiesLoading()).toBe(true);
      expect(drawer.capabilitiesFailed()).toBe(false);

      capabilitiesStub.error.set(new Error('network unavailable'));
      fixture.detectChanges();

      expect(drawer.capabilitiesFailed()).toBe(true);
      expect(drawer.capabilitiesLoading()).toBe(false);
      expect(drawer.capabilities()).toEqual([]);
    });

    it('reloads the lookup when the drawer asks to retry', () => {
      const drawer = openDrawer();

      drawer.retryCapabilities.emit();

      expect(capabilitiesStub.reload).toHaveBeenCalledTimes(1);
    });
  });

  describe('parameter creation drawer integration', () => {
    it('opens and closes the create parameter drawer from header action', () => {
      // GIVEN
      const createBtn = Array.from(element.querySelectorAll<HTMLElement>('generic-button')).find(
        b => b.textContent?.includes('Crear configuración'),
      );
      expect(createBtn).toBeDefined();

      // WHEN
      createBtn?.click();
      fixture.detectChanges();

      // THEN
      const drawerDebug = fixture.debugElement.query(By.directive(ParameterCreateDrawerComponent));
      expect(drawerDebug).toBeTruthy();
      const drawerInstance = drawerDebug.componentInstance as ParameterCreateDrawerComponent;
      expect(drawerInstance.open()).toBe(true);

      // WHEN: cancelled
      drawerInstance.cancelled.emit();
      fixture.detectChanges();

      // THEN
      expect(drawerInstance.open()).toBe(false);
    });

    it('submits parameter creation and displays success toast', () => {
      // GIVEN
      const payload: ParameterDefinitionRequest = {
        param_key: 'sys.cache.timeout',
        name: 'Cache Timeout',
        owner_microservice: 'T12_BACKOFFICE',
        parameter_type: 'SYSTEM',
        value_type: 'INTEGER',
        default_value: 3600,
      };

      const drawerDebug = fixture.debugElement.query(By.directive(ParameterCreateDrawerComponent));
      expect(drawerDebug).toBeTruthy();
      const drawerInstance = drawerDebug.componentInstance as ParameterCreateDrawerComponent;

      // WHEN
      drawerInstance.created.emit(payload);
      fixture.detectChanges();

      // THEN
      expect(parametersService.createParameter).toHaveBeenCalledWith(payload);
      expect(toast.success).toHaveBeenCalled();
      expect(drawerInstance.open()).toBe(false);
    });

    it('handles 409 conflict error when creating parameter with duplicate key', () => {
      // GIVEN
      parametersService.createParameter.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { message: 'Parameter definition already exists: sys.dup' },
            }),
        ),
      );
      const createBtn = Array.from(element.querySelectorAll<HTMLElement>('generic-button')).find(
        b => b.textContent?.includes('Crear configuración'),
      );
      createBtn?.click();
      fixture.detectChanges();

      const payload: ParameterDefinitionRequest = {
        param_key: 'sys.dup',
        name: 'Duplicate',
        owner_microservice: 'T12_BACKOFFICE',
        parameter_type: 'SYSTEM',
        value_type: 'INTEGER',
        default_value: 1,
      };

      const drawerDebug = fixture.debugElement.query(By.directive(ParameterCreateDrawerComponent));
      const drawerInstance = drawerDebug.componentInstance as ParameterCreateDrawerComponent;

      // WHEN
      drawerInstance.created.emit(payload);
      fixture.detectChanges();

      // THEN
      expect(drawerInstance.requestError()).toContain('Ya existe una definición');
      expect(drawerInstance.open()).toBe(true);
    });

    it('handles 403 forbidden error when creating parameter without permissions', () => {
      // GIVEN
      parametersService.createParameter.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 403,
              error: { message: 'Forbidden' },
            }),
        ),
      );
      const createBtn = Array.from(element.querySelectorAll<HTMLElement>('generic-button')).find(
        b => b.textContent?.includes('Crear configuración'),
      );
      createBtn?.click();
      fixture.detectChanges();

      const payload: ParameterDefinitionRequest = {
        param_key: 'sys.forbidden',
        name: 'Forbidden',
        owner_microservice: 'T12_BACKOFFICE',
        parameter_type: 'SYSTEM',
        value_type: 'INTEGER',
        default_value: 1,
      };

      const drawerDebug = fixture.debugElement.query(By.directive(ParameterCreateDrawerComponent));
      const drawerInstance = drawerDebug.componentInstance as ParameterCreateDrawerComponent;

      // WHEN
      drawerInstance.created.emit(payload);
      fixture.detectChanges();

      // THEN
      expect(drawerInstance.requestError()).toContain('Verificá tus permisos');
      expect(drawerInstance.open()).toBe(true);
    });
  });

  describe('organization parameter creation', () => {
    const createButton = (): HTMLElement | undefined =>
      Array.from(element.querySelectorAll<HTMLElement>('generic-button')).find(button =>
        button.textContent?.includes('Crear configuración'),
      );
    const drawer = (): ParameterCreateDrawerComponent =>
      fixture.debugElement.query(By.directive(ParameterCreateDrawerComponent))
        .componentInstance as ParameterCreateDrawerComponent;

    it('follows backoffice.parameters.write, the grant of the catalog, not the settings grant', () => {
      canManageSystemSettings.set(true);
      canManageParameters.set(false);
      fixture.detectChanges();
      expect(createButton()).toBeUndefined();
      expect(fixture.debugElement.query(By.directive(ParameterCreateDrawerComponent))).toBeNull();

      canManageParameters.set(true);
      fixture.detectChanges();
      expect(createButton()).toBeDefined();
    });

    it('opens the drawer in organization mode for a session with an organization', () => {
      createButton()?.click();
      fixture.detectChanges();

      expect(drawer().organizationMode()).toBe(true);
    });

    it('creates the parameter without an owner when it is a free organization one', () => {
      const payload: ParameterDefinitionRequest = {
        param_key: 'org.extra_quota',
        name: 'Extra quota',
        parameter_type: 'COURSE',
        value_type: 'INTEGER',
        default_value: 3,
      };
      createButton()?.click();
      fixture.detectChanges();

      drawer().created.emit(payload);

      expect(parametersService.createParameter).toHaveBeenCalledWith(payload);
      expect(parametersService.createParameter.mock.calls[0][0]).not.toHaveProperty(
        'owner_microservice',
      );
    });

    it('reloads the settings once the parameter is created', () => {
      const reload = vi.spyOn(settings, 'reload');
      createButton()?.click();
      fixture.detectChanges();

      drawer().created.emit({
        param_key: 'org.extra_quota',
        name: 'Extra quota',
        parameter_type: 'COURSE',
        value_type: 'INTEGER',
        default_value: 3,
      });

      expect(toast.success).toHaveBeenCalled();
      expect(reload).toHaveBeenCalledTimes(1);
    });

    it('does not reload the settings when the creation fails', () => {
      parametersService.createParameter.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 409 })),
      );
      const reload = vi.spyOn(settings, 'reload');
      createButton()?.click();
      fixture.detectChanges();

      drawer().created.emit({
        param_key: 'org.extra_quota',
        name: 'Extra quota',
        parameter_type: 'COURSE',
        value_type: 'INTEGER',
        default_value: 3,
      });

      expect(reload).not.toHaveBeenCalled();
    });

    it('closes the drawer and drops its error when the organization changes', () => {
      parametersService.createParameter.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 409 })),
      );
      createButton()?.click();
      fixture.detectChanges();
      drawer().created.emit({
        param_key: 'org.extra_quota',
        name: 'Extra quota',
        parameter_type: 'COURSE',
        value_type: 'INTEGER',
        default_value: 3,
      });
      fixture.detectChanges();
      expect(drawer().requestError()).not.toBeNull();
      expect(drawer().open()).toBe(true);

      organizationScope.set('tpi:o:org-b:u:ana:');
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(drawer().open()).toBe(false);
      expect(drawer().requestError()).toBeNull();
    });
  });

  describe('isolation between organizations', () => {
    it('starts the settings draft of organization B from its own values, not from the edit of A', () => {
      const component = fixture.componentInstance as unknown as {
        draft: () => { language: string };
        onFieldChange: (event: { field: string; value: string }) => void;
      };
      component.onFieldChange({ field: 'language', value: 'en' });
      expect(component.draft().language).toBe('en');

      organizationScope.set('tpi:o:org-b:u:ana:');
      settings.settings.update(current => ({ ...current, language: 'es' }));
      fixture.detectChanges();

      expect(component.draft().language).toBe('es');
    });

    it('keeps the edit while the scope does not change, even if the saved settings reload', () => {
      const component = fixture.componentInstance as unknown as {
        draft: () => { language: string };
        onFieldChange: (event: { field: string; value: string }) => void;
      };
      component.onFieldChange({ field: 'language', value: 'en' });

      settings.settings.update(current => ({ ...current, timeZone: 'America/Argentina/Cordoba' }));
      fixture.detectChanges();

      expect(component.draft().language).toBe('en');
    });
  });

  describe('period report of the organization', () => {
    const section = (): HTMLElement | null =>
      element.querySelector('app-organization-period-report-section');

    it('does not offer the report without the organization report capability', () => {
      expect(section()).toBeNull();
    });

    it('offers the report with the organization report capability', () => {
      canExportOrganizationSummary.set(true);
      fixture.detectChanges();

      expect(section()).not.toBeNull();
      expect(section()?.textContent).toContain('Informe del período de la organización');
    });

    it('takes the report away when the capability is lost', () => {
      canExportOrganizationSummary.set(true);
      fixture.detectChanges();
      canExportOrganizationSummary.set(false);
      fixture.detectChanges();

      expect(section()).toBeNull();
    });
  });
});
