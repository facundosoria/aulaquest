import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  model,
  output,
} from '@angular/core';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';

import { GenericButton, GenericCallout, GenericModal, GenericSkeleton } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { formatFileSize } from '../../data-access/help-manuals.models';

/**
 * Preview of a PDF inside the help manuals screen.
 *
 * It takes a PDF source (a URL) and renders it with the browser's native viewer, which already
 * has paging and zoom. The source can be:
 * - a browser object URL (`blob:`) of the file chosen on upload, which needs no backend; or
 * - an object URL of the PDF of an already saved manual, which the screen requests with
 *   `GET /help/manuals/{id}/file`.
 *
 * While the screen requests the file it shows a loading indicator, and if the request fails it
 * shows the message it received; with neither source nor error, the "preview unavailable" state.
 *
 * It closes with the header close button, Escape or a click on the backdrop (no footer close). The object URL is revoked
 * when the source changes, when the dialog closes and when the component is destroyed (the
 * screen removes it from the page on close, so the last one is the one that always runs), so
 * the browser does not keep the blob in memory.
 */
@Component({
  selector: 'app-help-manual-preview-modal',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericModal,
    GenericSkeleton,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './help-manual-preview-modal.component.html',
  styleUrl: './help-manual-preview-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HelpManualPreviewModalComponent {
  private readonly sanitizer = inject(DomSanitizer);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  /** URL of the PDF source. `null` while there is nothing to show. */
  readonly pdfSource = input<string | null>(null);
  /** File name: dialog heading and accessible name of the iframe. */
  readonly fileName = input<string>('');
  /** Audience name, shown once as meta under the title. */
  readonly audience = input<string>('');
  readonly fileSize = input<number | null>(null);
  /** `true` while the screen requests the PDF of a saved manual. */
  readonly loading = input<boolean>(false);
  /** Message of the failure requesting the PDF; empty when there was none. */
  readonly errorMessage = input<string>('');
  /** Open/closed state of the dialog (bound from the screen). */
  readonly open = model<boolean>(false);
  /** `true` when the file is a chosen one not uploaded yet: the footer then offers Cancel and Upload. */
  readonly uploadable = input<boolean>(false);
  /** Saved manual: the footer offers "Update" when this is `true`. */
  readonly updatable = input<boolean>(false);
  /** Saved manual: the footer offers "Delete" when this is `true` (only a failed attempt). */
  readonly deletable = input<boolean>(false);
  /** Disables the saved-manual actions (for example while a version is indexing). */
  readonly actionsDisabled = input<boolean>(false);
  /** Emits when the operator uploads the previewed file right from the preview. */
  readonly uploadRequested = output<void>();
  /** Emits when the operator asks to update the previewed saved manual. */
  readonly updateRequested = output<void>();
  /** Emits when the operator asks to delete the previewed saved manual. */
  readonly deleteRequested = output<void>();

  /** The source the viewer is really showing; revoked on close, change or destroy. */
  private currentSource: string | null = null;

  constructor() {
    this.destroyRef.onDestroy(() => this.revokeCurrent());
    effect(() => {
      const open = this.open();
      const next = this.pdfSource();
      if (next !== this.currentSource) {
        this.revokeCurrent();
        this.currentSource = next;
      }
      if (!open) this.revokeCurrent();
    });
  }

  private revokeCurrent(): void {
    if (!this.currentSource) return;
    URL.revokeObjectURL(this.currentSource);
    this.currentSource = null;
  }

  readonly safeSource = computed<SafeResourceUrl | null>(() => {
    const source = this.pdfSource();
    return source ? this.sanitizer.bypassSecurityTrustResourceUrl(source) : null;
  });

  /** File size formatted for the meta, or null when there is no file. */
  readonly formattedSize = computed(() => formatFileSize(this.fileSize()));

  readonly previewTitle = computed(() =>
    this.i18n.t('organization.helpManuals.preview.title', { fileName: this.fileName() }),
  );
}
