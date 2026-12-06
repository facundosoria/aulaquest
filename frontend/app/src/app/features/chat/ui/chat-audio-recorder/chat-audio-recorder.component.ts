import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericIconButton,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { CHAT_AUDIO_MAX_BYTES } from '../../data-access/chat.models';
import { formatAudioDuration } from '../chat-audio-message/chat-audio-message.component';

/** A voice note ready to be sent. */
export interface ChatRecordedAudio {
  readonly blob: Blob;
  readonly durationMs: number;
}

/** Where the recorder is: waiting, asking for the microphone, recording or showing the take. */
type RecorderPhase = 'idle' | 'starting' | 'recording' | 'preview';

/** Why there is nothing to record or send. */
type RecorderProblem = 'unsupported' | 'denied' | 'device' | 'tooLarge' | 'empty';

/** Formats the backend stores, best first. Whatever the browser picks must be one of them. */
const MIME_CANDIDATES = [
  'audio/webm;codecs=opus',
  'audio/webm',
  'audio/ogg;codecs=opus',
  'audio/ogg',
];

/** Number of decorative waveform bars shown during recording. */
const WAVE_BAR_COUNT = 24;

/**
 * Records a voice note with the microphone: ask for permission, record with a running time,
 * stop or cancel, listen to the take and send or discard it. The browser keeps the microphone only
 * while recording: every track is stopped and the preview URL freed when the take ends or the
 * component goes away. It reads no service; the container uploads what `recorded` hands up.
 */
