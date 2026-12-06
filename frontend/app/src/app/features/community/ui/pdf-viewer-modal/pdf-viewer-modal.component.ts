import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { GenericButtonStyle, GenericCallout, GenericIcon, GenericModal } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import { safePreviewUrl } from '../../data-access/attachment-preview';

/**
 * Modal dialog displaying an inline PDF preview via an iframe on the signed URL,
 * with actions to download and open in a new tab, and a graceful error fallback.
 */
@Component({
  selector: 'app-pdf-viewer-modal',
  standalone: true,
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericIcon,
    GenericModal,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './pdf-viewer-modal.component.html',
  styleUrl: './pdf-viewer-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PdfViewerModalComponent {
  private readonly sanitizer = inject(DomSanitizer);

  /** Title / filename of the PDF being viewed. */
  readonly title = input<string>('');

  /** Signed preview URL for the PDF. */
  readonly pdfUrl = input<string | null | undefined>(null);

  /** Whether the modal is open. */
  readonly open = model<boolean>(false);

  /** Emits when the user clicks download. */
  readonly downloadRequested = output<void>();

  /** Tracks whether the iframe/content failed to load. */
  readonly hasError = signal<boolean>(false);

  /** Verified safe preview URL. */
  readonly validatedUrl = computed<string | null>(() => safePreviewUrl(this.pdfUrl()));

  /** Safe resource URL for iframe src. */
  readonly safeUrl = computed<SafeResourceUrl | null>(() => {
    const raw = this.validatedUrl();
    return raw ? this.sanitizer.bypassSecurityTrustResourceUrl(raw) : null;
  });

  onLoadError(): void {
    this.hasError.set(true);
  }

  onDownload(): void {
    this.downloadRequested.emit();
  }
}
