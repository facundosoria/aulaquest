import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import { GenericButton, GenericCallout, GenericModal } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../a11y/overlay-focus.directive';
import { TPipe } from '../../i18n';

/** Width over height of the banner. The profile banner is rendered with the same ratio. */
export const BANNER_ASPECT_RATIO = 6;

/** Widest the exported banner gets by default; smaller sources are never upscaled. */
const BANNER_OUTPUT_WIDTH = 1800;
const OUTPUT_TYPE = 'image/jpeg';
const OUTPUT_QUALITY = 0.9;
const MIN_ZOOM = 1;
const MAX_ZOOM = 3;
const ZOOM_STEP = 0.1;
/** Share of the draggable range one arrow key press moves. */
const KEY_STEP = 0.04;

interface Geometry {
  /** Frame size. */
  readonly width: number;
  readonly height: number;
  /** Displayed image size, never smaller than the frame. */
  readonly imageWidth: number;
  readonly imageHeight: number;
  /** Offset of the image inside the frame (zero or negative). */
  readonly left: number;
  readonly top: number;
  /** Displayed pixels per source pixel. */
  readonly scale: number;
}

const clamp01 = (value: number): number => Math.min(1, Math.max(0, value));

/**
 * Lets the user choose which part of a picked image (banner or profile photo) is shown: drag to move it, optional
 * zoom. The visible area is exported as a new file with the configured ratio, so what the user sees
 * in the frame is what ends up on the profile.
 */
