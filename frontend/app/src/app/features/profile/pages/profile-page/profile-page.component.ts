import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  WritableSignal,
  afterNextRender,
  afterRenderEffect,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { Observable, catchError, of, skip, switchMap } from 'rxjs';

import {
  AccentService,
  AppearanceName,
  AppearanceService,
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericDrawer,
  GenericEmptyState,
  GenericIcon,
  GenericPageLoading,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSpinner,
  GenericSwitch,
  GenericTabItem,
  GenericTabs,
  ThemeName,
  ThemeService,
} from '@2026-p4-fe/ui';

import { signOutLoginPath } from '../../../../core/auth/auth-navigation.util';
import { LocalDayPipe } from '../../../../core/format';
import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { LanguageSwitcherComponent } from '../../../../core/layout/language-switcher/language-switcher.component';
import { MeResponse } from '../../../../core/models/auth.model';
import { ApiError } from '../../../../core/models/problem-details.model';
import { AssistantKeyFacade } from '../../data-access/assistant-key.facade';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { NoticeDotComponent } from '../../../../core/ui/notice-dot/notice-dot.component';
import { CreateWhitelistRequest } from '../../../admin/data-access/admin-users.model';
import { AccountLinksState } from '../../data-access/account-links.state';
import { whitelistRequestErrorMessage } from '../../data-access/whitelist-request-error';
import {
  DESCRIPTION_MAX_LENGTH,
  UpdateProfileDetailsRequest,
} from '../../data-access/profile-details.models';
import {
  AVATAR_CONTENT_TYPES,
  AVATAR_MAX_BYTES,
  BANNER_CONTENT_TYPES,
  BANNER_MAX_BYTES,
  ProfileService,
} from '../../data-access/profile.service';
import { AccentPickerComponent } from '../../../../shared/ui/accent-picker/accent-picker.component';
import { GoogleAccountPanelComponent } from '../../ui/google-account-card/google-account-panel.component';
import {
  ConnectionKeyRow,
  ConnectionsAiKeysCardComponent,
  aiKeysState,
  keyBadge,
} from '../../ui/connections-ai-keys-card/connections-ai-keys-card.component';
import { LinkedProvidersPanelComponent } from '../linked-providers-panel/linked-providers-panel.component';
import { ImageCropDialogComponent } from '../../../../core/ui/image-crop-dialog/image-crop-dialog.component';
import { ProfileBioComponent } from '../../ui/profile-bio/profile-bio.component';
import { AccessHistoryPanelComponent } from '../access-history-panel/access-history-panel.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { PROFILE_HELP_TOPICS } from '../../help-topics';
import { ProfileDetailsCardComponent } from '../../ui/profile-details-card/profile-details-card.component';
import { ProfileIdentityComponent } from '../../ui/profile-identity/profile-identity.component';
import { SecondaryEmailPanelComponent } from '../../ui/secondary-email-card/secondary-email-panel.component';
import { TotpPanelComponent } from '../../ui/totp-card/totp-panel.component';
import { WhitelistRequestDrawerComponent } from '../../ui/whitelist-request-drawer/whitelist-request-drawer.component';
import { TrustedDevicesPanelComponent } from '../../ui/trusted-devices-card/trusted-devices-panel.component';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { DyslexiaModeService } from '../../../../core/a11y/dyslexia-mode.service';
import { VisionService } from '../../../../core/a11y/vision.service';
import { LegalTextComponent } from '../../../../core/ui/legal-text/legal-text.component';
import { TermsNoticeSyncService } from '../../../auth/data-access/terms-notice-sync.service';
import { TermsService } from '../../../auth/data-access/terms.service';
import { MyTermsHistoryComponent } from '../../../auth/ui/my-terms-history/my-terms-history.component';
import { TermsHistoryComponent } from '../../../auth/ui/terms-history/terms-history.component';
import { TermsSectionChangeComponent } from '../../../auth/ui/terms-section-change/terms-section-change.component';
import { ChangePasswordFormComponent } from '../../../auth/ui/change-password-form/change-password-form.component';

/** Tabs the `?tab=` query can select. */
const PROFILE_TAB_IDS = ['account', 'appearance', 'security', 'connections'];

/** i18n keys of the photo errors the backend can explain. */
const PHOTO_ERROR_KEYS: Record<string, string> = {
  'invalid-avatar': 'profile.photo.errors.invalid',
  'avatar-not-uploaded': 'profile.photo.errors.failed',
  'storage-unavailable': 'profile.photo.errors.unavailable',
};

const BANNER_ERROR_KEYS: Record<string, string> = {
  'invalid-banner': 'profile.banner.errors.invalid',
  'banner-not-uploaded': 'profile.banner.errors.failed',
  'banner-conflict': 'profile.banner.errors.conflict',
  'storage-unavailable': 'profile.banner.errors.unavailable',
};

