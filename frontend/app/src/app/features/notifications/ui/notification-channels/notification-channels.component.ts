import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  type WritableSignal,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericIcon,
  GenericPageLoading,
  GenericSlider,
  GenericSwitch,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format/regional-format.service';
import { valueOr } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { NotificationSoundEngineService } from '../../../../core/services/notification-sound-engine.service';
import { ToastService } from '../../../../core/services/toast.service';
import {
  ALL_NOTIFICATION_CATEGORIES,
  type NotificationCategory,
  type UpdatePersonalPreferencesRequest,
} from '../../data-access/models/personal-preferences.model';
import { categoryAccent } from '../../data-access/notification-filter-tabs';
import { telegramAppHref } from '../../data-access/telegram-app-link';
import { NotificationPreferencesService } from '../../data-access/services/notification-preferences.service';
import { PersonalPreferencesService } from '../../data-access/services/personal-preferences.service';
import { NotificationMuteComponent } from '../notification-mute/notification-mute.component';
import { NotificationGuideDrawerComponent } from '../notification-guide-drawer/notification-guide-drawer.component';
import { TelegramMarkComponent } from '../telegram-mark/telegram-mark.component';

type Channel = 'telegram';

/** Pause after the last slider move before the sample plays, so a drag does not chime per step. */
export const VOLUME_PREVIEW_DELAY_MS = 300;

function sameSet(a: ReadonlySet<string>, b: readonly string[]): boolean {
  return a.size === b.length && b.every(code => a.has(code));
}

/**
 * "Configuración de canales" tab of the notification centre: the personal Telegram
 * channel and, per category, where each kind of notice is delivered. The web bell always
 * receives everything. Changes stay local until the floating bar saves them.
 */
