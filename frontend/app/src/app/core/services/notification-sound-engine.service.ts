import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { AppearanceService } from '@2026-p4-fe/ui';

import { onSessionReset } from '../auth/session-reset';
import { environment } from '../../../environments/environment';

/**
 * Notification sound keys. Each key maps to an audio file in
 * `assets/sounds/Sobrio/<key>.mp3` and `assets/sounds/Arcade/<key>.mp3`.
 */
export type NotificationSoundKind =
  | 'Alertas'
  | 'Bienestar'
  | 'Calificaciones'
  | 'Comunidad'
  | 'Desafios'
  | 'Mensajes'
  | 'Sistema'
  | 'Tienda';

/** Folder name inside `assets/sounds` for each appearance mode. */
export type NotificationSoundMode = 'Sobrio' | 'Arcade';

export const NOTIFICATION_SOUND_KINDS: readonly NotificationSoundKind[] = [
  'Alertas',
  'Bienestar',
  'Calificaciones',
  'Comunidad',
  'Desafios',
  'Mensajes',
  'Sistema',
  'Tienda',
];

export function soundAssetPath(kind: NotificationSoundKind, mode: NotificationSoundMode): string {
  return `/assets/sounds/${mode}/${kind}.mp3`;
}

/**
 * Legacy export kept for compatibility with existing imports/tests; paths point to
 * the arcade variants of the new sound set.
 */
export const SOUND_ASSET_PATHS: Readonly<Record<NotificationSoundKind, string>> = {
  Alertas: soundAssetPath('Alertas', 'Arcade'),
  Bienestar: soundAssetPath('Bienestar', 'Arcade'),
  Calificaciones: soundAssetPath('Calificaciones', 'Arcade'),
  Comunidad: soundAssetPath('Comunidad', 'Arcade'),
  Desafios: soundAssetPath('Desafios', 'Arcade'),
  Mensajes: soundAssetPath('Mensajes', 'Arcade'),
  Sistema: soundAssetPath('Sistema', 'Arcade'),
  Tienda: soundAssetPath('Tienda', 'Arcade'),
};

const CATEGORY_SOUND: Readonly<Record<string, NotificationSoundKind>> = {
  CHAT: 'Mensajes',
  MESSAGES: 'Mensajes',
  CHALLENGES: 'Desafios',
  COURSES: 'Calificaciones',
  GRADES: 'Calificaciones',
  COMMUNITY: 'Comunidad',
  MARKET: 'Tienda',
  AUCTIONS: 'Tienda',
  ACCOUNT: 'Sistema',
  SYSTEM: 'Sistema',
  OTHER: 'Sistema',
  ALERTS: 'Alertas',
  BIENESTAR: 'Bienestar',
  WELLBEING: 'Bienestar',
  MENSAJES: 'Mensajes',
  DESAFIOS: 'Desafios',
  NOTAS: 'Calificaciones',
  COMUNIDAD: 'Comunidad',
  SUBASTAS: 'Tienda',
  SISTEMA: 'Sistema',
};

/**
 * Maps a notification category or type to a specific sound key.
 */
export function resolveSoundKindFromCategory(
  category: string | null | undefined,
  notificationType?: string | null,
): NotificationSoundKind | null {
  const cat = (category ?? '').toUpperCase().trim();
  if (cat && CATEGORY_SOUND[cat]) {
    return CATEGORY_SOUND[cat];
  }

  const type = (notificationType ?? '').toUpperCase().trim();
  if (type.includes('CHAT') || type.includes('MESSAGE') || type.includes('MENSAJE')) {
    return 'Mensajes';
  }
  if (type.includes('CHALLENGE') || type.includes('DESAFIO')) return 'Desafios';
  if (
    type.includes('COURSE') ||
    type.includes('CURSO') ||
    type.includes('COHORT') ||
    type.includes('GRADE') ||
    type.includes('NOTA') ||
    type.includes('CALIFIC')
  ) {
    return 'Calificaciones';
  }
  if (
    type.includes('MARKET') ||
    type.includes('MERCADO') ||
    type.includes('AUCTION') ||
    type.includes('TRADE') ||
    type.includes('TIENDA') ||
    type.includes('SUBASTA')
  ) {
    return 'Tienda';
  }
  if (type.includes('COMMUNITY') || type.includes('COMUNIDAD')) return 'Comunidad';
  if (type.includes('BIENESTAR') || type.includes('WELLBEING')) return 'Bienestar';
  if (type.includes('ALERT') || type.includes('ALERTA')) return 'Alertas';
  if (
    type.includes('SYSTEM') ||
    type.includes('TERMS') ||
    type.includes('MODERATION') ||
    type.includes('ACCOUNT') ||
    type.includes('USER') ||
    type.includes('CUENTA') ||
    type.includes('PROFILE')
  ) {
    return 'Sistema';
  }

  return null;
}

