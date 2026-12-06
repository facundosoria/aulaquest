import { HttpResourceRef } from '@angular/common/http';
import { Component, WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MeResponse, TermsOfServiceDocument } from '../../../../core/models/auth.model';
import { ToastService } from '../../../../core/services/toast.service';
import { TermsNoticeSyncService } from '../../../auth/data-access/terms-notice-sync.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { GitLinkService } from '../../../onboarding/data-access/git-link.service';
import { AccountLinksState } from '../../data-access/account-links.state';
import { ProfileService } from '../../data-access/profile.service';
import { NotificationPreferenceKey } from '../../data-access/notification-preferences.service';
import { TermsService } from '../../../auth/data-access/terms.service';
import { PersonalPreferencesService } from '../../../notifications/data-access/services/personal-preferences.service';
import { ProfileIdentityComponent } from '../../ui/profile-identity/profile-identity.component';
import { ProfilePageComponent } from './profile-page.component';
import { beforeEach, describe, expect, it, type Mock, vi } from 'vitest';
import { GenericSwitch } from '@2026-p4-fe/ui';

const personalPreferencesMock = {
  provide: PersonalPreferencesService,
  useValue: {
    createPreferencesResource: () => ({
      value: () => ({
        telegram_linked: false,
        discord_linked: false,
        telegram_categories: [],
        discord_categories: [],
      }),
      isLoading: () => false,
      reload: vi.fn(),
    }),
    getPreferences: () => of({}),
  },
};

/** `TermsAcceptanceComponent`/`TermsHistoryComponent`/`MyTermsHistoryComponent` have their own specs. */
function stubTermsService(): TermsService {
  const emptyPage = { content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 };
  const resource = {
    value: (): TermsOfServiceDocument | undefined => undefined,
    isLoading: (): boolean => true,
    error: (): unknown => undefined,
    hasValue: (): boolean => false,
  };
  const pageResource = {
    value: (): typeof emptyPage => emptyPage,
    isLoading: (): boolean => false,
    error: (): unknown => undefined,
    hasValue: (): boolean => true,
    reload: (): boolean => true,
  };
  return {
    currentTermsResource: (): HttpResourceRef<TermsOfServiceDocument | undefined> =>
      resource as unknown as HttpResourceRef<TermsOfServiceDocument | undefined>,
    versionResource: (): HttpResourceRef<TermsOfServiceDocument | undefined> =>
      resource as unknown as HttpResourceRef<TermsOfServiceDocument | undefined>,
    historyResource: (): unknown => pageResource,
    myHistoryResource: (): unknown => pageResource,
    revokeTerms: (): Observable<void> => of(undefined),
    ownAcceptanceChanges: signal(0),
  } as unknown as TermsService;
}

@Component({ standalone: true, template: '' })
class LoginRouteStub {}

const me: MeResponse = {
  id: 'u-1',
  firstNames: 'Ana',
  lastNames: 'Perez',
  email: 'usuario25@example.com',
  role: 'STUDENT',
  accountStatus: 'ACTIVE',
  mustChangePassword: false,
  firstLogin: false,
  guidedTourCompleted: true,
  emailVerified: true,
};