@Component({
  selector: 'app-notification-channels',
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericIcon,
    GenericPageLoading,
    GenericSlider,
    GenericSwitch,
    NotificationGuideDrawerComponent,
    NotificationMuteComponent,
    TelegramMarkComponent,
    TPipe,
  ],
  templateUrl: './notification-channels.component.html',
  styleUrl: './notification-channels.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotificationChannelsComponent {
  /** Professors also see how to set up the course bots; students only see their private chat. */
  readonly forProfessor = input(false);

  private readonly preferencesService = inject(PersonalPreferencesService);
  protected readonly webPreferencesService = inject(NotificationPreferencesService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);
  private readonly soundEngine = inject(NotificationSoundEngineService);
  private volumePreviewTimer: ReturnType<typeof setTimeout> | null = null;

  /** Master volume of every notification and chat sound, kept on this device. */
  readonly volume = this.soundEngine.volume;
  readonly volumeText = computed(() => {
    this.i18n.lang();
    return this.i18n.t('notifications.preferences.sound.volumeValue', { value: this.volume() });
  });

  /** Personal channels and their categories, as the backend has them. */
  readonly preferencesResource = this.preferencesService.createPreferencesResource();
  readonly preferences = computed(() => valueOr(this.preferencesResource, undefined));

  readonly isTelegramLinked = computed(() => this.preferences()?.telegram_linked ?? false);
  readonly telegramChatIdMasked = computed(
    () => this.preferences()?.telegram_chat_id_masked ?? null,
  );

  /**
   * The seven personal categories, always in the same order. On the web, Mensajes goes to the chat
   * button instead of the bell, so its row has no bell mute switch.
   */
  readonly categories = computed<readonly NotificationCategory[]>(
    () => ALL_NOTIFICATION_CATEGORIES,
  );

  readonly telegramOpenHref = computed(() => telegramAppHref(this.telegramDeepLink()));

  readonly telegramCategories = signal<ReadonlySet<NotificationCategory>>(new Set());

  readonly isSaving = signal(false);
  readonly isGeneratingTelegramCode = signal(false);
  readonly telegramDeepLink = signal<string | null>(null);
  readonly telegramExpiresAt = signal<string | null>(null);

  readonly guideOpen = signal(false);
  readonly unlinkTarget = signal<Channel | null>(null);
  readonly unlinkConfirmOpen = signal(false);
  /** Dropping the unsaved changes cannot be undone, so it waits for a confirmation. */
  readonly discardConfirmOpen = signal(false);

  /** Something differs from what is saved, so the floating bar offers to save it. */
  readonly isDirty = computed(() => {
    const saved = this.preferences();
    if (!saved) return false;
    return !sameSet(this.telegramCategories(), saved.telegram_categories ?? []);
  });

  readonly unlinkModalTitle = computed(() =>
    this.i18n.t('notifications.personalPreferences.telegram.unlinkConfirmTitle'),
  );

  readonly unlinkModalMessage = computed(() =>
    this.i18n.t('notifications.personalPreferences.telegram.unlinkConfirmMessage'),
  );

  /** The sound preferences could not be read: the switch would show defaults as if they were saved. */
  readonly webPreferencesFailed = signal(false);

  constructor() {
    inject(DestroyRef).onDestroy(() => this.cancelVolumePreview());
    this.loadWebPreferences();
    effect(() => {
      const data = this.preferences();
      if (!data) return;
      untracked(() => this.resetFrom(data.telegram_categories));
    });
    // Warns before the tab is closed or reloaded with unsaved changes. Leaving the page or the tab
    // is covered by the notifications page; the browser shows its own text for this event.
    effect(onCleanup => {
      if (!this.isDirty() || typeof window === 'undefined') return;
      const handler = (event: BeforeUnloadEvent): void => {
        event.preventDefault();
        event.returnValue = '';
      };
      window.addEventListener('beforeunload', handler);
      onCleanup(() => window.removeEventListener('beforeunload', handler));
    });
  }

  /** Reads the sound preferences; a failure is told on the card instead of showing the defaults. */
  loadWebPreferences(): void {
    this.webPreferencesFailed.set(false);
    this.webPreferencesService.loadPreferences().subscribe({
      error: () => this.webPreferencesFailed.set(true),
    });
  }

  categoryLabel(category: NotificationCategory): string {
    return this.i18n.t(`notifications.personalPreferences.matrix.categoryLabels.${category}`);
  }

  categoryHint(category: NotificationCategory): string {
    return this.i18n.t(`notifications.personalPreferences.matrix.categoryHints.${category}`);
  }

  categoryAccent(category: NotificationCategory): string {
    return categoryAccent(category);
  }

  isSoundEnabled(): boolean {
    return this.webPreferencesService.soundEnabled();
  }

  setSoundEnabled(on: boolean): void {
    const prev = this.isSoundEnabled();
    this.webPreferencesService.setSoundEnabled(on);
    this.webPreferencesService.updatePreferences({ sound_enabled: on }, { quiet: true }).subscribe({
      next: () => this.toast.success(this.i18n.t('notifications.preferences.soundSavedSuccess')),
      error: () => {
        this.webPreferencesService.setSoundEnabled(prev);
        this.toast.error(this.i18n.t('notifications.preferences.soundSavedError'));
      },
    });
  }

  /**
   * Applies the volume at once and saves it on this device; the sample plays once the slider
   * rests, so the person hears the level picked without a chime per step.
   */
  setVolume(volume: number): void {
    this.soundEngine.setVolume(volume);
    this.cancelVolumePreview();
    this.volumePreviewTimer = setTimeout(() => {
      this.volumePreviewTimer = null;
      this.soundEngine.previewVolume();
    }, VOLUME_PREVIEW_DELAY_MS);
  }

  private cancelVolumePreview(): void {
    if (this.volumePreviewTimer !== null) {
      clearTimeout(this.volumePreviewTimer);
      this.volumePreviewTimer = null;
    }
  }

  isSelected(channel: Channel, category: NotificationCategory): boolean {
    return this.selection(channel)().has(category);
  }

  setCategory(channel: Channel, category: NotificationCategory, on: boolean): void {
    const linked = this.isTelegramLinked();
    if (!linked) return;
    const next = new Set(this.selection(channel)());
    if (on) {
      next.add(category);
    } else {
      next.delete(category);
    }
    this.selection(channel).set(next);
  }

  onGenerateTelegramCode(): void {
    this.isGeneratingTelegramCode.set(true);
    this.preferencesService.generateTelegramBindCode().subscribe({
      next: response => {
        this.isGeneratingTelegramCode.set(false);
        this.telegramDeepLink.set(response.deep_link);
        this.telegramExpiresAt.set(response.expires_at);
        this.toast.info(this.i18n.t('notifications.personalPreferences.telegramCodeGenerated'));
      },
      error: () => {
        this.isGeneratingTelegramCode.set(false);
        this.toast.error(this.i18n.t('notifications.personalPreferences.errorGeneratingCode'));
      },
    });
  }

  askUnlink(channel: Channel): void {
    this.unlinkTarget.set(channel);
    this.unlinkConfirmOpen.set(true);
  }

  onCancelUnlink(): void {
    this.unlinkConfirmOpen.set(false);
    this.unlinkTarget.set(null);
  }

  onConfirmUnlink(): void {
    const target = this.unlinkTarget();
    this.onCancelUnlink();
    if (target === 'telegram') {
      this.preferencesService.unlinkTelegram().subscribe({
        next: () => {
          this.telegramDeepLink.set(null);
          this.telegramExpiresAt.set(null);
          this.toast.success(this.i18n.t('notifications.personalPreferences.telegramUnlinked'));
          this.preferencesResource.reload();
        },
        error: () =>
          this.toast.error(this.i18n.t('notifications.personalPreferences.errorUnlinkingTelegram')),
      });
    }
  }

  /** Puts back what is saved, dropping the local changes. */
  discardChanges(): void {
    const saved = this.preferences();
    this.resetFrom(saved?.telegram_categories);
  }

  onSavePreferences(): void {
    this.isSaving.set(true);
    const request: UpdatePersonalPreferencesRequest = {
      telegram_categories: [...this.telegramCategories()],
    };
    this.preferencesService.updatePreferences(request).subscribe({
      next: () => {
        this.isSaving.set(false);
        this.toast.success(this.i18n.t('notifications.personalPreferences.savedSuccess'));
        this.preferencesResource.reload();
      },
      error: () => {
        this.isSaving.set(false);
        this.toast.error(this.i18n.t('notifications.personalPreferences.errorSaving'));
      },
    });
  }

  formatExpiresAt(iso: string): string {
    const formatted = this.regional.time(iso);
    return formatted || iso;
  }

  private selection(_channel: Channel): WritableSignal<ReadonlySet<NotificationCategory>> {
    return this.telegramCategories;
  }

  private resetFrom(telegram: readonly NotificationCategory[] | undefined): void {
    this.telegramCategories.set(new Set(telegram ?? []));
  }
}