/** i18n keys of the extended profile errors the backend can explain. */
const DETAILS_ERROR_KEYS: Record<string, string> = {
  validation: 'profile.details.errors.invalid',
};

/**
 * Own profile, with one layout per role (student, professor, gestor/admin): identity
 * card with photo and bio, then tabs for the account (role shortcuts, extended profile,
 * activity and linked providers, DEC-GL-15 §9.3), the appearance and the security of
 * the session.
 */
@Component({
  selector: 'app-profile-page',
  standalone: true,
  imports: [
    LocalDayPipe,
    GenericIcon,
    OverlayFocusDirective,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericDrawer,
    GenericEmptyState,
    GenericPageLoading,
    GenericSegmented,
    GenericSpinner,
    GenericSwitch,
    GenericTabs,
    TPipe,
    RouterLink,
    GenericButtonStyle,
    LanguageSwitcherComponent,
    AccentPickerComponent,
    ConnectionsAiKeysCardComponent,
    LinkedProvidersPanelComponent,
    GoogleAccountPanelComponent,
    SecondaryEmailPanelComponent,
    TotpPanelComponent,
    TrustedDevicesPanelComponent,
    ProfileBioComponent,
    AccessHistoryPanelComponent,
    ProfileDetailsCardComponent,
    HelpHintComponent,
    LegalTextComponent,
    ProfileIdentityComponent,
    TermsHistoryComponent,
    TermsSectionChangeComponent,
    MyTermsHistoryComponent,
    NoticeDotComponent,
    ImageCropDialogComponent,
    ChangePasswordFormComponent,
    WhitelistRequestDrawerComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './profile-page.component.html',
  styleUrls: [
    './profile-page.component.css',
    '../../ui/profile-panel.css',
    '../../../../shared/ui/security-row.css',
  ],
})
export class ProfilePageComponent {
  protected readonly help = PROFILE_HELP_TOPICS;

  /** Id of the notice about the accent colour that is on screen, if any. */
  private accentToastId: string | null = null;

  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly profileService = inject(ProfileService);
  /** The Google and backup-email panels read the `/me` this page already loaded from here. */
  private readonly accountLinks = inject(AccountLinksState);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly themeService = inject(ThemeService);
  private readonly appearanceService = inject(AppearanceService);
  private readonly accentService = inject(AccentService);
  private readonly visionService = inject(VisionService);
  private readonly dyslexiaMode = inject(DyslexiaModeService);
  private readonly toast = inject(ToastService);
  readonly permissions = inject(PermissionsService);
  protected readonly assistantKey = inject(AssistantKeyFacade);

  /** `undefined` while loading, `null` when `/me` could not be read (the page offers a retry). */
  protected readonly me = signal<MeResponse | null | undefined>(undefined);
  /** Coming back from /profile/sessions: land on the card the user left from, not the top. */
  private returnToSessions = false;

  /**
   * Per-status counts of the whitelist review queue, read only by whoever may manage it.
   * Asking for the counts keeps the page from downloading the whole queue just to count it.
   */
  protected readonly pendingSummary = this.permissions.can('manageWhitelist')
    ? this.profileService.whitelistRequestsSummaryResource()
    : null;
  /** Pending whitelist requests for admins; `null` while loading or after a failure. */
  protected readonly pendingRequests = computed(() =>
    this.pendingSummary?.hasValue() ? this.pendingSummary.value().pending : null,
  );
  /** The count could not be read: the notice says so and offers a retry instead of vanishing. */
  protected readonly pendingRequestsFailed = computed(() => !!this.pendingSummary?.error());

  /** The extended profile. A failed load leaves it without a value: its parts are then left out. */
  private readonly detailsResource = this.profileService.profileDetailsResource();
  protected readonly profileDetails = computed(() =>
    this.detailsResource.hasValue() ? this.detailsResource.value() : null,
  );
  protected readonly editingDetails = signal(false);
  protected readonly savingDetails = signal(false);
  protected readonly detailsError = signal<string | null>(null);

  protected readonly descriptionMaxLength = DESCRIPTION_MAX_LENGTH;
  protected readonly bioEditing = signal(false);
  protected readonly bioSaving = signal(false);
  protected readonly bioError = signal<string | null>(null);

  protected readonly photoAccept = AVATAR_CONTENT_TYPES.join(',');
  protected readonly photoBusy = signal(false);
  protected readonly photoUploadError = signal<string | null>(null);
  /** Image picked for the profile photo, waiting for the user to choose which part to show. */
  protected readonly photoDraft = signal<File | null>(null);
  protected readonly bannerAccept = BANNER_CONTENT_TYPES.join(',');
  protected readonly bannerBusy = signal(false);
  protected readonly bannerError = signal<string | null>(null);
  protected readonly bannerUploadError = signal<string | null>(null);
  /** Image picked for the banner, waiting for the user to choose which part to show. */
  protected readonly bannerDraft = signal<File | null>(null);

  private readonly termsService = inject(TermsService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly termsSync = inject(TermsNoticeSyncService);
  /** A newer terms version is waiting: dots on the security tab and on the terms card. */
  protected readonly termsPending = this.tokenStore.termsNoticePending;
  /** Drives the "Próxima versión" row and the shared widget's role section (DEC-T11). */
  protected readonly currentTermsResource = this.termsService.currentTermsResource();
  protected readonly upcomingTerms = computed(() => this.currentTermsResource.value()?.upcoming);

  /**
   * The ACTIVE version, only while its grace period is still running: it has an
   * `enforcementDate` (DEC-T01) and the caller hasn't accepted it yet. The gate guard
   * normally redirects away from `/profile` once the deadline is crossed, but it doesn't
   * cover a stale `/me` / current-terms resource (page left open across the deadline, a
   * failed refresh), so the deadline is compared with the clock here too. An account with
   * no accepted version at all isn't in a grace period: its first acceptance is gated
   * elsewhere, so there's nothing to "re-accept early".
   */
  protected readonly currentGracePending = computed(() => {
    const current = this.currentTermsResource.value();
    const me = this.me();
    if (!current || !me || current.enforcementDate == null) return null;
    if (!me.termsVersion || me.termsVersion === current.versionCode) return null;
    const deadline = Date.parse(current.enforcementDate);
    if (Number.isNaN(deadline) || deadline <= Date.now()) return null;
    return current;
  });
  protected readonly currentGraceAccepting = signal(false);

  /**
   * The ACTIVE version when it carries no deadline (so it never blocks), the caller accepted an
   * older one and has not marked this one as seen. Opening it in the versions list marks it as
   * seen; with a deadline the grace callout above applies.
   */
  private readonly currentUnseen = computed(() => {
    const current = this.currentTermsResource.value();
    const me = this.me();
    if (!current || !me?.termsVersion || me.termsReacceptanceRequired) return null;
    if (current.enforcementDate != null) return null;
    if (me.termsVersion === current.versionCode) return null;
    if (me.termsLastSeenVersion === current.versionCode) return null;
    return current;
  });
  /**
   * The ACTIVE version the caller can accept now, whether or not it asks for it: they accepted an
   * older one, so reading the current text and accepting it is always open to them (to catch up
   * early, or to take a version that never blocks).
   */
  protected readonly currentAcceptable = computed(() => {
    const current = this.currentTermsResource.value();
    const accepted = this.me()?.termsVersion;
    return !!current && !!accepted && accepted !== current.versionCode;
  });
  protected readonly currentNoticeMarking = signal(false);
  protected readonly currentNoticeAccepting = signal(false);
  protected readonly currentNoticeError = signal<string | null>(null);
  protected readonly currentGraceError = signal<string | null>(null);

  /**
   * The cancelled version this account hasn't acknowledged yet (DEC-T24), paired with
   * whatever continues in its place - `/me` already resolved whether it's pending, so
   * this just reads the two version codes straight off it.
   */
  protected readonly cancelledNotice = computed(() => {
    const me = this.me();
    const cancelledVersion = me?.cancelledTermsVersion;
    if (!me || !cancelledVersion) return null;
    return { cancelledVersion, continuingVersion: me.currentTermsVersion ?? null };
  });
  protected readonly cancelledNoticeDismissing = signal(false);
  protected readonly cancelledNoticeError = signal<string | null>(null);

  /** Whether the upcoming version's drawer is open; its full text is fetched lazily only then. */
  protected readonly readingUpcoming = signal(false);
  /** The upcoming version carries no deadline: it never blocks, accepting it is up to the caller. */
  protected readonly upcomingOptional = computed(
    () => this.upcomingTerms()?.enforcementDate == null,
  );
  protected readonly upcomingDocResource = this.termsService.versionResource(() =>
    this.readingUpcoming() ? (this.upcomingTerms()?.versionCode ?? null) : null,
  );
  /** True once the caller already accepted the upcoming version ahead of its effective date. */
  protected readonly upcomingAlreadyAccepted = computed(() => {
    const upcoming = this.upcomingTerms();
    return !!upcoming && this.me()?.preAcceptedTermsVersion === upcoming.versionCode;
  });
  protected readonly upcomingAccepting = signal(false);
  protected readonly upcomingDismissing = signal(false);
  /**
   * True once the caller marked the upcoming version's notice as seen. Read from `/me` rather
   * than kept as local state, so it survives a reload or coming back to the profile.
   */
  protected readonly upcomingDismissed = computed(() => {
    const upcoming = this.upcomingTerms();
    return !!upcoming && this.me()?.termsLastSeenVersion === upcoming.versionCode;
  });
  protected readonly upcomingWithdrawing = signal(false);
  /** Open while the user confirms withdrawing the early acceptance. */
  protected readonly withdrawConfirmOpen = signal(false);
  protected readonly upcomingActionError = signal<string | null>(null);

  protected readonly revokeConfirmOpen = signal(false);
  protected readonly revoking = signal(false);
  protected readonly photoRemoveConfirmOpen = signal(false);

  protected readonly whitelistRequestOpen = signal(false);
  protected readonly whitelistSaving = signal(false);
  protected readonly whitelistError = signal<string | null>(null);
  protected readonly bannerRemoveConfirmOpen = signal(false);
  protected readonly passwordOpen = signal(false);
  protected readonly logoutConfirmOpen = signal(false);

  /** Active tab id: 'account', 'appearance', 'security' or 'connections' (as in the redesign mock). */
  protected readonly activeTab = signal('account');
  /** The access history duplicates the active sessions list, so it is hidden for now. */
  protected readonly accessHistoryVisible = false;
  /** Bound to the access history panel's own `open` model. */
  protected readonly historyPanelOpen = signal(false);
  private readonly tabsHost = viewChild<unknown, ElementRef<HTMLElement>>('tabsHost', {
    read: ElementRef,
  });
  protected readonly theme = this.themeService.theme;
  protected readonly appearance = this.appearanceService.appearance;
  protected readonly accent = this.accentService.accent;
  protected readonly colorblind = computed(() => this.visionService.mode() === 'colorblind');
  protected readonly dyslexia = this.dyslexiaMode.enabled;

  protected readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'account', label: this.i18n.t('profile.tabs.account') },
      { id: 'appearance', label: this.i18n.t('profile.tabs.appearance') },
      { id: 'security', label: this.i18n.t('profile.tabs.security') },
      { id: 'connections', label: this.i18n.t('profile.tabs.connections') },
    ];
  });

  /**
   * The AI keys card of the connections tab. A student sees the keys of their IDE assistant; a
   * teacher, who keeps personal keys elsewhere, gets the entry to that screen; any other role has
   * no keys and no card.
   */
  protected readonly aiKeys = computed(() => {
    this.i18n.lang();
    if (
      this.permissions.can('manageOwnAssistantKey') &&
      this.assistantKey.status() !== 'unavailable'
    ) {
      const keys = this.assistantKey.keys().map<ConnectionKeyRow>(key => ({
        provider: key.provider,
        label: this.assistantKey.labelOf(key.provider),
        mask: key.maskedKey,
        addedOn: key.createdAt,
        badge: keyBadge(key),
      }));
      return {
        url: '/profile/assistant-key',
        keys,
        state: aiKeysState(this.assistantKey.status()),
        description: this.i18n.t('profile.assistantKey.stored.empty'),
        action: this.i18n.t(
          keys.length ? 'profile.connections.aiKeys.manage' : 'profile.connections.aiKeys.add',
        ),
      };
    }
    if (this.permissions.can('managePersonalAiKeys')) {
      return {
        url: '/profile/ai-keys',
        keys: [] as ConnectionKeyRow[],
        state: 'ready' as const,
        description: this.i18n.t('profile.connections.aiKeys.personal'),
        action: this.i18n.t('profile.connections.aiKeys.manage'),
      };
    }
    return null;
  });

  protected readonly themeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'dark', label: this.i18n.t('auth.stage.dark') },
      { value: 'light', label: this.i18n.t('auth.stage.light') },
    ];
  });

  protected readonly appearanceOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'arcade', label: this.i18n.t('auth.stage.arcade') },
      { value: 'sober', label: this.i18n.t('auth.stage.fabio') },
    ];
  });

  constructor() {
    if (this.permissions.can('manageOwnAssistantKey')) this.assistantKey.ensureLoaded();
    const route = inject(ActivatedRoute);
    const query = route.snapshot.queryParamMap;
    const requestedTab = query.get('tab');
    this.returnToSessions = requestedTab === 'security' && query.get('section') === 'sessions';
    if (requestedTab && PROFILE_TAB_IDS.includes(requestedTab)) {
      this.activeTab.set(requestedTab);
    }
    // Already on the profile, a link such as the account menu's palette shortcut only changes the
    // query: the page is reused, so it has to follow the tab it asks for.
    route.queryParamMap.pipe(skip(1), takeUntilDestroyed(this.destroyRef)).subscribe(params => {
      const tab = params.get('tab');
      if (tab && PROFILE_TAB_IDS.includes(tab)) this.activeTab.set(tab);
    });
    // Keep the URL on the visible tab, or the same link would be a no-op the second time.
    effect(() => {
      const tab = this.activeTab();
      if (route.snapshot.queryParamMap.get('tab') === tab) return;
      untracked(() => {
        void this.router.navigate([], {
          queryParams: { tab },
          queryParamsHandling: 'merge',
          replaceUrl: true,
        });
      });
    });

    // The dot on the security tab is drawn by CSS, which a screen reader does not announce: the
    // tab points to a visually hidden sentence for as long as there is news.
    afterRenderEffect(() => {
      const pending = this.termsPending();
      this.tabs();
      const button = this.tabsHost()?.nativeElement.querySelector('[data-tab-id="security"]');
      if (!button) return;
      if (pending) button.setAttribute('aria-describedby', 'profile-terms-news');
      else button.removeAttribute('aria-describedby');
    });

    // The shell noticed the terms changed on the server (a version was scheduled or pulled back):
    // read the upcoming version and the caller's own flags again instead of asking for a reload.
    let seenServerChanges = this.termsSync.serverChanges();
    effect(() => {
      const changes = this.termsSync.serverChanges();
      if (changes === seenServerChanges) return;
      seenServerChanges = changes;
      untracked(() => {
        this.currentTermsResource.reload();
        // An expanded upcoming text is keyed by its code, which a relaunch keeps: read it again.
        this.upcomingDocResource.reload();
        this.refreshMe();
      });
    });

    // An unsaved accent preview must not outlive the appearance tab or the page.
    effect(() => {
      if (this.activeTab() !== 'appearance') untracked(() => this.accentService.discardPreview());
    });
    this.destroyRef.onDestroy(() => this.accentService.discardPreview());

    this.loadMe();
  }

  protected retryPendingRequests(): void {
    this.pendingSummary?.reload();
  }

  protected setTheme(theme: string): void {
    this.themeService.set(theme as ThemeName);
  }

  protected setAppearance(appearance: string): void {
    this.appearanceService.set(appearance as AppearanceName);
  }

  protected setColorblind(enabled: boolean): void {
    this.visionService.set(enabled ? 'colorblind' : 'default');
  }

  protected setDyslexia(enabled: boolean): void {
    this.dyslexiaMode.set(enabled);
  }

  protected previewAccent(hex: string): void {
    this.accentService.preview(hex);
  }

  protected saveAccent(hex: string): void {
    this.accentService.set(hex);
    this.showAccentToast('success', this.i18n.t('profile.appearance.saved'));
  }

  /** Repeated saves replace the notice instead of piling up a new one each time. */
  private showAccentToast(kind: 'success' | 'info', message: string): void {
    if (this.accentToastId) this.toast.dismiss(this.accentToastId);
    this.accentToastId = this.toast.show(kind, message);
  }

  protected resetAccent(): void {
    this.accentService.reset();
    this.showAccentToast('info', this.i18n.t('profile.appearance.resetDone'));
  }

  /** Client-side checks are UX only, so the user gets the reason right away; users-service is the authority. */
  protected changePhoto(file: File): void {
    if (this.photoBusy()) return;
    if (!AVATAR_CONTENT_TYPES.includes(file.type)) {
      this.toast.error(this.i18n.t('profile.photo.errors.type'));
      return;
    }
    if (file.size > AVATAR_MAX_BYTES) {
      this.toast.error(this.i18n.t('profile.photo.errors.size'));
      return;
    }
    this.photoUploadError.set(null);
    this.photoDraft.set(file);
  }

  /** Uploads the photo the user adjusted in the crop dialog. */
  protected applyPhoto(file: File): void {
    if (this.photoBusy()) return;
    this.runPhoto(
      this.profileService.uploadAvatar(file),
      'profile.photo.updated',
      'profile.photo.errors.failed',
      this.photoUploadError,
    );
  }

  protected cancelPhotoAdjust(): void {
    this.photoDraft.set(null);
    this.photoUploadError.set(null);
  }

  protected removePhoto(): void {
    if (this.photoBusy()) return;
    // A pending crop must not upload later and bring the removed photo back.
    this.photoDraft.set(null);
    this.photoUploadError.set(null);
    this.runPhoto(
      this.profileService
        .deleteAvatar()
        .pipe(switchMap(() => this.profileService.me({ quiet: true }))),
      'profile.photo.removed',
      'profile.photo.errors.removeFailed',
    );
  }

  protected changeBanner(file: File): void {
    if (this.bannerBusy()) return;
    this.bannerUploadError.set(null);
    if (!BANNER_CONTENT_TYPES.includes(file.type)) {
      this.bannerError.set(this.i18n.t('profile.banner.errors.type'));
      return;
    }
    if (file.size > BANNER_MAX_BYTES) {
      this.bannerError.set(this.i18n.t('profile.banner.errors.size'));
      return;
    }
    this.bannerError.set(null);
    this.bannerDraft.set(file);
  }

  /** Uploads the banner the user adjusted in the crop dialog. */
  protected applyBanner(file: File): void {
    if (this.bannerBusy()) return;
    this.bannerBusy.set(true);
    this.bannerUploadError.set(null);
    this.profileService.uploadBanner(file).subscribe({
      next: me => {
        this.bannerBusy.set(false);
        this.bannerDraft.set(null);
        this.bannerError.set(null);
        this.me.set(me);
        this.toast.success(this.i18n.t('profile.banner.updated'));
      },
      error: (error: unknown) => {
        this.bannerBusy.set(false);
        this.bannerUploadError.set(
          this.errorMessage(error, BANNER_ERROR_KEYS, 'profile.banner.errors.failed'),
        );
      },
    });
  }

  protected cancelBannerAdjust(): void {
    this.bannerDraft.set(null);
    this.bannerUploadError.set(null);
  }

  protected removeBanner(): void {
    if (this.bannerBusy()) return;
    this.bannerBusy.set(true);
    this.bannerError.set(null);
    this.bannerUploadError.set(null);
    this.profileService.deleteBanner().subscribe({
      next: () => {
        this.bannerBusy.set(false);
        const me = this.me();
        if (me) this.me.set({ ...me, bannerUrl: null });
        this.toast.success(this.i18n.t('profile.banner.removed'));
      },
      error: (error: unknown) => {
        this.bannerBusy.set(false);
        this.bannerError.set(
          this.errorMessage(error, BANNER_ERROR_KEYS, 'profile.banner.errors.removeFailed'),
        );
      },
    });
  }

  /** A failure is shown in `errorTarget` (the crop dialog on upload) or, without one, as a toast. */
  private runPhoto(
    request: Observable<MeResponse>,
    doneKey: string,
    fallbackKey: string,
    errorTarget?: WritableSignal<string | null>,
  ): void {
    this.photoBusy.set(true);
    errorTarget?.set(null);
    request.subscribe({
      next: me => {
        this.photoBusy.set(false);
        this.photoDraft.set(null);
        this.me.set(me);
        this.authService.setAvatarUrl(me.avatarUrl ?? null);
        this.toast.success(this.i18n.t(doneKey));
      },
      error: (error: unknown) => {
        this.photoBusy.set(false);
        const message = this.errorMessage(error, PHOTO_ERROR_KEYS, fallbackKey);
        if (errorTarget) errorTarget.set(message);
        else this.toast.error(message);
      },
    });
  }

  /** Closing the editor (cancel or Escape) drops the last save error, so reopening starts clean. */
  protected onBioEditingChange(editing: boolean): void {
    this.bioEditing.set(editing);
    if (!editing) this.bioError.set(null);
  }

  protected saveBio(description: string): void {
    if (this.bioSaving()) return;
    this.bioSaving.set(true);
    this.bioError.set(null);
    this.profileService.updateProfileDetails({ description }).subscribe({
      next: details => {
        this.detailsResource.set(details);
        this.bioSaving.set(false);
        this.bioEditing.set(false);
      },
      error: (error: unknown) => {
        this.bioSaving.set(false);
        this.bioError.set(
          this.errorMessage(
            error,
            { validation: 'profile.bio.errors.invalid' },
            'profile.bio.errors.failed',
          ),
        );
      },
    });
  }

  protected startEditingDetails(): void {
    this.detailsError.set(null);
    this.editingDetails.set(true);
  }

  protected cancelEditingDetails(): void {
    if (this.savingDetails()) return;
    this.editingDetails.set(false);
  }

  protected saveDetails(body: UpdateProfileDetailsRequest): void {
    if (this.savingDetails()) return;
    this.savingDetails.set(true);
    this.detailsError.set(null);
    this.profileService.updateProfileDetails(body).subscribe({
      next: details => {
        this.detailsResource.set(details);
        this.savingDetails.set(false);
        this.editingDetails.set(false);
      },
      error: (error: unknown) => {
        this.savingDetails.set(false);
        this.detailsError.set(
          this.errorMessage(error, DETAILS_ERROR_KEYS, 'profile.details.errors.failed'),
        );
      },
    });
  }

  /** Sends the professor's request to enable another teacher's email, then closes the drawer. */
  protected sendWhitelistRequest(request: CreateWhitelistRequest): void {
    if (this.whitelistSaving()) return;
    this.whitelistSaving.set(true);
    this.whitelistError.set(null);
    this.profileService.createWhitelistRequest(request).subscribe({
      next: () => {
        this.whitelistSaving.set(false);
        this.whitelistRequestOpen.set(false);
        this.toast.success(
          this.i18n.t('profile.whitelistRequest.sentTitle'),
          this.i18n.t('profile.whitelistRequest.sent'),
        );
      },
      error: (error: unknown) => {
        this.whitelistSaving.set(false);
        this.whitelistError.set(whitelistRequestErrorMessage(error, this.i18n));
      },
    });
  }

  protected openWhitelistRequest(): void {
    this.whitelistError.set(null);
    this.whitelistRequestOpen.set(true);
  }

  /** Navigates to an in-app route from a button, which renders no link of its own. */
  protected navigate(url: string): void {
    void this.router.navigateByUrl(url);
  }

  /** Opens the upcoming version's full text for the caller's own role, with its actions. */
  protected openUpcoming(): void {
    this.upcomingActionError.set(null);
    this.readingUpcoming.set(true);
  }

  protected closeUpcoming(): void {
    this.readingUpcoming.set(false);
  }

  /** Accepts the upcoming SCHEDULED version ahead of its effective date, so it never blocks. */
  protected acceptUpcoming(): void {
    const upcoming = this.upcomingTerms();
    if (!upcoming || this.upcomingAccepting()) return;
    this.runTermsAction(
      this.termsService.acceptTerms(upcoming.versionCode),
      this.upcomingAccepting,
      this.upcomingActionError,
      'profile.terms.upcomingAcceptFailed',
      () => {
        // Other notices may still be waiting: the server decides whether the dots go out.
        this.termsSync.check({ own: true });
        // Done reading: fold the text away so the page does not stay stretched.
        this.readingUpcoming.set(false);
        this.refreshMe();
      },
    );
  }

  /**
   * Reading the current version counts as seeing it: a non-blocking one the caller had not seen is
   * marked, so its dot goes out. Nothing was asked of the caller, so a failure here is only a soft
   * warning: the notice just stays until the next read.
   */
  protected markCurrentSeen(): void {
    const current = this.currentUnseen();
    if (!current || this.currentNoticeMarking()) return;
    this.currentNoticeMarking.set(true);
    this.termsService.dismissTermsNotice(current.versionCode, { quiet: true }).subscribe({
      next: () => {
        this.currentNoticeMarking.set(false);
        this.me.update(me => (me ? { ...me, termsLastSeenVersion: current.versionCode } : me));
        this.termsSync.check({ own: true });
      },
      error: () => {
        this.currentNoticeMarking.set(false);
        this.toast.warning(this.i18n.t('profile.terms.noticeNotSaved'));
      },
    });
  }

  /** Accepts the ACTIVE version from its drawer in the versions list, whenever the caller wants. */
  protected acceptCurrent(): void {
    const current = this.currentAcceptable() ? this.currentTermsResource.value() : null;
    if (!current || this.currentNoticeAccepting()) return;
    this.runTermsAction(
      this.termsService.acceptTerms(current.versionCode),
      this.currentNoticeAccepting,
      this.currentNoticeError,
      'profile.terms.currentNoticeFailed',
      () => {
        this.termsSync.check({ own: true });
        this.refreshMe();
      },
    );
  }

  protected acceptCurrentGrace(): void {
    const current = this.currentGracePending();
    if (!current || this.currentGraceAccepting()) return;
    this.runTermsAction(
      this.termsService.acceptTerms(current.versionCode),
      this.currentGraceAccepting,
      this.currentGraceError,
      'profile.terms.graceAcceptFailed',
      () => {
        this.termsSync.check({ own: true });
        this.refreshMe();
      },
    );
  }

  /** Dismisses the cancelled-launch notice (DEC-T24). */
  protected dismissCancelledNotice(): void {
    const notice = this.cancelledNotice();
    if (!notice || this.cancelledNoticeDismissing()) return;
    this.runTermsAction(
      this.termsService.dismissCancelledTermsNotice(notice.cancelledVersion),
      this.cancelledNoticeDismissing,
      this.cancelledNoticeError,
      'profile.terms.cancelledNoticeDismissFailed',
      () => {
        this.me.update(me => (me ? { ...me, cancelledTermsVersion: null } : me));
        // The dots follow the server's flag: it drops now, unless other news is still waiting.
        this.termsSync.check({ own: true });
      },
    );
  }

  /** Marks the upcoming version's notice as seen (DEC-T15, scenario 4a/5a) without accepting it. */
  protected dismissUpcoming(): void {
    const upcoming = this.upcomingTerms();
    if (!upcoming || this.upcomingDismissing()) return;
    this.runTermsAction(
      this.termsService.dismissTermsNotice(upcoming.versionCode, { quiet: true }),
      this.upcomingDismissing,
      this.upcomingActionError,
      'profile.terms.upcomingDismissFailed',
      () => {
        // Same value the backend just stored, without waiting for another GET /me.
        this.me.update(me => (me ? { ...me, termsLastSeenVersion: upcoming.versionCode } : me));
        this.termsSync.check({ own: true });
        this.readingUpcoming.set(false);
      },
    );
  }

  /** Asks before withdrawing the early acceptance, which the user has to give again later. */
  protected requestWithdrawUpcoming(): void {
    if (this.upcomingWithdrawing()) return;
    // The confirmation opens over the page, not over the drawer.
    this.readingUpcoming.set(false);
    this.withdrawConfirmOpen.set(true);
  }

  /** Withdraws an early acceptance of the upcoming version (DEC-T01), without ending the session. */
  protected withdrawUpcomingAcceptance(): void {
    if (this.upcomingWithdrawing()) return;
    this.runTermsAction(
      this.termsService.withdrawPreAcceptance(),
      this.upcomingWithdrawing,
      this.upcomingActionError,
      'profile.terms.upcomingWithdrawFailed',
      () => {
        // Withdrawing makes the version news again unless the caller had also dismissed it.
        this.termsSync.check({ own: true });
        this.readingUpcoming.set(false);
        this.refreshMe();
      },
    );
  }

  /**
   * Shared shape of the terms buttons: raise the busy flag, clear the error, run the call and
   * either hand over to `onSuccess` or show `errorKey`. Callers keep their own early-return
   * guard (missing target / already busy) before invoking it.
   */
  private runTermsAction(
    source$: Observable<unknown>,
    busy: WritableSignal<boolean>,
    error: WritableSignal<string | null>,
    errorKey: string,
    onSuccess: () => void,
  ): void {
    busy.set(true);
    error.set(null);
    source$.subscribe({
      next: () => {
        busy.set(false);
        onSuccess();
      },
      error: () => {
        busy.set(false);
        error.set(this.i18n.t(errorKey));
      },
    });
  }

  /**
   * Reads `/me` for the page; a failure leaves `me` null so the page says so and offers a retry.
   * Quiet: that empty state is the message, a toast on top would repeat it.
   */
  private loadMe(): void {
    this.profileService
      .me({ quiet: true })
      .pipe(
        catchError(() => of(null)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(me => {
        this.me.set(me);
        if (me) this.accountLinks.seed(me);
        if (me && this.returnToSessions) {
          // Only on arrival: a later refresh of `me` must not yank the page back to the card.
          this.returnToSessions = false;
          afterNextRender(
            () =>
              document
                .getElementById('profile-sessions-title')
                ?.closest('generic-card')
                ?.scrollIntoView({ block: 'center' }),
            { injector: this.injector },
          );
        }
      });
  }

  /** Reads the profile again after a failed load, without reloading the browser. */
  protected retryMe(): void {
    this.me.set(undefined);
    this.loadMe();
  }

  /** Reloads `/me` after accepting ahead of time, so `termsVersion` reflects it right away. */
  private refreshMe(): void {
    this.profileService
      .me({ quiet: true })
      .pipe(
        catchError(() => of(null)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(me => {
        if (me) {
          this.me.set(me);
          this.accountLinks.seed(me);
        } else {
          this.toast.warning(this.i18n.t('profile.terms.refreshFailed'));
        }
      });
  }

  protected requestRevoke(): void {
    this.revokeConfirmOpen.set(true);
  }

  /**
   * Voluntary withdrawal (DEC-T10): clears the acceptance server-side, which ends the
   * session immediately — same cycle as a forced rejection (2a) on the next login.
   */
  protected confirmRevoke(): void {
    if (this.revoking()) return;
    this.revoking.set(true);
    const loginPath = signOutLoginPath(this.router, this.tokenStore);
    this.termsService.revokeTerms().subscribe({
      next: () => {
        this.revoking.set(false);
        this.authService.clearLocalSession();
        void this.router.navigateByUrl(loginPath);
      },
      error: () => {
        this.revoking.set(false);
        this.toast.error(this.i18n.t('profile.terms.revokeFailed'));
      },
    });
  }

  /** Translated message for a failed request: the key of its problem slug, or the fallback. */
  private errorMessage(error: unknown, keys: Record<string, string>, fallbackKey: string): string {
    const key =
      error instanceof ApiError && error.slug ? (keys[error.slug] ?? fallbackKey) : fallbackKey;
    return this.i18n.t(key);
  }

  protected requestLogout(): void {
    this.logoutConfirmOpen.set(true);
  }

  /** Closes the confirm dialog and ends the session. */
  protected confirmLogout(): void {
    this.logoutConfirmOpen.set(false);
    const loginPath = signOutLoginPath(this.router, this.tokenStore);
    this.authService.logout().subscribe({
      next: () => void this.router.navigateByUrl(loginPath),
      error: () => void this.router.navigateByUrl(loginPath),
    });
  }
}
