import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  model,
  output,
  signal,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericIcon,
  GenericModal,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';

/** One image of the lightbox: its display name (also its alt text) and its signed URL once known. */
export interface LightboxImage {
  readonly id: string;
  readonly name: string;
  /** Signed download URL; `undefined` while it is still being requested. */
  readonly url: string | undefined;
  /** The signed URL could not be obtained. */
  readonly failed: boolean;
}

/**
 * Large preview of the image attachments of a post, in a kit modal. The kit modal closes on Esc and
 * on the backdrop, traps focus and returns it to the thumbnail that opened it; here the arrow keys
 * and the previous/next buttons move between the images.
 *
 * ```html
 * <app-image-lightbox [(open)]="open" [(index)]="index" [images]="images()" />
 * ```
 */
@Component({
  selector: 'app-image-lightbox',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericIcon,
    GenericModal,
    GenericSpinner,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './image-lightbox.component.html',
  styleUrl: './image-lightbox.component.css',
})
export class ImageLightboxComponent {
  /** Images that can be browsed, in display order. */
  readonly images = input<readonly LightboxImage[]>([]);

  /** Whether the preview is on screen. */
  readonly open = model(false);

  /** Position of the image being shown. */
  readonly index = model(0);

  /** Emits the id of the image whose download the person asked for. */
  readonly downloadRequested = output<string>();

  /** Ids whose bytes could not be drawn (expired or broken URL). */
  private readonly brokenIds = signal<ReadonlySet<string>>(new Set());

  protected readonly current = computed(() => this.images()[this.index()] ?? null);
  protected readonly title = computed(() => this.current()?.name ?? '');
  protected readonly hasSeveral = computed(() => this.images().length > 1);
  protected readonly position = computed(() => ({
    current: this.index() + 1,
    total: this.images().length,
  }));
  protected readonly isBroken = computed(() => {
    const image = this.current();
    return !!image && (image.failed || this.brokenIds().has(image.id));
  });

  /** Shows the previous image, wrapping around to the last one. */
  previous(): void {
    this.move(-1);
  }

  /** Shows the next image, wrapping around to the first one. */
  next(): void {
    this.move(1);
  }

  /** Records that the browser could not draw the current image. */
  protected onImageError(id: string): void {
    this.brokenIds.update(ids => new Set(ids).add(id));
  }

  /** Arrow keys browse the gallery; they do nothing with a single image. */
  protected onArrow(event: Event, step: -1 | 1): void {
    if (!this.hasSeveral()) {
      return;
    }
    event.preventDefault();
    this.move(step);
  }

  private move(step: -1 | 1): void {
    const total = this.images().length;
    if (total < 2) {
      return;
    }
    this.index.set((this.index() + step + total) % total);
  }
}
