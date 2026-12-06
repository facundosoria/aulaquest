import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  effect,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';

/** Milliseconds between two reads of the camera picture. */
const READ_EVERY_MS = 250;

/** The same code is not reported again before this many milliseconds, while it stays in sight. */
const SAME_CODE_QUIET_MS = 2500;

/** A code the browser found in the picture. */
interface DetectedCode {
  rawValue: string;
}

/** The part of the browser `BarcodeDetector` this reader uses. */
interface CodeDetector {
  detect(source: HTMLVideoElement): Promise<DetectedCode[]>;
}

/** Constructor of the browser `BarcodeDetector`, which TypeScript does not describe yet. */
type CodeDetectorConstructor = new (options: { formats: string[] }) => CodeDetector;

/** Why the camera could not be used. */
export type QrReaderFailure = 'unsupported' | 'denied';

/**
 * Whether this browser can read QR codes with the camera inside the page: it needs the
 * built-in `BarcodeDetector`, camera access and a secure page (https or localhost).
 */
export function qrReaderSupported(view: (Window & typeof globalThis) | null): boolean {
  return (
    !!view &&
    view.isSecureContext &&
    'BarcodeDetector' in view &&
    typeof view.navigator.mediaDevices?.getUserMedia === 'function'
  );
}

/**
 * Camera view that reads QR codes with the detector built into the browser, without any extra
 * library. It reads while `active` is true and keeps reading after each code: the parent turns it
 * off when a code is the one it wanted. A code that stays in sight is not reported again right
 * away, so a wrong code gives one notice, not one every read.
 */
@Component({
  selector: 'app-attendance-qr-reader',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <video #camera class="camera" playsinline muted [attr.aria-label]="label()"></video>
  `,
  styles: `
    :host {
      display: block;
    }

    .camera {
      display: block;
      width: 100%;
      aspect-ratio: 1;
      object-fit: cover;
      border-radius: var(--radius-card);
      background: var(--bg-surface);
    }
  `,
})
export class AttendanceQrReaderComponent {
  private readonly document = inject(DOCUMENT);

  /** Whether the camera is on and reading. */
  readonly active = input<boolean>(false);
  /** Accessible name of the camera view. */
  readonly label = input<string>('');

  /** Text of the QR that was read. */
  readonly scanned = output<string>();
  /** The camera could not be used. */
  readonly failed = output<QrReaderFailure>();

  private readonly camera = viewChild<ElementRef<HTMLVideoElement>>('camera');
  private stream: MediaStream | null = null;
  private timer: ReturnType<typeof setInterval> | null = null;
  private reading = false;
  /** Bumped by every start and stop: a start that resolves late knows it is no longer wanted. */
  private generation = 0;
  private lastCode = '';
  private lastCodeAt = 0;

  constructor() {
    effect(() => {
      if (this.active()) void this.start();
      else this.stop();
    });
    inject(DestroyRef).onDestroy(() => this.stop());
  }

  private async start(): Promise<void> {
    const view = this.document.defaultView;
    if (!view || !qrReaderSupported(view)) {
      this.failed.emit('unsupported');
      return;
    }
    if (this.stream) return;
    const generation = ++this.generation;
    let stream: MediaStream;
    try {
      stream = await view.navigator.mediaDevices.getUserMedia({
        video: { facingMode: 'environment' },
        audio: false,
      });
    } catch {
      if (generation === this.generation) this.failed.emit('denied');
      return;
    }
    // Turned off, or turned on again, while the browser asked for the camera: this one is stale.
    const video = this.camera()?.nativeElement;
    if (generation !== this.generation || !this.active() || !video) {
      stream.getTracks().forEach(track => track.stop());
      return;
    }
    this.stream = stream;
    this.lastCode = '';
    video.srcObject = stream;
    await video.play().catch(() => undefined);
    if (generation !== this.generation) return;
    const Detector = (view as unknown as { BarcodeDetector: CodeDetectorConstructor })
      .BarcodeDetector;
    const detector = new Detector({ formats: ['qr_code'] });
    this.timer = setInterval(() => void this.read(detector, video), READ_EVERY_MS);
  }

  private async read(detector: CodeDetector, video: HTMLVideoElement): Promise<void> {
    if (this.reading || video.readyState < 2) return;
    this.reading = true;
    try {
      const codes = await detector.detect(video);
      const text = codes[0]?.rawValue;
      if (text && this.active() && this.isNew(text)) this.scanned.emit(text);
    } catch {
      // A picture the detector could not read: the next one is tried.
    } finally {
      this.reading = false;
    }
  }

  /** Whether a code is worth reporting: another one, or the same one after a while. */
  private isNew(text: string): boolean {
    const now = Date.now();
    if (text === this.lastCode && now - this.lastCodeAt < SAME_CODE_QUIET_MS) return false;
    this.lastCode = text;
    this.lastCodeAt = now;
    return true;
  }

  private stop(): void {
    this.generation++;
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
    this.stream?.getTracks().forEach(track => track.stop());
    this.stream = null;
    const video = this.camera()?.nativeElement;
    if (video) video.srcObject = null;
  }
}