describe('ProfilePageComponent logout confirmation', () => {
  let fixture: ComponentFixture<ProfilePageComponent>;
  let host: HTMLElement;
  let logoutCalls: number;
  let shellAvatars: (string | null)[];
  let profileMe: Mock<(options?: { quiet?: boolean }) => Observable<MeResponse>>;
  let uploadBanner: Mock<(file: File) => Observable<MeResponse>>;
  let uploadAvatar: Mock<(file: File) => Observable<MeResponse>>;
  let deleteBanner: Mock<() => Observable<void>>;
  let notificationPreferences: {
    get: ReturnType<typeof vi.fn>;
    update: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    logoutCalls = 0;
    shellAvatars = [];
    profileMe = vi.fn(() => of(me));
    uploadAvatar = vi.fn(() => of({ ...me, avatarUrl: 'https://files.example/ana.png' }));
    uploadBanner = vi.fn(() => of({ ...me, bannerUrl: 'https://files.example/banner.jpg' }));
    deleteBanner = vi.fn(() => of(undefined));
    notificationPreferences = {
      get: vi.fn(() => of({ preferences: [] })),
      update: vi.fn(() =>
        of({ preferences: [{ key: 'STAFF_ACCESS_REQUESTED' as const, enabled: false }] }),
      ),
    };

    TestBed.configureTestingModule({
      imports: [ProfilePageComponent],
      providers: [
        provideRouter([{ path: 'login', component: LoginRouteStub }]),
        provideSpanishI18n(),
        {
          provide: ProfileService,
          useValue: {
            me: (options?: { quiet?: boolean }): Observable<MeResponse> => profileMe(options),
            uploadAvatar: (file: File): Observable<MeResponse> => uploadAvatar(file),
            deleteAvatar: (): Observable<void> => of(undefined),
            uploadBanner: (file: File): Observable<MeResponse> => uploadBanner(file),
            deleteBanner: (): Observable<void> => deleteBanner(),
            myEnrollments: (): Observable<never[]> => of([]),
            notificationPreferences: (): Observable<{ preferences: [] }> =>
              (notificationPreferences.get as () => Observable<{ preferences: [] }>)(),
            updateNotificationPreference: (
              key: NotificationPreferenceKey,
              enabled: boolean,
            ): Observable<{ preferences: { key: string; enabled: boolean }[] }> =>
              (
                notificationPreferences.update as (
                  preferenceKey: NotificationPreferenceKey,
                  isEnabled: boolean,
                ) => Observable<{ preferences: { key: string; enabled: boolean }[] }>
              )(key, enabled),
            // The extended profile is not under test here: a resource without a value.
            profileDetailsResource: (): object => ({
              hasValue: (): boolean => false,
              value: (): undefined => undefined,
              set: (): void => undefined,
            }),
          },
        },
        {
          provide: GitLinkService,
          useValue: {
            list: (): Observable<never[]> => of([]),
            takeNotice: (): null => null,
          },
        },
        { provide: TermsService, useValue: stubTermsService() },
        {
          provide: AuthService,
          useValue: {
            logout: (): Observable<void> => {
              logoutCalls += 1;
              return of(undefined);
            },
            setAvatarUrl: (url: string | null): void => {
              shellAvatars.push(url);
            },
          },
        },
        personalPreferencesMock,
      ],
    });

    fixture = TestBed.createComponent(ProfilePageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  function findButton(text: string, root: ParentNode = host): HTMLButtonElement | undefined {
    return Array.from(root.querySelectorAll('button')).find(
      button => button.textContent?.trim() === text,
    );
  }

  it('reads the profile without the global toast, since the page explains a failure itself', () => {
    expect(profileMe).toHaveBeenCalledWith({ quiet: true });
  });

  it('says the profile could not be loaded and reads it again from the retry button', () => {
    const page = fixture.componentInstance as unknown as { retryMe(): void };
    profileMe.mockReturnValueOnce(throwError(() => new Error('server error')));
    page.retryMe();
    fixture.detectChanges();

    const empty = host.querySelector('generic-empty-state');
    expect(empty?.textContent).toContain('No pudimos cargar tu información de perfil');
    // Any failure of /me lands here (500, 403, offline), so the text does not blame the connection.
    expect(empty?.textContent).not.toContain('conexión');

    profileMe.mockClear();
    findButton('Reintentar', empty ?? host)?.click();
    fixture.detectChanges();

    expect(profileMe).toHaveBeenCalledExactlyOnceWith({ quiet: true });
    expect(host.querySelector('generic-empty-state')).toBeNull();
  });

  /** The logout lives in the security tab, so the tests open it first. */
  function openSecurityTab(): void {
    const tab = Array.from(host.querySelectorAll<HTMLElement>('[role="tab"], button')).find(item =>
      item.textContent?.includes('Seguridad y sesión'),
    );
    tab?.click();
    fixture.detectChanges();
  }

  it('hands the /me it read to the Google and backup-email panels instead of letting them read it again', () => {
    const page = fixture.componentInstance as unknown as { retryMe(): void };
    profileMe.mockReturnValueOnce(
      of({
        ...me,
        secondaryEmail: 'usuario112@example.com',
        googleLinked: true,
        googleEmail: 'usuario112@example.com',
      }),
    );
    page.retryMe();
    fixture.detectChanges();
    profileMe.mockClear();

    openSecurityTab();

    const links = TestBed.inject(AccountLinksState);
    expect(links.secondaryEmail()).toBe('usuario112@example.com');
    expect(links.googleLinked()).toBe(true);
    expect(links.googleEmail()).toBe('usuario112@example.com');
    expect(profileMe).not.toHaveBeenCalled();
  });

  function clickButton(text: string): void {
    findButton(text)?.click();
    fixture.detectChanges();
  }

  it('opens the crop dialog instead of uploading right away when a photo is picked', () => {
    const page = fixture.componentInstance as unknown as {
      changePhoto(file: File): void;
      photoDraft(): File | null;
    };
    const file = new File(['x'], 'ana.png', { type: 'image/png' });

    page.changePhoto(file);

    expect(page.photoDraft()).toBe(file);
    expect(shellAvatars).toEqual([]);
  });

  it('tells the shell about the photo it uploads and removes', () => {
    const page = fixture.componentInstance as unknown as {
      applyPhoto(file: File): void;
      removePhoto(): void;
    };

    page.applyPhoto(new File(['x'], 'ana.png', { type: 'image/png' }));
    page.removePhoto();

    expect(shellAvatars).toEqual(['https://files.example/ana.png', null]);
  });

  it('keeps the photo editor open when the upload fails and closes it after a retry', () => {
    const page = fixture.componentInstance as unknown as {
      changePhoto(file: File): void;
      applyPhoto(file: File): void;
      photoDraft(): File | null;
      photoUploadError(): string | null;
    };
    const source = new File(['source'], 'source.png', { type: 'image/png' });
    const cropped = new File(['cropped'], 'avatar.jpg', { type: 'image/jpeg' });
    uploadAvatar.mockReturnValueOnce(throwError(() => new Error('storage unavailable')));

    page.changePhoto(source);
    page.applyPhoto(cropped);
    expect(page.photoDraft()).toBe(source);
    expect(page.photoUploadError()).not.toBeNull();
    expect(shellAvatars).toEqual([]);

    page.applyPhoto(cropped);
    expect(page.photoDraft()).toBeNull();
    expect(page.photoUploadError()).toBeNull();
    expect(shellAvatars).toEqual(['https://files.example/ana.png']);
  });

  it('drops the photo draft and its upload error when the editor is cancelled', () => {
    const page = fixture.componentInstance as unknown as {
      changePhoto(file: File): void;
      applyPhoto(file: File): void;
      cancelPhotoAdjust(): void;
      photoDraft(): File | null;
      photoUploadError(): string | null;
    };
    uploadAvatar.mockReturnValueOnce(throwError(() => new Error('storage unavailable')));
    page.changePhoto(new File(['source'], 'source.png', { type: 'image/png' }));
    page.applyPhoto(new File(['cropped'], 'avatar.jpg', { type: 'image/jpeg' }));

    page.cancelPhotoAdjust();

    expect(page.photoDraft()).toBeNull();
    expect(page.photoUploadError()).toBeNull();
  });

  it('discards a pending photo draft when the photo is removed', () => {
    const page = fixture.componentInstance as unknown as {
      changePhoto(file: File): void;
      removePhoto(): void;
      photoDraft(): File | null;
    };
    page.changePhoto(new File(['source'], 'source.png', { type: 'image/png' }));

    page.removePhoto();

    expect(page.photoDraft()).toBeNull();
  });

  it('follows the tab of the URL when a link changes it while the profile is already open', async () => {
    const page = fixture.componentInstance as unknown as { activeTab(): string };
    expect(page.activeTab()).toBe('account');

    await TestBed.inject(Router).navigate([], { queryParams: { tab: 'appearance' } });
    fixture.detectChanges();

    expect(page.activeTab()).toBe('appearance');
  });

  it('opens the connections tab from the URL, with the linked providers in it and no longer in the account tab', async () => {
    const page = fixture.componentInstance as unknown as { activeTab(): string };
    expect(host.textContent).not.toContain('Proveedores vinculados');

    await TestBed.inject(Router).navigate([], { queryParams: { tab: 'connections' } });
    fixture.detectChanges();

    expect(page.activeTab()).toBe('connections');
    expect(host.querySelector('[data-tab-id="connections"]')?.textContent).toContain('Conexiones');
    expect(host.querySelector('#profile-providers-title')?.textContent).toContain(
      'Proveedores vinculados',
    );
  });

  it('reports a rejected photo as a toast instead of an inline message', () => {
    const toastError = vi.spyOn(TestBed.inject(ToastService), 'error');
    const page = fixture.componentInstance as unknown as { changePhoto(file: File): void };

    page.changePhoto(new File(['x'], 'notes.pdf', { type: 'application/pdf' }));
    fixture.detectChanges();

    expect(toastError).toHaveBeenCalledTimes(1);
    expect(String(toastError.mock.calls[0][0])).toContain('JPG, PNG o WebP');
  });

  it('keeps the banner editor open when the upload fails and closes it after a retry', () => {
    const page = fixture.componentInstance as unknown as {
      changeBanner(file: File): void;
      applyBanner(file: File): void;
      bannerDraft(): File | null;
      bannerError(): string | null;
      bannerUploadError(): string | null;
    };
    const source = new File(['source'], 'source.png', { type: 'image/png' });
    const cropped = new File(['cropped'], 'banner.jpg', { type: 'image/jpeg' });
    uploadBanner.mockReturnValueOnce(throwError(() => new Error('storage unavailable')));

    page.changeBanner(source);
    page.applyBanner(cropped);
    expect(page.bannerDraft()).toBe(source);
    expect(page.bannerError()).toBeNull();
    expect(page.bannerUploadError()).not.toBeNull();

    page.applyBanner(cropped);
    expect(page.bannerDraft()).toBeNull();
    expect(page.bannerUploadError()).toBeNull();
  });

  it('clears an upload error when the banner editor is cancelled', () => {
    const page = fixture.componentInstance as unknown as {
      changeBanner(file: File): void;
      applyBanner(file: File): void;
      cancelBannerAdjust(): void;
      bannerDraft(): File | null;
      bannerUploadError(): string | null;
    };
    const source = new File(['source'], 'source.png', { type: 'image/png' });
    uploadBanner.mockReturnValueOnce(throwError(() => new Error('storage unavailable')));
    page.changeBanner(source);
    page.applyBanner(new File(['cropped'], 'banner.jpg', { type: 'image/jpeg' }));

    page.cancelBannerAdjust();

    expect(page.bannerDraft()).toBeNull();
    expect(page.bannerUploadError()).toBeNull();
  });

  it('keeps the banner removed locally without starting a stale refresh', () => {
    const page = fixture.componentInstance as unknown as {
      removeBanner(): void;
      me(): MeResponse | null | undefined;
      bannerError(): string | null;
    };
    (fixture.componentInstance as unknown as { me: { set(value: MeResponse): void } }).me.set({
      ...me,
      bannerUrl: 'https://files.example/old-banner.jpg',
    });

    page.removeBanner();

    expect(page.me()?.bannerUrl).toBeNull();
    expect(page.bannerError()).toBeNull();
    expect(profileMe).toHaveBeenCalledTimes(1);
  });

  it('asks for confirmation before removing the banner', () => {
    const identity = fixture.debugElement.query(By.directive(ProfileIdentityComponent))
      .componentInstance as ProfileIdentityComponent;
    identity.bannerRemove.emit();
    fixture.detectChanges();

    expect(host.querySelector('[role="alertdialog"]')).not.toBeNull();
    expect(deleteBanner).not.toHaveBeenCalled();

    Array.from(host.querySelectorAll('[role="alertdialog"] button'))
      .find(button => button.textContent?.trim() === 'Quitar banner')
      ?.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    fixture.detectChanges();

    expect(deleteBanner).toHaveBeenCalledTimes(1);
  });

  it('asks for confirmation before removing the profile photo', () => {
    const identity = fixture.debugElement.query(By.directive(ProfileIdentityComponent))
      .componentInstance as ProfileIdentityComponent;
    identity.photoRemove.emit();
    fixture.detectChanges();

    const dialog = host.querySelector('[role="alertdialog"]');
    expect(dialog?.textContent).toContain('¿Quitar tu foto de perfil?');
  });

  it('asks for confirmation and keeps the session when cancelled', () => {
    openSecurityTab();
    clickButton('Cerrar sesión');

    expect(host.querySelector('[role="alertdialog"]')).not.toBeNull();
    expect(logoutCalls).toBe(0);

    clickButton('Cancelar');

    expect(logoutCalls).toBe(0);
    expect(host.querySelector('[role="alertdialog"]')).toBeNull();
  });

  it('logs out only after the confirmation', () => {
    openSecurityTab();
    clickButton('Cerrar sesión');

    const dialog = host.querySelector('[role="alertdialog"]');
    if (!dialog) {
      throw new Error('confirmation dialog was not opened');
    }
    findButton('Cerrar sesión', dialog)?.click();
    fixture.detectChanges();

    expect(logoutCalls).toBe(1);
  });

  it('returns to the login of the organization after logging out', () => {
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'url', 'get').mockReturnValue('/o/uba/profile');
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    openSecurityTab();
    clickButton('Cerrar sesión');

    const dialog = host.querySelector('[role="alertdialog"]');
    findButton('Cerrar sesión', dialog ?? host)?.click();

    expect(navigate).toHaveBeenCalledWith('/o/uba/login');
  });

  describe('dyslexia switch', () => {
    // The mode writes to <html> and localStorage, which outlive the fixture.
    afterEach(() => {
      document.documentElement.removeAttribute('data-dyslexia');
      localStorage.removeItem('tpi-dyslexia-mode');
      document.documentElement.removeAttribute('data-vision');
      localStorage.removeItem('tpi-vision');
    });

    it('turns the dyslexia font on and off from the appearance tab', () => {
      const tab = Array.from(host.querySelectorAll<HTMLElement>('[role="tab"], button')).find(
        item => item.textContent?.includes('Apariencia y color'),
      );
      if (!tab) throw new Error('Appearance tab not found');
      tab.click();
      fixture.detectChanges();

      const dyslexiaSwitch = fixture.debugElement.query(
        By.css('generic-switch[data-testid="dyslexia-switch"]'),
      );
      if (!dyslexiaSwitch) throw new Error('Dyslexia switch not found');
      expect((dyslexiaSwitch.nativeElement as HTMLElement).textContent).toContain('Modo dislexia');

      dyslexiaSwitch.triggerEventHandler('checkedChange', true);
      fixture.detectChanges();
      expect(document.documentElement.getAttribute('data-dyslexia')).toBe('on');
      expect((dyslexiaSwitch.componentInstance as GenericSwitch).checked()).toBe(true);

      dyslexiaSwitch.triggerEventHandler('checkedChange', false);
      fixture.detectChanges();
      expect(document.documentElement.hasAttribute('data-dyslexia')).toBe(false);
    });

    it('pairs the colorblind and dyslexia switches with their contextual help', () => {
      const tab = Array.from(host.querySelectorAll<HTMLElement>('[role="tab"], button')).find(
        item => item.textContent?.includes('Apariencia y color'),
      );
      if (!tab) throw new Error('Appearance tab not found');
      tab.click();
      fixture.detectChanges();

      const switchRows = Array.from(host.querySelectorAll<HTMLElement>('.switch-row'));
      expect(switchRows.length).toBe(2);
      expect(switchRows[0].querySelector('generic-switch')?.getAttribute('data-testid')).toBe(
        'colorblind-switch',
      );
      expect(switchRows[1].querySelector('generic-switch')?.getAttribute('data-testid')).toBe(
        'dyslexia-switch',
      );

      const colorblindSwitch = fixture.debugElement.query(
        By.css('generic-switch[data-testid="colorblind-switch"]'),
      );
      if (!colorblindSwitch) throw new Error('Colorblind switch not found');
      colorblindSwitch.triggerEventHandler('checkedChange', true);
      fixture.detectChanges();
      expect(document.documentElement.getAttribute('data-vision')).toBe('colorblind');
      expect(host.textContent).toContain(
        'Con el modo daltonismo activo se usa el acento por defecto.',
      );

      const topics = fixture.debugElement
        .queryAll(By.directive(HelpHintComponent))
        .map(hint => (hint.componentInstance as HelpHintComponent).topic()!.id);
      expect(topics).toEqual(['colorblind', 'dyslexia']);

      colorblindSwitch.triggerEventHandler('checkedChange', false);
      fixture.detectChanges();
      expect(document.documentElement.hasAttribute('data-vision')).toBe(false);
    });
  });
});

/** The "Próxima versión" callout: read/accept/dismiss a SCHEDULED version ahead of its effective date. */
describe('ProfilePageComponent upcoming terms notice', () => {
  let fixture: ComponentFixture<ProfilePageComponent>;
  let host: HTMLElement;
  let acceptTerms: Mock<(versionCode: string) => Observable<void>>;
  let dismissTermsNotice: Mock<(versionCode?: string) => Observable<void>>;
  let withdrawPreAcceptance: Mock<() => Observable<void>>;
  let profileMe: Mock<() => Observable<MeResponse>>;
  let patchClaims: Mock<(claims: unknown) => void>;
  let termsCheck: Mock<(options?: { own?: boolean }) => void>;
  let termsNoticePending: WritableSignal<boolean>;
  let serverChanges: WritableSignal<number>;
  let reloadCurrentTerms: Mock<() => void>;
  let reloadUpcomingDoc: Mock<() => void>;

  const upcomingSummary = {
    versionCode: 'v2',
    effectiveFrom: '2026-06-01T00:00:00Z',
    enforcementDate: null,
    changeSummary: 'Resumen de la próxima versión.',
    sections: { STUDENT: '', PROFESSOR: '', GESTOR: '', ADMIN: '' },
  };

  const currentDoc: TermsOfServiceDocument = {
    versionCode: 'v1',
    effectiveFrom: '2025-01-01T00:00:00Z',
    enforcementDate: null,
    changeSummary: 'Resumen vigente.',
    sections: { STUDENT: 'Texto vigente', PROFESSOR: '', GESTOR: '', ADMIN: '' },
    upcoming: upcomingSummary,
  };

  const fullUpcomingDoc: TermsOfServiceDocument = {
    ...upcomingSummary,
    sections: { ...upcomingSummary.sections, STUDENT: 'Texto completo de la próxima versión.' },
    upcoming: null,
  };

  function emptyPageResource(): object {
    return {
      reload: () => true,
      value: () => ({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 }),
      isLoading: () => false,
      error: () => undefined,
      hasValue: () => true,
    };
  }

  function createFixture(meResponse: MeResponse): void {
    acceptTerms = vi.fn(() => of(undefined));
    dismissTermsNotice = vi.fn(() => of(undefined));
    withdrawPreAcceptance = vi.fn(() => of(undefined));
    profileMe = vi.fn(() => of(meResponse));
    patchClaims = vi.fn();
    termsCheck = vi.fn();
    termsNoticePending = signal(true);
    serverChanges = signal(0);
    reloadCurrentTerms = vi.fn();
    reloadUpcomingDoc = vi.fn();

    const currentResource = {
      value: (): TermsOfServiceDocument => currentDoc,
      isLoading: (): boolean => false,
      error: (): unknown => undefined,
      reload: (): void => reloadCurrentTerms(),
    };
    const upcomingResource = {
      value: (): TermsOfServiceDocument => fullUpcomingDoc,
      isLoading: (): boolean => false,
      error: (): unknown => undefined,
      hasValue: (): boolean => true,
      reload: (): void => reloadUpcomingDoc(),
    };

    TestBed.configureTestingModule({
      imports: [ProfilePageComponent],
      providers: [
        provideRouter([{ path: 'login', component: LoginRouteStub }]),
        provideSpanishI18n(),
        {
          provide: ProfileService,
          useValue: {
            me: (): Observable<MeResponse> => profileMe(),
            myEnrollments: (): Observable<never[]> => of([]),
            notificationPreferences: (): Observable<{ preferences: [] }> => of({ preferences: [] }),
            updateNotificationPreference: (): Observable<{ preferences: [] }> =>
              of({ preferences: [] }),
            profileDetailsResource: (): object => ({
              hasValue: (): boolean => false,
              value: (): undefined => undefined,
              set: (): void => undefined,
            }),
          },
        },
        {
          provide: GitLinkService,
          useValue: { list: (): Observable<never[]> => of([]), takeNotice: (): null => null },
        },
        {
          provide: TermsService,
          useValue: {
            currentTermsResource: (): unknown => currentResource,
            versionResource: (): unknown => upcomingResource,
            historyResource: (): unknown => emptyPageResource(),
            myHistoryResource: (): unknown => emptyPageResource(),
            acceptTerms: (versionCode: string): Observable<void> => acceptTerms(versionCode),
            dismissTermsNotice: (versionCode?: string): Observable<void> =>
              dismissTermsNotice(versionCode),
            withdrawPreAcceptance: (): Observable<void> => withdrawPreAcceptance(),
            revokeTerms: (): Observable<void> => of(undefined),
            ownAcceptanceChanges: signal(0),
          } as unknown as TermsService,
        },
        {
          provide: TermsNoticeSyncService,
          useValue: {
            serverChanges,
            check: (options?: { own?: boolean }): void => termsCheck(options),
          },
        },
        {
          provide: TokenStoreService,
          useValue: {
            termsNoticePending,
            patchClaims: (claims: unknown): void => patchClaims(claims),
            // PermissionsService reads these; no session claims in this spec.
            hasAnyRole: (): boolean => false,
            isAdmin: (): boolean => false,
            organizationId: (): string | null => 'org-1',
            organizationSlug: (): string | null => 'tup',
          },
        },
        {
          provide: AuthService,
          useValue: {
            logout: (): Observable<void> => of(undefined),
            setAvatarUrl: (): void => undefined,
          },
        },
        personalPreferencesMock,
      ],
    });

    fixture = TestBed.createComponent(ProfilePageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  function openSecurityTab(): void {
    const tab = Array.from(host.querySelectorAll<HTMLElement>('[role="tab"], button')).find(item =>
      item.textContent?.includes('Seguridad y sesión'),
    );
    tab?.click();
    fixture.detectChanges();
  }

  /** Opens the upcoming version's text, where accepting and withdrawing live. */
  function readUpcoming(): void {
    findButton('Leer')?.click();
    fixture.detectChanges();
  }

  function findButton(text: string, root: ParentNode = host): HTMLButtonElement | undefined {
    return Array.from(root.querySelectorAll('button')).find(
      button => button.textContent?.trim() === text,
    );
  }

  it('does not claim the acceptance is still in effect when the withdrawal request fails', () => {
    createFixture(me);
    const toastError = vi.spyOn(TestBed.inject(ToastService), 'error');
    vi.spyOn(TestBed.inject(TermsService), 'revokeTerms').mockReturnValue(
      throwError(() => new Error('timeout')),
    );

    (fixture.componentInstance as unknown as { confirmRevoke(): void }).confirmRevoke();

    expect(toastError).toHaveBeenCalledTimes(1);
    const text = String(toastError.mock.calls[0][0]);
    expect(text).toContain('No pudimos confirmar si se registró el retiro');
    expect(text).not.toContain('sigue vigente');
  });

  it('reads the terms and the caller again when the shell sees the server changed, no reload needed', () => {
    createFixture(me);
    openSecurityTab();
    const meCalls = profileMe.mock.calls.length;

    expect(reloadCurrentTerms).not.toHaveBeenCalled();

    serverChanges.set(1);
    fixture.detectChanges();

    expect(reloadCurrentTerms).toHaveBeenCalledTimes(1);
    // The expanded text of a relaunched code must not stay the old one.
    expect(reloadUpcomingDoc).toHaveBeenCalledTimes(1);
    expect(profileMe.mock.calls.length).toBeGreaterThan(meCalls);
  });

  describe('a version in force that the caller had not accepted', () => {
    const accepted = { ...me, termsVersion: 'v0' };

    /** Opens the current version's drawer from the "Versiones" list. */
    function openCurrentVersion(): Element | null {
      const history = host.querySelector('app-terms-history');
      history?.querySelector<HTMLButtonElement>('.version-link')?.click();
      fixture.detectChanges();
      return history;
    }

    it('shows no banner about it: reading and accepting live in its own drawer', () => {
      createFixture(accepted);
      openSecurityTab();

      expect(host.textContent).not.toContain('Nueva versión vigente');
      expect(findButton('Entendido')).toBeUndefined();
      expect(findButton('Aceptar ahora')).toBeUndefined();
    });

    it('counts opening it as seeing it, and lets the server decide the dots', () => {
      createFixture(accepted);
      openSecurityTab();
      expect(dismissTermsNotice).not.toHaveBeenCalled();

      openCurrentVersion();

      expect(dismissTermsNotice).toHaveBeenCalledWith('v1');
      expect(termsCheck).toHaveBeenCalledWith({ own: true });
    });

    it('does not mark it again when the caller already saw it', () => {
      createFixture({ ...accepted, termsLastSeenVersion: 'v1' });
      openSecurityTab();

      openCurrentVersion();

      expect(dismissTermsNotice).not.toHaveBeenCalled();
    });

    it('offers accepting it inside its drawer, at any time, and closes the drawer', () => {
      createFixture(accepted);
      openSecurityTab();
      const history = openCurrentVersion();

      findButton('Aceptar ahora', history ?? host)?.click();
      fixture.detectChanges();

      expect(acceptTerms).toHaveBeenCalledWith('v1');
      expect(termsCheck).toHaveBeenCalledWith({ own: true });
      expect(history?.querySelector('generic-drawer')).toBeNull();
    });

    it('offers it even when the version has a deadline, next to the grace notice', () => {
      currentDoc.enforcementDate = '2099-01-01T00:00:00Z';
      try {
        createFixture(accepted);
        openSecurityTab();
        const history = openCurrentVersion();

        expect(findButton('Aceptar ahora', history ?? host)).toBeTruthy();
      } finally {
        currentDoc.enforcementDate = null;
      }
    });

    it('offers nothing to accept once the caller has this very version', () => {
      createFixture({ ...me, termsVersion: 'v1' });
      openSecurityTab();
      const history = openCurrentVersion();

      expect(findButton('Aceptar ahora', history ?? host)).toBeUndefined();
    });
  });

  it('says in the title when the upcoming version takes effect', () => {
    createFixture(me);
    openSecurityTab();

    const title = host.querySelector('generic-callout[tone="info"]')?.textContent ?? '';
    expect(title).toContain('Próxima versión (v2): entra en vigencia el 01/06/2026');
    expect(title).not.toContain('aceptala antes');
  });

  it('also names the acceptance deadline when it differs from the effective date', () => {
    currentDoc.upcoming = { ...upcomingSummary, enforcementDate: '2026-07-15T00:00:00Z' };
    try {
      createFixture(me);
      openSecurityTab();

      expect(host.textContent).toContain(
        'Próxima versión (v2): vigente desde el 01/06/2026 · aceptala antes del 15/07/2026',
      );
    } finally {
      currentDoc.upcoming = upcomingSummary;
    }
  });

  it('keeps the plain title when the deadline falls on the effective date', () => {
    currentDoc.upcoming = { ...upcomingSummary, enforcementDate: '2026-06-01T00:00:00Z' };
    try {
      createFixture(me);
      openSecurityTab();

      expect(host.textContent).toContain('Próxima versión (v2): entra en vigencia el 01/06/2026');
      expect(host.textContent).not.toContain('aceptala antes');
    } finally {
      currentDoc.upcoming = upcomingSummary;
    }
  });

  it('keeps the change summary out of the banner until the caller taps "Leer"', () => {
    createFixture(me);
    openSecurityTab();

    expect(host.textContent).not.toContain('Resumen de la próxima versión.');

    findButton('Leer')?.click();
    fixture.detectChanges();

    expect(host.querySelector('.upcoming-summary')?.textContent).toContain(
      'Resumen de la próxima versión.',
    );
  });

  it('says outright that a version with no deadline does not have to be accepted', () => {
    createFixture(me);
    openSecurityTab();

    expect(host.textContent).toContain('Aceptarla es opcional');
    expect(host.textContent).not.toContain('vas a tener que aceptarla');
  });

  it('says outright that a version with a deadline has to be accepted by then', () => {
    currentDoc.upcoming = { ...upcomingSummary, enforcementDate: '2026-07-15T00:00:00Z' };
    try {
      createFixture(me);
      openSecurityTab();

      expect(host.textContent).toContain('tenés que aceptarla');
      expect(host.textContent).toContain('15/07/2026');
      expect(host.textContent).not.toContain('Aceptarla es opcional');
    } finally {
      currentDoc.upcoming = upcomingSummary;
    }
  });

  it('opens "Leer" in a drawer of its own instead of unfolding the banner', () => {
    createFixture(me);
    openSecurityTab();
    expect(
      host.querySelector('app-profile-page generic-drawer .upcoming-text, .upcoming-text'),
    ).toBeNull();

    findButton('Leer')?.click();
    fixture.detectChanges();

    // The page has other drawers (the password one): this is the one holding the text.
    const drawer = host.querySelector('.upcoming-text')?.closest('generic-drawer');
    expect(drawer?.textContent).toContain('Versión v2');
    expect(drawer?.textContent).toContain('Texto completo de la próxima versión.');
    // The banner itself stays as short as before.
    expect(host.querySelector('generic-callout .upcoming-text')).toBeNull();
  });

  it('reads the upcoming version like the others: one flow of text, then "Aceptar ahora" beside "Cerrar"', () => {
    createFixture(me);
    openSecurityTab();
    readUpcoming();

    const drawer = host.querySelector('.upcoming-text')?.closest('generic-drawer');
    const footer = Array.from(drawer?.querySelectorAll('.confirm-actions button') ?? []);
    // The action sits left of "Cerrar", like withdrawing does.
    expect(footer.map(button => button.textContent?.trim())).toEqual(['Aceptar ahora', 'Cerrar']);
    expect(drawer?.querySelector('.upcoming-text')?.getAttribute('style') ?? '').not.toContain(
      'overflow',
    );
  });

  it('calls the action "Aceptar ahora" whether or not the version will block', () => {
    createFixture(me);
    openSecurityTab();
    readUpcoming();
    expect(findButton('Aceptar ahora')).toBeTruthy();
    TestBed.resetTestingModule();

    currentDoc.upcoming = { ...upcomingSummary, enforcementDate: '2026-07-15T00:00:00Z' };
    try {
      createFixture(me);
      openSecurityTab();
      readUpcoming();
      expect(findButton('Aceptar ahora')).toBeTruthy();
    } finally {
      currentDoc.upcoming = upcomingSummary;
    }
  });

  it('shows read/accept/dismiss actions for the upcoming version', () => {
    createFixture(me);
    openSecurityTab();

    expect(findButton('Leer')).toBeTruthy();
    expect(findButton('Ignorar por ahora')).toBeTruthy();
    // Accepting sits with the text, so it only shows once the caller opens it.
    expect(findButton('Aceptar ahora')).toBeFalsy();

    readUpcoming();

    expect(findButton('Aceptar ahora')).toBeTruthy();
  });

  it('expands the full text of the upcoming version, for the caller\'s own role, on "Leer"', () => {
    createFixture(me);
    openSecurityTab();

    findButton('Leer')?.click();
    fixture.detectChanges();

    expect(host.textContent).toContain('Texto completo de la próxima versión.');
  });

  it('closes the drawer after accepting', () => {
    createFixture(me);
    openSecurityTab();
    readUpcoming();
    expect(host.querySelector('.upcoming-text')).not.toBeNull();

    findButton('Aceptar ahora')?.click();
    fixture.detectChanges();

    expect(host.querySelector('.upcoming-text')).toBeNull();
    expect(host.querySelector('.upcoming-summary')).toBeNull();
  });

  it('folds the text away after withdrawing an early acceptance', () => {
    createFixture({ ...me, preAcceptedTermsVersion: 'v2' });
    openSecurityTab();
    readUpcoming();
    expect(host.querySelector('.upcoming-text')).not.toBeNull();

    findButton('Retirar mi aceptación')?.click();
    fixture.detectChanges();
    Array.from(host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'))
      .find(button => button.textContent?.trim() === 'Retirar mi aceptación')
      ?.click();
    fixture.detectChanges();

    expect(host.querySelector('.upcoming-text')).toBeNull();
  });

  it('accepts the upcoming version ahead of time and refreshes /me', () => {
    createFixture(me);
    openSecurityTab();
    readUpcoming();
    const callsBeforeAccepting = profileMe.mock.calls.length;

    findButton('Aceptar ahora')?.click();
    fixture.detectChanges();

    expect(acceptTerms).toHaveBeenCalledWith('v2');
    expect(profileMe.mock.calls.length).toBeGreaterThan(callsBeforeAccepting);
  });

  it("dismisses the upcoming version's notice without formally accepting it", () => {
    createFixture(me);
    openSecurityTab();

    findButton('Ignorar por ahora')?.click();
    fixture.detectChanges();

    expect(dismissTermsNotice).toHaveBeenCalledWith('v2');
    expect(host.textContent).toContain('Marcada como vista.');
  });

  it('keeps the upcoming notice dismissed on a fresh load when /me already reports it', () => {
    createFixture({ ...me, termsLastSeenVersion: 'v2' });
    openSecurityTab();

    expect(host.textContent).toContain('Marcada como vista.');
    expect(findButton('Ignorar por ahora')).toBeFalsy();
  });

  it('still lets the caller read and accept the upcoming version after dismissing it', () => {
    createFixture({ ...me, termsLastSeenVersion: 'v2' });
    openSecurityTab();

    expect(findButton('Leer')).toBeTruthy();
    expect(findButton('Ignorar por ahora')).toBeFalsy();

    readUpcoming();

    expect(findButton('Aceptar ahora')).toBeTruthy();

    findButton('Aceptar ahora')?.click();
    fixture.detectChanges();

    expect(acceptTerms).toHaveBeenCalledWith('v2');
  });

  // The server knows what else is still pending, so the dots follow its answer instead of being forced.
  it('lets the server decide the dots after the notice is dismissed', () => {
    createFixture(me);
    openSecurityTab();

    findButton('Ignorar por ahora')?.click();

    expect(termsCheck).toHaveBeenCalledWith({ own: true });
    expect(patchClaims).not.toHaveBeenCalledWith({ newerTermsAvailable: false });
  });

  it('lets the server decide the dots after the upcoming version is accepted', () => {
    createFixture(me);
    openSecurityTab();
    readUpcoming();

    findButton('Aceptar ahora')?.click();

    expect(termsCheck).toHaveBeenCalledWith({ own: true });
    expect(patchClaims).not.toHaveBeenCalledWith({ newerTermsAvailable: false });
  });

  it('lets the server decide the dots after an early acceptance is withdrawn', () => {
    createFixture({ ...me, preAcceptedTermsVersion: 'v2' });
    openSecurityTab();
    readUpcoming();

    findButton('Retirar mi aceptación')?.click();
    fixture.detectChanges();
    Array.from(host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'))
      .find(button => button.textContent?.trim() === 'Retirar mi aceptación')
      ?.click();

    expect(termsCheck).toHaveBeenCalledWith({ own: true });
  });

  it('tells assistive technology about the news through the security tab itself', () => {
    createFixture(me);
    openSecurityTab();
    fixture.detectChanges();

    const tab = host.querySelector('[data-tab-id="security"]');
    const hint = host.querySelector('#profile-terms-news');
    expect(hint?.textContent).toContain('Hay novedades en los Términos y Condiciones');
    expect(tab?.getAttribute('aria-describedby')).toBe('profile-terms-news');

    termsNoticePending.set(false);
    fixture.detectChanges();

    expect(host.querySelector('#profile-terms-news')).toBeNull();
    expect(host.querySelector('[data-tab-id="security"]')?.hasAttribute('aria-describedby')).toBe(
      false,
    );
  });

  it('flags the security tab and the terms card while a notice is pending, and only then', () => {
    createFixture(me);
    openSecurityTab();

    expect(host.querySelector('generic-tabs.terms-pending')).not.toBeNull();
    expect(host.querySelector('#profile-terms-title app-notice-dot')).not.toBeNull();

    termsNoticePending.set(false);
    fixture.detectChanges();

    expect(host.querySelector('generic-tabs.terms-pending')).toBeNull();
    expect(host.querySelector('#profile-terms-title app-notice-dot')).toBeNull();
  });

  it('lists the current version first in "Versiones", with its withdraw button on the same row and no drawer open', () => {
    createFixture(me);
    openSecurityTab();

    const history = host.querySelector('app-terms-history');
    const rows = Array.from(history?.querySelectorAll('.srow') ?? []);

    expect(rows[0]?.textContent).toContain('Versión v1 (vigente)');
    expect(history?.querySelector('generic-drawer')).toBeNull();
    expect(findButton('Retirar mi aceptación', rows[0] as HTMLElement)).toBeDefined();
  });

  it('withdraws the current acceptance from the current version drawer, closing it first', () => {
    createFixture(me);
    openSecurityTab();
    const history = host.querySelector('app-terms-history');

    history?.querySelector<HTMLButtonElement>('.version-link')?.click();
    fixture.detectChanges();
    expect(history?.querySelector('generic-drawer')?.textContent).toContain('Texto vigente');

    findButton('Retirar mi aceptación', history?.querySelector('generic-drawer') ?? host)?.click();
    fixture.detectChanges();

    expect(history?.querySelector('generic-drawer')).toBeNull();
    expect(host.textContent).toContain('Retirar mi aceptación');
    expect(host.querySelector('generic-modal')).not.toBeNull();
  });

  it('shows "already accepted" with a Leer button and a withdraw button once accepted', () => {
    createFixture({ ...me, preAcceptedTermsVersion: 'v2' });
    openSecurityTab();

    expect(host.textContent).toContain('Ya aceptaste esta versión');
    expect(findButton('Aceptar ahora')).toBeFalsy();
    expect(findButton('Leer')).toBeTruthy();

    // The withdraw button sits with the text of the version, so it shows once that is open.
    readUpcoming();
    expect(findButton('Retirar mi aceptación')).toBeTruthy();
  });

  it('can still read the full text after accepting the upcoming version early', () => {
    createFixture({ ...me, preAcceptedTermsVersion: 'v2' });
    openSecurityTab();

    findButton('Leer')?.click();
    fixture.detectChanges();

    expect(host.textContent).toContain('Texto completo de la próxima versión.');
  });

  it('keeps the early acceptance when the withdraw confirmation is cancelled', () => {
    createFixture({ ...me, preAcceptedTermsVersion: 'v2' });
    openSecurityTab();
    readUpcoming();

    findButton('Retirar mi aceptación')?.click();
    fixture.detectChanges();
    const cancel = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'),
    ).find(button => button.textContent?.trim() === 'Cancelar');
    cancel?.click();
    fixture.detectChanges();

    expect(cancel).toBeTruthy();
    expect(withdrawPreAcceptance).not.toHaveBeenCalled();
  });

  it('withdraws the early acceptance after confirming, refreshing /me without ending the session', () => {
    createFixture({ ...me, preAcceptedTermsVersion: 'v2' });
    openSecurityTab();
    readUpcoming();
    const callsBeforeWithdrawing = profileMe.mock.calls.length;

    findButton('Retirar mi aceptación')?.click();
    fixture.detectChanges();
    expect(withdrawPreAcceptance).not.toHaveBeenCalled();

    const confirm = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'),
    ).find(button => button.textContent?.trim() === 'Retirar mi aceptación');
    confirm?.click();
    fixture.detectChanges();

    expect(withdrawPreAcceptance).toHaveBeenCalled();
    expect(profileMe.mock.calls.length).toBeGreaterThan(callsBeforeWithdrawing);
  });
});

/** The cancelled-launch notice (DEC-T24): tells a user a scheduled version isn't coming after all. */
describe('ProfilePageComponent cancelled launch notice', () => {
  let fixture: ComponentFixture<ProfilePageComponent>;
  let host: HTMLElement;
  let dismissCancelledTermsNotice: Mock<(versionCode: string) => Observable<void>>;
  let termsCheck: Mock<(options?: { own?: boolean }) => void>;

  function findButton(text: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(
      button => button.textContent?.trim() === text,
    );
  }

  function createFixture(
    meResponse: MeResponse,
    options: {
      dismissFails?: boolean;
      current?: TermsOfServiceDocument;
      currentFails?: boolean;
      reloadCurrent?: () => boolean;
    } = {},
  ): void {
    termsCheck = vi.fn();
    dismissCancelledTermsNotice = vi.fn(() =>
      options.dismissFails ? throwError(() => new Error('boom')) : of(undefined),
    );
    const termsStub = stubTermsService() as unknown as Record<string, unknown>;
    if (options.current) {
      const current = options.current;
      termsStub['currentTermsResource'] = (): unknown => ({
        value: (): TermsOfServiceDocument => current,
        isLoading: (): boolean => false,
        error: (): unknown => undefined,
      });
    }
    if (options.currentFails) {
      // The service hands out a resource whose value() never throws: undefined while in error.
      termsStub['currentTermsResource'] = (): unknown => ({
        value: (): undefined => undefined,
        isLoading: (): boolean => false,
        error: (): unknown => new Error('terms unavailable'),
        reload: options.reloadCurrent ?? ((): boolean => true),
      });
    }

    TestBed.configureTestingModule({
      imports: [ProfilePageComponent],
      providers: [
        provideRouter([{ path: 'login', component: LoginRouteStub }]),
        provideSpanishI18n(),
        {
          provide: ProfileService,
          useValue: {
            me: (): Observable<MeResponse> => of(meResponse),
            myEnrollments: (): Observable<never[]> => of([]),
            notificationPreferences: (): Observable<{ preferences: [] }> => of({ preferences: [] }),
            updateNotificationPreference: (): Observable<{ preferences: [] }> =>
              of({ preferences: [] }),
            profileDetailsResource: (): object => ({
              hasValue: (): boolean => false,
              value: (): undefined => undefined,
              set: (): void => undefined,
            }),
          },
        },
        {
          provide: GitLinkService,
          useValue: { list: (): Observable<never[]> => of([]), takeNotice: (): null => null },
        },
        {
          provide: TermsService,
          useValue: {
            ...termsStub,
            dismissCancelledTermsNotice: (versionCode: string): Observable<void> =>
              dismissCancelledTermsNotice(versionCode),
            ownAcceptanceChanges: signal(0),
          } as unknown as TermsService,
        },
        {
          provide: TermsNoticeSyncService,
          useValue: {
            serverChanges: signal(0),
            check: (options?: { own?: boolean }): void => termsCheck(options),
          },
        },
        {
          provide: AuthService,
          useValue: {
            logout: (): Observable<void> => of(undefined),
            setAvatarUrl: (): void => undefined,
          },
        },
        personalPreferencesMock,
      ],
    });

    fixture = TestBed.createComponent(ProfilePageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  function openSecurityTab(): void {
    const tab = Array.from(host.querySelectorAll<HTMLElement>('[role="tab"], button')).find(item =>
      item.textContent?.includes('Seguridad y sesión'),
    );
    tab?.click();
    fixture.detectChanges();
  }

  it('shows no notice when nothing was cancelled', () => {
    createFixture(me);
    openSecurityTab();
    expect(host.textContent).not.toContain('Lanzamiento cancelado');
  });

  it('shows which launch was cancelled and what continues', () => {
    createFixture({ ...me, cancelledTermsVersion: 'v2', currentTermsVersion: 'v1' });
    openSecurityTab();
    expect(host.textContent).toContain('Lanzamiento cancelado');
    expect(host.textContent).toContain('v2');
    expect(host.textContent).toContain('v1');
  });

  it('dismisses the cancelled-launch notice and stops showing it', () => {
    createFixture({ ...me, cancelledTermsVersion: 'v2', currentTermsVersion: 'v1' });
    openSecurityTab();

    findButton('Entendido')?.click();
    fixture.detectChanges();

    expect(dismissCancelledTermsNotice).toHaveBeenCalledWith('v2');
    expect(host.textContent).not.toContain('Lanzamiento cancelado');
  });

  it('asks the server for the flag again after acknowledging, so the dots can go out', () => {
    createFixture({ ...me, cancelledTermsVersion: 'v2', currentTermsVersion: 'v1' });
    openSecurityTab();
    expect(termsCheck).not.toHaveBeenCalled();

    findButton('Entendido')?.click();

    expect(termsCheck).toHaveBeenCalledTimes(1);
    expect(termsCheck).toHaveBeenCalledWith({ own: true });
  });

  it('keeps "Entendido" on the left, next to the notice', () => {
    createFixture({ ...me, cancelledTermsVersion: 'v2', currentTermsVersion: 'v1' });
    openSecurityTab();

    const row = findButton('Entendido')?.closest('.row');
    expect(row?.classList.contains('start')).toBe(true);
    expect(row?.classList.contains('end')).toBe(false);
  });

  it('keeps the notice and shows an error when dismissing fails', () => {
    createFixture(
      { ...me, cancelledTermsVersion: 'v2', currentTermsVersion: 'v1' },
      { dismissFails: true },
    );
    openSecurityTab();

    findButton('Entendido')?.click();
    fixture.detectChanges();

    expect(host.textContent).toContain('Lanzamiento cancelado');
    expect(host.textContent).toContain('No pudimos registrar que lo viste');
    expect(findButton('Entendido')?.disabled).toBe(false);
  });

  it('omits the "staying on" clause when no current version is reported', () => {
    createFixture({ ...me, cancelledTermsVersion: 'v2' });
    openSecurityTab();

    expect(host.textContent).toContain('Lanzamiento cancelado');
    expect(host.textContent).toContain('v2');
    expect(host.textContent).not.toContain('Seguís con la versión actual');
    expect(host.textContent).not.toContain('()');
  });

  it('explains on the terms card that the version in force could not be read, with a retry', () => {
    const reloadCurrent = vi.fn(() => true);
    createFixture({ ...me, termsVersion: 'v1' }, { currentFails: true, reloadCurrent });
    openSecurityTab();

    expect(host.textContent).toContain('No pudimos cargar los términos vigentes');
    findButton('Reintentar')?.click();
    expect(reloadCurrent).toHaveBeenCalledOnce();
  });

  describe('grace period callout', () => {
    const DAY_MS = 24 * 60 * 60 * 1000;
    const graceDoc = (enforcementDate: string): TermsOfServiceDocument => ({
      versionCode: 'v2',
      effectiveFrom: '2026-01-01T00:00:00Z',
      enforcementDate,
      changeSummary: 'Resumen del cambio.',
      sections: { STUDENT: '', PROFESSOR: '', GESTOR: '', ADMIN: '' },
      upcoming: null,
    });

    it('shows the callout while the deadline is still ahead', () => {
      createFixture(
        { ...me, termsVersion: 'v1' },
        { current: graceDoc(new Date(Date.now() + 7 * DAY_MS).toISOString()) },
      );
      openSecurityTab();
      expect(host.textContent).toContain('Nuevos términos vigentes');
    });

    it('hides the callout when the deadline already passed (stale /me or terms resource)', () => {
      createFixture(
        { ...me, termsVersion: 'v1' },
        { current: graceDoc(new Date(Date.now() - DAY_MS).toISOString()) },
      );
      openSecurityTab();
      expect(host.textContent).not.toContain('Nuevos términos vigentes');
    });

    it('hides the callout for an account with no accepted version', () => {
      createFixture(
        { ...me },
        { current: graceDoc(new Date(Date.now() + 7 * DAY_MS).toISOString()) },
      );
      openSecurityTab();
      expect(host.textContent).not.toContain('Nuevos términos vigentes');
    });
  });
});