/** Cooldown window in ms to prevent audio cacophony during event bursts. */
export const AUDIO_COOLDOWN_MS = 400;

/** Browser key of the notification volume. The volume stays on this device, not in the account. */
export const NOTIFICATION_VOLUME_STORAGE_KEY = 'tpi.notifications.volume';

/** Volume of a device that never moved the slider: the sounds as they always played. */
export const DEFAULT_NOTIFICATION_VOLUME = 100;

/** Keeps a volume a whole number from 0 to 100; anything unreadable goes back to the default. */
export function clampVolume(volume: number): number {
  if (!Number.isFinite(volume)) {
    return DEFAULT_NOTIFICATION_VOLUME;
  }
  return Math.min(100, Math.max(0, Math.round(volume)));
}

/**
 * Slider position (0–100) to the gain applied to every sound. Squared, because loudness is not
 * heard linearly: a straight line would make the upper half of the slider sound almost the same.
 */
export function volumeToGain(volume: number): number {
  return (clampVolume(volume) / 100) ** 2;
}

/** Volume saved on this device, or the default when there is none or storage is blocked. */
export function readStoredVolume(): number {
  try {
    const raw = globalThis.localStorage?.getItem(NOTIFICATION_VOLUME_STORAGE_KEY);
    if (raw === null || raw === undefined || raw.trim() === '') {
      return DEFAULT_NOTIFICATION_VOLUME;
    }
    return clampVolume(Number(raw));
  } catch {
    return DEFAULT_NOTIFICATION_VOLUME;
  }
}

/**
 * Fallback Web Audio API chime used when custom sounds feature flag is off or a file fails.
 *
 * @param gainFactor master volume as a gain (see {@link volumeToGain}); 0 plays nothing.
 */
export function playFallbackSynthChime(gainFactor = 1): void {
  if (gainFactor <= 0) {
    return;
  }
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
    osc.frequency.setValueAtTime(587.33, now);
    osc.frequency.exponentialRampToValueAtTime(880, now + 0.12);

    gain.gain.setValueAtTime(0.3 * gainFactor, now);
    gain.gain.exponentialRampToValueAtTime(0.001, now + 0.25);

    osc.connect(gain);
    gain.connect(ctx.destination);

    osc.start(now);
    osc.stop(now + 0.25);
    osc.onended = (): void => {
      ctx.close().catch(() => undefined);
    };
  } catch {
    // Autoplay restriction or unhandled device error: fail silently.
  }
}

/**
 * Central engine for playing notification and chat audio effects.
 *
 * - Appearance-aware: uses `assets/sounds/Sobrio/*.mp3` when appearance is sober and
 *   `assets/sounds/Arcade/*.mp3` when appearance is arcade.
 * - Feature flag controlled: `customNotificationSoundsEnabled` in environment.
 * - Cooldown/idempotency to avoid bursts and duplicates.
 * - Preloads buffers after the first user gesture.
 * - One master volume for every sound it plays, notifications and chat alike, kept on this
 *   device (`localStorage`).
 */
@Injectable({ providedIn: 'root' })
export class NotificationSoundEngineService {
  private readonly appearanceService = inject(AppearanceService, { optional: true });
  private readonly destroyRef = inject(DestroyRef);
  private readonly customSoundsEnabledState = signal<boolean>(this.loadFeatureFlagInitial());
  private readonly userSoundEnabledState = signal<boolean>(true);

  private readonly volumeState = signal<number>(readStoredVolume());

  readonly customSoundsEnabled = this.customSoundsEnabledState.asReadonly();
  readonly userSoundEnabled = this.userSoundEnabledState.asReadonly();
  /** Master volume, 0 to 100, of every sound this engine plays. */
  readonly volume = this.volumeState.asReadonly();

