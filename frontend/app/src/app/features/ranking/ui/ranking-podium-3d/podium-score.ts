import type { PodiumPresentationFrame } from './podium-scene/presentation';

/** The file is already cut to the stretch the presentation plays. */
const SOUNDTRACK_START_SECONDS = 0;
const SOUNDTRACK_MAX_VOLUME = 0.2;

/** Soundtrack loaded when a presentation starts and shared across its shots. */
export class PodiumScore {
  private audio: HTMLAudioElement | null = null;
  private active = false;
  private allowed = false;
  private revision = 0;
  private hidden = false;
  private visibilityRevision = 0;
  private fadeEnd: number | null = null;

  constructor(private readonly musicVolume: () => number = (): number => 1) {}

  private get volume(): number {
    return Math.min(SOUNDTRACK_MAX_VOLUME, this.musicVolume());
  }

  /** Undefined means the request was superseded and must not change the caller's state. */
  async enable(): Promise<boolean | undefined> {
    if (this.volume === 0) return false;
    const revision = ++this.revision;
    const visibilityRevision = this.visibilityRevision;
    try {
      if (!this.audio) {
        this.audio = new Audio('assets/ranking/audio/podium-epic.webm');
        this.audio.preload = 'none';
        this.audio.addEventListener('timeupdate', this.updateVolume);
      }
      if (!this.active) this.audio.currentTime = SOUNDTRACK_START_SECONDS;
      this.audio.volume = this.volume;
      this.active = true;
      if (!this.hidden) await this.audio.play();
    } catch {
      // Hiding the tab can abort play(). Keep the intent so visibility can resume it.
      if (revision === this.revision && visibilityRevision === this.visibilityRevision)
        this.active = false;
    }
    if (revision !== this.revision) return undefined;
    if (!this.active) return false;
    this.allowed = true;
    return true;
  }

  cue(frame: PodiumPresentationFrame): void {
    if (!this.audio || !this.allowed) return;
    if (!this.active) {
      this.active = true;
      this.audio.currentTime = SOUNDTRACK_START_SECONDS;
      this.audio.volume = this.volume;
      if (!this.hidden) this.playInBackground(this.audio);
    }
    // Do not restart the song when the camera switches to the next student.
    this.fadeEnd = frame.tier === null ? this.audio.currentTime + 4 * (1 - frame.progress) : null;
  }

  stop(): void {
    this.revision++;
    this.active = false;
    this.fadeEnd = null;
    if (this.audio) {
      this.audio.pause();
      this.audio.currentTime = SOUNDTRACK_START_SECONDS;
    }
  }

  pause(hidden: boolean): void {
    if (hidden === this.hidden) return;
    this.hidden = hidden;
    this.visibilityRevision++;
    if (!this.audio || !this.active) return;
    if (hidden) this.audio.pause();
    else this.playInBackground(this.audio);
  }

  private playInBackground(audio: HTMLAudioElement): void {
    const revision = this.revision;
    const visibilityRevision = this.visibilityRevision;
    void audio.play().catch(() => {
      if (revision === this.revision && visibilityRevision === this.visibilityRevision)
        this.active = false;
    });
  }

  dispose(): void {
    this.stop();
    this.audio?.removeEventListener('timeupdate', this.updateVolume);
    this.audio?.removeAttribute('src');
    this.audio?.load();
    this.audio = null;
    this.allowed = false;
  }

  private readonly updateVolume = (): void => {
    if (!this.audio) return;
    const fade =
      this.fadeEnd === null
        ? 1
        : Math.max(0, Math.min(1, (this.fadeEnd - this.audio.currentTime) / 4));
    this.audio.volume = this.volume * fade;
  };
}