@Component({
  selector: 'app-image-crop-dialog',
  standalone: true,
  imports: [GenericButton, GenericCallout, GenericModal, OverlayFocusDirective, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-modal
      size="md"
      [open]="true"
      [title]="keyPrefix() + '.adjust.title' | t"
      [subtitle]="keyPrefix() + '.adjust.subtitle' | t"
      [closeLabel]="keyPrefix() + '.adjust.cancel' | t"
      [dismissable]="!busy()"
      (closed)="cancel()"
    >
      <div
        #frame
        class="frame"
        tabindex="0"
        role="application"
        [attr.aria-label]="keyPrefix() + '.adjust.frameLabel' | t"
        [class.dragging]="dragging()"
        [class.round]="round()"
        [style.aspect-ratio]="aspectRatio()"
        [style.max-width.px]="maxFrameWidth()"
        (pointerdown)="startDrag($event)"
        (pointermove)="drag($event)"
        (pointerup)="endDrag($event)"
        (pointercancel)="endDrag($event)"
        (keydown)="onKey($event)"
      >
        @if (imageUrl(); as url) {
          <img
            #image
            alt=""
            draggable="false"
            [src]="url"
            [style.width.px]="geometry()?.imageWidth"
            [style.height.px]="geometry()?.imageHeight"
            [style.left.px]="geometry()?.left"
            [style.top.px]="geometry()?.top"
            (load)="onImageLoad(image)"
            (error)="loadFailed.set(true)"
          />
        }
      </div>

      @if (loadFailed()) {
        <generic-callout tone="danger" density="compact">
          {{ keyPrefix() + '.errors.invalid' | t }}
        </generic-callout>
      } @else {
        <p class="hint">{{ keyPrefix() + '.adjust.hint' | t }}</p>
        <div class="zoom">
          <span>{{ keyPrefix() + '.adjust.zoom' | t }}</span>
          <div class="zoom-controls">
            <generic-button
              variant="quiet"
              size="sm"
              [disabled]="busy() || zoom() <= minZoom"
              (click)="adjustZoom(-zoomStep)"
            >
              {{ keyPrefix() + '.adjust.zoomOut' | t }}
            </generic-button>
            <output class="zoom-value" [attr.aria-label]="keyPrefix() + '.adjust.zoomValue' | t">
              {{ zoomPercent() }}%
            </output>
            <generic-button
              variant="quiet"
              size="sm"
              [disabled]="busy() || zoom() >= maxZoom"
              (click)="adjustZoom(zoomStep)"
            >
              {{ keyPrefix() + '.adjust.zoomIn' | t }}
            </generic-button>
          </div>
        </div>
      }
      @if (exportFailed()) {
        <generic-callout tone="danger" density="compact">
          {{ keyPrefix() + '.errors.exportFailed' | t }}
        </generic-callout>
      }
      @if (uploadError()) {
        <generic-callout tone="danger" density="compact">{{ uploadError() }}</generic-callout>
      }

      <div footer class="actions">
        <generic-button variant="ghost" [disabled]="busy()" (click)="cancel()">
          {{ keyPrefix() + '.adjust.cancel' | t }}
        </generic-button>
        <generic-button
          variant="primary"
          [disabled]="busy() || !geometry() || loadFailed()"
          (click)="apply()"
        >
          {{ keyPrefix() + (busy() ? '.adjust.applying' : '.adjust.apply') | t }}
        </generic-button>
      </div>
    </generic-modal>
  `,
  styleUrl: './image-crop-dialog.component.css',
})
export class ImageCropDialogComponent {
  private readonly destroyRef = inject(DestroyRef);
  private readonly frame = viewChild.required<ElementRef<HTMLElement>>('frame');
  private readonly image = viewChild<ElementRef<HTMLImageElement>>('image');

  /** The image the user picked. */
  readonly source = input.required<File>();
  /** Width over height of the frame and of the exported image. */
  readonly aspectRatio = input(BANNER_ASPECT_RATIO);
  /** Widest the exported image gets; smaller sources are never upscaled. */
  readonly outputWidth = input(BANNER_OUTPUT_WIDTH);
  readonly fileName = input('banner.jpg');
  /** i18n prefix holding the `adjust.*` and `errors.*` texts, e.g. `profile.banner`. */
  readonly keyPrefix = input('profile.banner');
  /** Masks the frame as a circle, for pictures that are shown round. */
  readonly round = input(false);
  /** Caps the frame width in px, so a square frame does not fill the whole drawer. */
  readonly maxFrameWidth = input<number | null>(null);
  /** True while the adjusted image is being uploaded by the container. */
  readonly uploading = input(false);
  /** Upload error reported by the container; the crop stays open so it can be retried. */
  readonly uploadError = input<string | null>(null);
  /** Emits the cropped image, ready to upload. */
  readonly applied = output<File>();
  readonly cancelled = output<void>();

  protected readonly minZoom = MIN_ZOOM;
  protected readonly maxZoom = MAX_ZOOM;
  protected readonly zoomStep = ZOOM_STEP;
  protected readonly imageUrl = signal<string | null>(null);
  protected readonly loadFailed = signal(false);
  protected readonly exportFailed = signal(false);
  private readonly exporting = signal(false);
  protected readonly busy = computed(() => this.exporting() || this.uploading());
  protected readonly dragging = signal(false);
  protected readonly zoom = signal(1);
  protected readonly zoomPercent = computed(() => Math.round(this.zoom() * 100));

  private readonly natural = signal<{ width: number; height: number } | null>(null);
  private readonly frameWidth = signal(0);
  /** Which part of the overflow is hidden on each axis: 0 shows the start, 1 the end. */
  private readonly focusX = signal(0.5);
  private readonly focusY = signal(0.5);
  private dragStart: { x: number; y: number; focusX: number; focusY: number } | null = null;
  private sourceVersion = 0;
  private closed = false;

  protected readonly geometry = computed<Geometry | null>(() => {
    const natural = this.natural();
    const width = this.frameWidth();
    if (!natural || width <= 0) return null;
    const height = width / this.aspectRatio();
    const scale = Math.max(width / natural.width, height / natural.height) * this.zoom();
    const imageWidth = natural.width * scale;
    const imageHeight = natural.height * scale;
    return {
      width,
      height,
      imageWidth,
      imageHeight,
      left: -(imageWidth - width) * this.focusX(),
      top: -(imageHeight - height) * this.focusY(),
      scale,
    };
  });

  constructor() {
    effect(onCleanup => {
      const url = URL.createObjectURL(this.source());
      this.sourceVersion += 1;
      this.closed = false;
      this.imageUrl.set(url);
      this.natural.set(null);
      this.loadFailed.set(false);
      this.exportFailed.set(false);
      this.exporting.set(false);
      this.dragging.set(false);
      this.zoom.set(1);
      this.focusX.set(0.5);
      this.focusY.set(0.5);
      this.dragStart = null;
      onCleanup(() => URL.revokeObjectURL(url));
    });

    afterNextRender(() => {
      const element = this.frame().nativeElement;
      this.frameWidth.set(element.clientWidth);
      const observer = new ResizeObserver(() => this.frameWidth.set(element.clientWidth));
      observer.observe(element);
      this.destroyRef.onDestroy(() => observer.disconnect());
    });
  }

  protected onImageLoad(image: HTMLImageElement): void {
    this.natural.set({ width: image.naturalWidth, height: image.naturalHeight });
  }

  protected cancel(): void {
    if (this.busy()) return;
    this.closed = true;
    this.cancelled.emit();
  }

  protected adjustZoom(delta: number): void {
    this.zoom.update(value =>
      Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, Math.round((value + delta) * 10) / 10)),
    );
  }

  protected startDrag(event: PointerEvent): void {
    if (event.button !== 0 || this.busy() || !this.geometry()) return;
    (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
    this.dragStart = {
      x: event.clientX,
      y: event.clientY,
      focusX: this.focusX(),
      focusY: this.focusY(),
    };
    this.dragging.set(true);
  }

  protected drag(event: PointerEvent): void {
    const start = this.dragStart;
    const geometry = this.geometry();
    if (!start || !geometry) return;
    const overflowX = geometry.imageWidth - geometry.width;
    const overflowY = geometry.imageHeight - geometry.height;
    // Dragging the image right shows more of its left side, hence the minus.
    if (overflowX > 0)
      this.focusX.set(clamp01(start.focusX - (event.clientX - start.x) / overflowX));
    if (overflowY > 0)
      this.focusY.set(clamp01(start.focusY - (event.clientY - start.y) / overflowY));
  }

  protected endDrag(event: PointerEvent): void {
    if (!this.dragStart) return;
    this.dragStart = null;
    this.dragging.set(false);
    const target = event.currentTarget as HTMLElement;
    if (target.hasPointerCapture(event.pointerId)) target.releasePointerCapture(event.pointerId);
  }

  protected onKey(event: KeyboardEvent): void {
    if (this.busy()) return;
    const moves: Record<string, [number, number]> = {
      ArrowLeft: [KEY_STEP, 0],
      ArrowRight: [-KEY_STEP, 0],
      ArrowUp: [0, KEY_STEP],
      ArrowDown: [0, -KEY_STEP],
    };
    const move = moves[event.key];
    if (!move) return;
    event.preventDefault();
    this.focusX.update(value => clamp01(value + move[0]));
    this.focusY.update(value => clamp01(value + move[1]));
  }

  /** Draws the visible area on a canvas and emits it as a file. */
  protected async apply(): Promise<void> {
    const geometry = this.geometry();
    const image = this.image()?.nativeElement;
    if (!geometry || !image || this.busy()) return;

    const sourceVersion = this.sourceVersion;
    this.exporting.set(true);
    this.exportFailed.set(false);
    const blob = await this.crop(image, geometry);
    if (this.destroyRef.destroyed || this.closed || sourceVersion !== this.sourceVersion) return;
    this.exporting.set(false);
    if (!blob) {
      this.exportFailed.set(true);
      return;
    }
    this.applied.emit(new File([blob], this.fileName(), { type: OUTPUT_TYPE }));
  }

  private crop(image: HTMLImageElement, geometry: Geometry): Promise<Blob | null> {
    const sourceWidth = geometry.width / geometry.scale;
    const sourceHeight = geometry.height / geometry.scale;
    const width = Math.min(this.outputWidth(), Math.round(sourceWidth));
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = Math.round(width / this.aspectRatio());
    const context = canvas.getContext('2d');
    if (!context) return Promise.resolve(null);
    // JPEG has no alpha: a transparent PNG would turn black.
    context.fillStyle = '#fff';
    context.fillRect(0, 0, canvas.width, canvas.height);
    context.drawImage(
      image,
      -geometry.left / geometry.scale,
      -geometry.top / geometry.scale,
      sourceWidth,
      sourceHeight,
      0,
      0,
      canvas.width,
      canvas.height,
    );
    return new Promise(resolve => canvas.toBlob(resolve, OUTPUT_TYPE, OUTPUT_QUALITY));
  }
}