  /** Cache of decoded audio buffers keyed by `mode:kind`. */
  private readonly bufferCache = new Map<string, AudioBuffer>();
  private readonly seenEventIds = new Set<string>();
  private lastPlayedTimestamp = 0;
  private activeSource: AudioBufferSourceNode | null = null;
  private audioContext: AudioContext | null = null;
  /** Node between every sound and the speakers; it carries the master volume. */
  private masterGain: GainNode | null = null;

  constructor() {
    this.preloadOnFirstGesture();
    onSessionReset(() => this.resetSession());
  }

  /** Current sound mode derived from appearance. */
  soundMode(): NotificationSoundMode {
    return this.appearanceService?.appearance() === 'sober' ? 'Sobrio' : 'Arcade';
  }

  isSoberMode(): boolean {
    return this.soundMode() === 'Sobrio';
  }

  setUserSoundEnabled(enabled: boolean): void {
    this.userSoundEnabledState.set(enabled);
  }

  /**
   * Sets the master volume and saves it on this device. A blocked storage (private window)
   * keeps the volume for this session only.
   */
  setVolume(volume: number): void {
    const next = clampVolume(volume);
    this.volumeState.set(next);
    if (this.masterGain) {
      this.masterGain.gain.value = volumeToGain(next);
    }
    try {
      globalThis.localStorage?.setItem(NOTIFICATION_VOLUME_STORAGE_KEY, String(next));
    } catch {
      // Storage blocked: the volume still applies until the page closes.
    }
  }

  /**
   * Plays one sample at the current volume, so the person hears the level just picked. It stays
   * silent while the sounds are muted, so a muted app never makes noise.
   *
   * The sample leaves the cooldown alone: a sound that arrives right after it still plays.
   *
   * @returns true if playback was attempted, false at volume 0 or while muted.
   */
  previewVolume(): boolean {
    if (!this.userSoundEnabledState() || this.volumeState() === 0) {
      return false;
    }
    if (!this.customSoundsEnabledState()) {
      playFallbackSynthChime(volumeToGain(this.volumeState()));
      return true;
    }
    return this.playFileAudio('Sistema', this.soundMode());
  }

  /**
   * Plays a local sound file at the master volume, for the sounds that are not notifications
   * (the chat soundboard). Nothing plays while the sounds are muted or at volume 0.
   *
   * @returns true if playback was attempted.
   */
  playLocalSound(path: string): boolean {
    if (!this.userSoundEnabledState()) {
      return false;
    }
    const gain = volumeToGain(this.volumeState());
    if (gain <= 0) {
      return false;
    }
    try {
      const audio = new Audio(path);
      audio.volume = gain;
      void audio.play().catch(() => undefined);
      return true;
    } catch {
      return false;
    }
  }

  /**
   * Plays a notification/chat sound for the given kind.
   * @returns true if playback was attempted, false if suppressed.
   */
  playSound(kind: NotificationSoundKind, eventId?: string | null): boolean {
    if (!this.userSoundEnabledState()) {
      return false;
    }
    if (this.volumeState() === 0) {
      return false;
    }

    const now = Date.now();
    if (eventId) {
      if (this.seenEventIds.has(eventId)) {
        return false;
      }
      this.rememberEventId(eventId);
    }

    if (now - this.lastPlayedTimestamp < AUDIO_COOLDOWN_MS) {
      return false;
    }

    this.lastPlayedTimestamp = now;

    if (!this.customSoundsEnabledState()) {
      playFallbackSynthChime(volumeToGain(this.volumeState()));
      return true;
    }

    return this.playFileAudio(kind, this.soundMode());
  }

  setCustomSoundsEnabled(enabled: boolean): void {
    this.customSoundsEnabledState.set(enabled);
  }

  resetState(): void {
    this.lastPlayedTimestamp = 0;
    this.seenEventIds.clear();
    this.stopActiveAudio();
  }

  resetSession(): void {
    this.resetState();
    this.customSoundsEnabledState.set(this.loadFeatureFlagInitial());
    this.userSoundEnabledState.set(true);
  }

  preloadAllBuffers(): void {
    if (typeof window === 'undefined' || typeof fetch === 'undefined') {
      return;
    }
    const mode = this.soundMode();
    for (const kind of NOTIFICATION_SOUND_KINDS) {
      this.loadBuffer(kind, mode).catch(() => undefined);
    }
  }

