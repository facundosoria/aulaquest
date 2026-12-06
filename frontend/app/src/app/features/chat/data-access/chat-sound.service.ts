import { Injectable, InjectionToken, effect, inject, signal } from '@angular/core';

import { AuthService } from '../../../core/auth/auth.service';
import { onSessionReset } from '../../../core/auth/session-reset';
import { NotificationSoundEngineService } from '../../../core/services/notification-sound-engine.service';
import { NotificationPreferencesService } from '../../notifications/data-access/services/notification-preferences.service';
import { ChatMuteService } from './chat-mute.service';

/** Contract for the audio chime player; allows overriding in unit tests. */
export type ChatAudioPlayer = () => void;

/**
 * Default Web Audio API chime implementation.
 * Plays a short, soft synthesized chime without downloading external media assets.
 */
export function defaultWebAudioChime(): void {
  try {
    const audioContextClass =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!audioContextClass) {
      return;
    }
    const ctx = new audioContextClass();
    if (ctx.state === 'suspended') {
      ctx.resume().catch(() => undefined);
    }
    const now = ctx.currentTime;
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();

    osc.type = 'sine';
    osc.frequency.setValueAtTime(587.33, now); // D5
    osc.frequency.exponentialRampToValueAtTime(880, now + 0.12); // A5

    gain.gain.setValueAtTime(0.4, now);
    gain.gain.exponentialRampToValueAtTime(0.001, now + 0.28);

    osc.connect(gain);
    gain.connect(ctx.destination);

    osc.start(now);
    osc.stop(now + 0.28);
    osc.onended = (): void => {
      ctx.close().catch(() => undefined);
    };
  } catch {
    // Autoplay policy or audio device restriction: catch quietly without throwing.
  }
}

/** Injection token for playing audio chime, injectable and mockable for tests. */
export const CHAT_AUDIO_PLAYER = new InjectionToken<ChatAudioPlayer>('CHAT_AUDIO_PLAYER', {
  providedIn: 'root',
  factory: (): ChatAudioPlayer => defaultWebAudioChime,
});

/**
 * Coordinates sound notifications when receiving chat messages in real time (HU-15).
 *
 * Rules of Engagement:
 * - CA1: Plays short chime exactly 1 time when a real-time message from another user arrives in a non-muted channel.
 * - CA2: Plays 0 sounds when sending an own message.
 * - CA3: Plays 0 sounds if the channel is muted (HU-16).
 * - CA4: Never throws unhandled exceptions if browser blocks playback (autoplay restrictions).
 * - CA5: Plays 0 sounds during initial history loading.
 * - Sound preference: If the chat sound is disabled by user, plays 0 sounds. The global
 *   notification sound is a master switch: while it is off, the chat stays silent too.
 */
@Injectable({ providedIn: 'root' })
export class ChatSoundService {
  private readonly auth = inject(AuthService);
  private readonly muteService = inject(ChatMuteService);
  private readonly audioPlayer = inject(CHAT_AUDIO_PLAYER);
  private readonly soundEngine = inject(NotificationSoundEngineService, { optional: true });
  private readonly preferences = inject(NotificationPreferencesService);

  /** User preference signal for chat sound alerts. Follows `chat_sound_enabled`. */
  readonly soundEnabled = signal<boolean>(true);

  /** Cache of recent message IDs to prevent duplicate chimes across redundant STOMP topics. */
  private readonly seenMessageIds = new Set<string>();

  constructor() {
    effect(() => this.soundEnabled.set(this.preferences.chatSoundEnabled()));
    onSessionReset(() => this.reset());
  }

  /**
   * Evaluates business rules and plays sound if eligible.
   *
   * @param channelId Target channel identifier.
   * @param authorId Sender identifier.
   * @param messageId Unique message identifier for idempotency.
   * @param isGroup Whether the message arrived in a group/course channel.
   * @returns true if sound was triggered, false otherwise.
   */
  onIncomingMessage(
    channelId: string | null | undefined,
    authorId: string | null | undefined,
    messageId?: string | null,
    _isGroup = false,
  ): boolean {
    if (!this.soundEnabled()) {
      return false;
    }

    if (!channelId || !authorId) {
      return false;
    }

    // CA2: An own message never triggers audio.
    const currentUserId = this.auth.currentUser()?.id;
    if (currentUserId && authorId === currentUserId) {
      return false;
    }

    // CA3: Silenced conversations produce 0 sound.
    if (this.muteService.isMuted(channelId)) {
      return false;
    }

    // CA1: Deduplicate so live message triggers exactly 1 sound.
    if (messageId) {
      if (this.seenMessageIds.has(messageId)) {
        return false;
      }
      this.rememberMessage(messageId);
    }

    if (this.soundEngine) {
      return this.soundEngine.playSound('Mensajes', messageId);
    }

    // CA4: Play wrapped in safe execution.
    try {
      this.audioPlayer();
      return true;
    } catch {
      return false;
    }
  }

  /**
   * Toggles or updates the chat sound preference, leaving the global sound as it is.
   */
  setSoundEnabled(enabled: boolean): void {
    this.soundEnabled.set(enabled);
    this.preferences.setChatSoundEnabled(enabled);
    this.preferences.updatePreferences({ chat_sound_enabled: enabled }).subscribe({
      error: () => {
        this.soundEnabled.set(!enabled);
        this.preferences.setChatSoundEnabled(!enabled);
      },
    });
  }

  /**
   * Resets seen message cache (useful for testing or session cleanup).
   */
  clearSeenCache(): void {
    this.seenMessageIds.clear();
  }

  /** Drops the chime cache and returns the preference to the default. */
  reset(): void {
    this.clearSeenCache();
    this.soundEnabled.set(true);
  }

  private rememberMessage(messageId: string): void {
    this.seenMessageIds.add(messageId);
    if (this.seenMessageIds.size > 200) {
      const oldest = this.seenMessageIds.values().next().value;
      if (oldest) {
        this.seenMessageIds.delete(oldest);
      }
    }
  }
}