@Component({
  selector: 'app-chat-audio-recorder',
  standalone: true,
  imports: [GenericButton, GenericButtonStyle, GenericCallout, GenericIconButton, TPipe],
  template: `
    <section
      class="recorder"
      [class.recorder--recording]="phase() === 'recording'"
      [class.recorder--preview]="phase() === 'preview'"
      [attr.aria-label]="'chat.audio.recorderLabel' | t"
    >
      <p class="recorder__sr-status" role="status">
        @switch (phase()) {
          @case ('starting') {
            {{ 'chat.audio.asking' | t }}
          }
          @case ('recording') {
            {{ 'chat.audio.recording' | t: { time: elapsedText() } }}
          }
          @case ('preview') {
            {{ 'chat.audio.ready' | t: { time: elapsedText() } }}
          }
          @default {
            {{ 'chat.audio.idle' | t }}
          }
        }
      </p>

      @switch (phase()) {
        @case ('recording') {
          <div class="recorder__recording">
            <div class="recorder__rec-header" aria-hidden="true">
              <span class="recorder__dot"></span>
              <span class="recorder__rec-label">
                {{ 'chat.audio.recording' | t: { time: elapsedText() } }}
              </span>
            </div>
            <button
              genericIconButton
              size="sm"
              class="recorder__cancel"
              type="button"
              [attr.aria-label]="'chat.audio.cancel' | t"
              [attr.title]="'chat.audio.cancel' | t"
              (click)="cancel()"
            >
              <svg
                width="14"
                height="14"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
                aria-hidden="true"
              >
                <path d="M18 6 6 18M6 6l12 12" />
              </svg>
            </button>
          </div>
          <div class="recorder__wave">
            @for (h of waveHeights; track $index) {
              <span
                class="recorder__bar"
                [style.--bar-h.px]="h"
                [style.animation-delay.ms]="$index * 40"
                aria-hidden="true"
              ></span>
            }
          </div>
        }
        @case ('preview') {
          @if (previewUrl(); as url) {
            <audio
              #previewAudio
              [src]="url"
              (ended)="previewPlaying.set(false)"
              [attr.aria-label]="'chat.audio.previewLabel' | t"
            >
              {{ 'chat.audio.noPlayer' | t }}
            </audio>
            <div class="recorder__preview">
              <button
                genericIconButton
                size="sm"
                class="recorder__discard"
                type="button"
                [disabled]="busy()"
                [attr.aria-label]="'chat.audio.discard' | t"
                [attr.title]="'chat.audio.discard' | t"
                (click)="discard()"
              >
                <svg
                  width="14"
                  height="14"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="2"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                  aria-hidden="true"
                >
                  <path d="M18 6 6 18M6 6l12 12" />
                </svg>
              </button>
              <div class="recorder__preview-bar">
                <button
                  genericButton
                  variant="quiet"
                  class="recorder__play-btn"
                  type="button"
                  (click)="togglePreview(previewAudio)"
                  [attr.aria-label]="
                    (previewPlaying() ? 'chat.audio.previewPause' : 'chat.audio.previewPlay') | t
                  "
                >
                  @if (previewPlaying()) {
                    <svg
                      width="12"
                      height="14"
                      viewBox="0 0 12 14"
                      fill="currentColor"
                      aria-hidden="true"
                    >
                      <rect x="0" y="0" width="4" height="14" rx="1" />
                      <rect x="8" y="0" width="4" height="14" rx="1" />
                    </svg>
                  } @else {
                    <svg
                      width="12"
                      height="14"
                      viewBox="0 0 12 14"
                      fill="currentColor"
                      aria-hidden="true"
                    >
                      <path d="M1 1l10 6-10 6V1z" />
                    </svg>
                  }
                </button>
                <div class="recorder__preview-visual">
                  <div class="recorder__wave recorder__wave--preview" aria-hidden="true">
                    @for (h of waveHeights; track $index) {
                      <span class="recorder__bar" [style.--bar-h.px]="h"></span>
                    }
                  </div>
                  <span class="recorder__track-time">{{ elapsedText() }}</span>
                </div>
              </div>
            </div>
          }
        }
        @default {
          @if (phase() === 'starting') {
            <p class="recorder__starting" aria-hidden="true">{{ 'chat.audio.asking' | t }}</p>
          }
        }
      }

      @if (problem(); as reason) {
        <generic-callout tone="danger" [title]="'chat.audio.errorTitle' | t">
          <p>{{ 'chat.audio.errors.' + reason | t }}</p>
        </generic-callout>
      }
      @if (error(); as message) {
        <generic-callout tone="danger" [title]="'chat.audio.errorTitle' | t">
          <p>{{ message }}</p>
        </generic-callout>
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
    }

    .recorder__sr-status {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip: rect(0, 0, 0, 0);
      white-space: nowrap;
    }

    .recorder {
      display: grid;
      gap: var(--space-2);
      padding: var(--space-2) var(--space-3);
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-control, 0.375rem);
      background: var(--tpi-surface);
      transition:
        border-color 0.15s,
        background 0.15s;
    }

    .recorder--preview {
      border-color: var(--tpi-primary);
      background: color-mix(in srgb, var(--tpi-primary) 6%, var(--tpi-surface));
    }

    /* ── Recording header: dot + label ── */
    .recorder__recording {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-2);
    }

    .recorder__rec-header {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      min-width: 0;
    }

    .recorder__cancel {
      flex: 0 0 auto;
      border: 0;
      background: transparent;
      box-shadow: none;
    }

    .recorder__dot {
      width: 8px;
      height: 8px;
      border-radius: 50%;
      background: var(--tpi-danger);
      flex-shrink: 0;
      animation: rec-blink 1s step-end infinite;
    }

    @keyframes rec-blink {
      0%,
      100% {
        opacity: 1;
      }
      50% {
        opacity: 0;
      }
    }

    .recorder__rec-label {
      font-size: var(--fs-small);
      color: var(--tpi-danger);
      font-weight: 500;
    }

    /* ── Waveform bars ── */
    .recorder__wave {
      display: flex;
      align-items: center;
      gap: 3px;
      height: 28px;
      overflow: hidden;
    }

    .recorder__bar {
      display: block;
      width: 3px;
      height: var(--bar-h, 8px);
      border-radius: 2px;
      background: var(--tpi-danger);
      opacity: 0.75;
      animation: wave-bounce 0.9s ease-in-out infinite alternate;
    }

    .recorder__wave--preview {
      height: 24px;
      flex: 1;
      min-width: 0;
    }

    .recorder__wave--preview .recorder__bar {
      background: var(--tpi-primary);
      animation: none;
      opacity: 0.85;
    }

    @keyframes wave-bounce {
      from {
        transform: scaleY(1);
        opacity: 0.75;
      }
      to {
        transform: scaleY(0.25);
        opacity: 0.4;
      }
    }

    /* ── Preview player row ── */
    .recorder__preview {
      position: relative;
      padding-top: 0;
    }

    .recorder__discard {
      position: absolute;
      top: -0.375rem;
      right: 0;
      z-index: 1;
      border: 0;
      background: transparent;
      box-shadow: none;
    }

    .recorder__preview-bar {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      padding-right: 2rem;
    }

    .recorder__play-btn {
      width: 32px !important;
      height: 32px !important;
      border-radius: 50% !important;
      padding: 0 !important;
      flex-shrink: 0;
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--tpi-primary);
    }

    .recorder__preview-visual {
      flex: 1;
      min-width: 0;
      display: flex;
      align-items: center;
      gap: var(--space-2);
    }

    .recorder__track-time {
      flex: 0 0 auto;
      font-size: var(--fs-micro);
      color: var(--tpi-text-secondary);
    }

    .recorder__starting {
      margin: 0;
      font-size: var(--fs-small);
      color: var(--tpi-text-secondary);
    }

    @media (prefers-reduced-motion: reduce) {
      .recorder__dot,
      .recorder__bar {
        animation: none;
      }

      .recorder__dot {
        opacity: 1;
      }

      .recorder__bar {
        opacity: 0.75;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatAudioRecorderComponent {
  /** True while the take is being uploaded and sent. */
  readonly busy = input(false);
  /** Why the last send failed, already in words for the person. */
  readonly error = input<string | null>(null);

  /** The person sends the take. */
  readonly recorded = output<ChatRecordedAudio>();
  /** The person closes the recorder without sending. */
  readonly closed = output<void>();

  readonly phase = signal<RecorderPhase>('idle');
  readonly problem = signal<RecorderProblem | null>(supportsRecording() ? null : 'unsupported');
  readonly elapsedMs = signal(0);
  readonly previewUrl = signal<string | null>(null);
  readonly previewPlaying = signal(false);

  readonly elapsedText = computed(() => formatAudioDuration(this.elapsedMs()));
  readonly canSend = computed(
    () => this.phase() === 'preview' && this.take !== null && !this.busy() && !this.problem(),
  );

  readonly isRecording = computed(
    () => this.phase() === 'recording' || this.phase() === 'starting',
  );

  /** Decorative bar heights for the recording waveform — generated once per instance. */
  readonly waveHeights = Array.from(
    { length: WAVE_BAR_COUNT },
    () => Math.floor(Math.random() * 14) + 4,
  );

  private recorder: MediaRecorder | null = null;
  private stream: MediaStream | null = null;
  private chunks: Blob[] = [];
  private startedAt = 0;
  private timer: ReturnType<typeof setInterval> | null = null;
  private take: ChatRecordedAudio | null = null;
  /** The take was cancelled: what the recorder hands over when it stops is thrown away. */
  private cancelling = false;
  /** When stopping, send the take immediately instead of showing preview. */
  private sendOnStop = false;
  /**
   * Counts the microphone requests. Closing or cancelling bumps it, so a permission granted after
   * that finds a newer number and lets the microphone go instead of recording without a screen.
   */
  private attempt = 0;

  constructor() {
    const injector = inject(Injector);
    inject(DestroyRef).onDestroy(() => {
      this.attempt++;
      this.cancelling = true;
      this.release();
      this.clearTake();
    });
    afterNextRender(
      () => {
        if (this.phase() === 'idle' && !this.problem()) {
          void this.start();
        }
      },
      { injector },
    );
  }

  /** Asks for the microphone and starts recording. */
  async start(): Promise<void> {
    if (!supportsRecording()) {
      this.problem.set('unsupported');
      return;
    }
    this.problem.set(null);
    this.clearTake();
    this.phase.set('starting');
    const attempt = ++this.attempt;
    let stream: MediaStream;
    try {
      stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    } catch (failure) {
      if (attempt !== this.attempt) return;
      this.phase.set('idle');
      this.problem.set(isPermissionDenied(failure) ? 'denied' : 'device');
      return;
    }
    if (attempt !== this.attempt) {
      stream.getTracks().forEach(track => track.stop());
      return;
    }
    this.stream = stream;
    const mimeType = MIME_CANDIDATES.find(type => MediaRecorder.isTypeSupported(type));
    if (!mimeType) {
      this.release();
      this.phase.set('idle');
      this.problem.set('unsupported');
      return;
    }
    this.chunks = [];
    this.cancelling = false;
    const recorder = new MediaRecorder(this.stream, { mimeType });
    recorder.ondataavailable = (event: BlobEvent): void => {
      if (event.data.size > 0) this.chunks.push(event.data);
    };
    recorder.onstop = (): void => this.finish(mimeType);
    this.recorder = recorder;
    this.startedAt = Date.now();
    this.elapsedMs.set(0);
    this.timer = setInterval(() => this.elapsedMs.set(Date.now() - this.startedAt), 250);
    recorder.start();
    this.phase.set('recording');
  }

  /** Ends the take and shows it for listening before sending. */
  stop(): void {
    if (this.recorder?.state === 'recording') this.recorder.stop();
  }

  /** Stops recording and sends the take directly. */
  stopAndSend(): void {
    if (this.phase() !== 'recording') {
      return;
    }
    this.sendOnStop = true;
    this.stop();
  }

  /** Throws the take away while it is being recorded. */
  cancel(): void {
    this.attempt++;
    this.cancelling = true;
    this.sendOnStop = false;
    this.stop();
    this.release();
    this.phase.set('idle');
    this.elapsedMs.set(0);
    this.closed.emit();
  }

  /** Throws away the take already recorded and starts a new one. */
  discard(): void {
    this.clearTake();
    this.problem.set(null);
    this.previewPlaying.set(false);
    this.phase.set('idle');
    this.elapsedMs.set(0);
    void this.start();
  }

  send(): void {
    if (this.take && this.canSend()) this.recorded.emit(this.take);
  }

  /** Forgets the take once it was sent. */
  reset(): void {
    this.discard();
  }

  togglePreview(audio: HTMLAudioElement): void {
    if (audio.paused) {
      this.previewPlaying.set(true);
      void audio.play().catch(() => this.previewPlaying.set(false)); // BUG-5: handle autoplay block
    } else {
      audio.pause();
      this.previewPlaying.set(false);
    }
  }

  private finish(mimeType: string): void {
    const durationMs = Date.now() - this.startedAt;
    const shouldSend = this.sendOnStop;
    this.sendOnStop = false;
    this.release();
    if (this.cancelling) {
      this.chunks = [];
      return;
    }
    const blob = new Blob(this.chunks, { type: mimeType.split(';')[0] });
    this.chunks = [];
    this.elapsedMs.set(durationMs);
    if (blob.size === 0) {
      this.phase.set('idle');
      this.problem.set('empty');
      return;
    }
    this.take = { blob, durationMs };
    if (blob.size > CHAT_AUDIO_MAX_BYTES) {
      this.problem.set('tooLarge');
      this.previewUrl.set(URL.createObjectURL(blob));
      this.phase.set('preview');
      return;
    }
    if (shouldSend) {
      this.recorded.emit(this.take);
      return;
    }
    this.previewUrl.set(URL.createObjectURL(blob));
    this.phase.set('preview');
  }

  /** Lets the microphone go: the browser stops showing that it is in use. */
  private release(): void {
    if (this.timer !== null) {
      clearInterval(this.timer);
      this.timer = null;
    }
    this.stream?.getTracks().forEach(track => track.stop());
    this.stream = null;
    if (this.recorder) {
      this.recorder.ondataavailable = null;
      if (this.recorder.state !== 'inactive') {
        this.recorder.stop();
      }
      this.recorder = null;
    }
  }

  private clearTake(): void {
    const url = this.previewUrl();
    if (url) URL.revokeObjectURL(url);
    this.previewUrl.set(null);
    this.take = null;
  }
}

function supportsRecording(): boolean {
  return (
    typeof MediaRecorder !== 'undefined' &&
    typeof navigator !== 'undefined' &&
    typeof navigator.mediaDevices?.getUserMedia === 'function'
  );
}

function isPermissionDenied(failure: unknown): boolean {
  const name = (failure as { name?: unknown } | null)?.name;
  return name === 'NotAllowedError' || name === 'SecurityError';
}