  private preloadOnFirstGesture(): void {
    if (typeof window === 'undefined') {
      return;
    }
    const listeners = new AbortController();
    this.destroyRef.onDestroy(() => listeners.abort());
    const preload = (): void => {
      listeners.abort();
      this.preloadAllBuffers();
    };
    for (const gesture of ['pointerdown', 'keydown']) {
      window.addEventListener(gesture, preload, {
        capture: true,
        passive: true,
        signal: listeners.signal,
      });
    }
  }

  private playFileAudio(kind: NotificationSoundKind, mode: NotificationSoundMode): boolean {
    try {
      const ctx = this.getOrCreateAudioContext();
      if (!ctx) {
        return this.playHtmlAudioFallback(kind, mode);
      }

      if (ctx.state === 'suspended') {
        ctx.resume().catch(() => undefined);
      }

      const cacheKey = `${mode}:${kind}`;
      const cachedBuffer = this.bufferCache.get(cacheKey);
      if (cachedBuffer) {
        this.stopActiveAudio();
        const source = ctx.createBufferSource();
        source.buffer = cachedBuffer;
        source.connect(this.outputFor(ctx));
        source.onended = (): void => {
          if (this.activeSource === source) {
            this.activeSource = null;
          }
        };
        this.activeSource = source;
        source.start(0);
        return true;
      }

      this.loadBuffer(kind, mode)
        .then(buffer => {
          if (!buffer || !this.audioContext) {
            return;
          }
          this.stopActiveAudio();
          const source = this.audioContext.createBufferSource();
          source.buffer = buffer;
          source.connect(this.outputFor(this.audioContext));
          source.onended = (): void => {
            if (this.activeSource === source) {
              this.activeSource = null;
            }
          };
          this.activeSource = source;
          source.start(0);
        })
        .catch(() => {
          this.playHtmlAudioFallback(kind, mode);
        });

      return true;
    } catch {
      return this.playHtmlAudioFallback(kind, mode);
    }
  }

  private playHtmlAudioFallback(kind: NotificationSoundKind, mode: NotificationSoundMode): boolean {
    try {
      const audio = new Audio(soundAssetPath(kind, mode));
      audio.volume = volumeToGain(this.volumeState());
      audio.play().catch(() => undefined);
      return true;
    } catch {
      playFallbackSynthChime(volumeToGain(this.volumeState()));
      return false;
    }
  }

  /**
   * Where a sound connects: the master volume node, created once per audio context. Without
   * gain support it falls back to the speakers, at full volume.
   */
  private outputFor(ctx: AudioContext): AudioNode {
    if (this.masterGain?.context === ctx) {
      return this.masterGain;
    }
    try {
      const master = ctx.createGain();
      master.gain.value = volumeToGain(this.volumeState());
      master.connect(ctx.destination);
      this.masterGain = master;
      return master;
    } catch {
      return ctx.destination;
    }
  }

  private stopActiveAudio(): void {
    if (this.activeSource) {
      try {
        this.activeSource.stop();
        this.activeSource.disconnect();
      } catch {
        // Source node may already be stopped.
      }
      this.activeSource = null;
    }
  }

  private async loadBuffer(
    kind: NotificationSoundKind,
    mode: NotificationSoundMode,
  ): Promise<AudioBuffer | null> {
    const cacheKey = `${mode}:${kind}`;
    const existing = this.bufferCache.get(cacheKey);
    if (existing) {
      return existing;
    }

    const ctx = this.getOrCreateAudioContext();
    if (!ctx) {
      return null;
    }

    const response = await fetch(soundAssetPath(kind, mode));
    const arrayBuffer = await response.arrayBuffer();
    const audioBuffer = await ctx.decodeAudioData(arrayBuffer);
    this.bufferCache.set(cacheKey, audioBuffer);
    return audioBuffer;
  }

  private getOrCreateAudioContext(): AudioContext | null {
    if (this.audioContext && this.audioContext.state !== 'closed') {
      return this.audioContext;
    }
    const audioContextClass =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!audioContextClass) {
      return null;
    }
    try {
      this.audioContext = new audioContextClass();
      return this.audioContext;
    } catch {
      return null;
    }
  }

  private loadFeatureFlagInitial(): boolean {
    return environment.customNotificationSoundsEnabled ?? true;
  }

  private rememberEventId(eventId: string): void {
    this.seenEventIds.add(eventId);
    if (this.seenEventIds.size > 200) {
      const oldest = this.seenEventIds.values().next().value;
      if (oldest) {
        this.seenEventIds.delete(oldest);
      }
    }
  }
}
