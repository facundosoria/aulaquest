import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  EnvironmentInjector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericConfirmModal,
  GenericIcon,
  GenericIconName,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  AttachmentPreviewKind,
  attachmentIcon,
  attachmentPreviewKind,
  formatFileSize,
  safePreviewUrl,
} from '../../data-access/attachment-preview';
import { PostAttachment, getAttachmentDisplayName } from '../../data-access/community.models';
import { AttachmentTextPreviewComponent } from '../attachment-text-preview/attachment-text-preview.component';
import { ImageLightboxComponent, LightboxImage } from '../image-lightbox/image-lightbox.component';
import { PdfViewerModalComponent } from '../pdf-viewer-modal/pdf-viewer-modal.component';

/** Controls a keyboard user can land on after a deletion removed the control they were on. */
const FOCUSABLE =
  'button:not([disabled]), a[href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

/**
 * Presentational component displaying the attachments of a post, from the preview URL each one
 * carries. Images (png, jpg) are shown complete and open the lightbox; text files (java, sql, json,
 * txt) are shown complete in a code block with «Copiar»; every other file, or one without a safe
 * preview URL, keeps the list with a type icon. All offer download, and the uploader can delete
 * (with confirmation). The kind comes from the extension, never from the content type.
 */
@Component({
  selector: 'app-post-attachments',
  imports: [
    AttachmentTextPreviewComponent,
    GenericButtonStyle,
    GenericConfirmModal,
    GenericIcon,
    GenericTooltip,
    ImageLightboxComponent,
    PdfViewerModalComponent,
    TPipe,
  ],
  templateUrl: './post-attachments.component.html',
  styleUrl: './post-attachments.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PostAttachmentsComponent {
  private readonly document = inject(DOCUMENT);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly environmentInjector = inject(EnvironmentInjector);

  /** Focus plan of a confirmed deletion, applied once the host drops the attachment. */
  private pendingFocus: {
    removedId: string;
    neighborId: string | null;
    fallback: HTMLElement[];
  } | null = null;

  /** Attachments linked to the post. */
  readonly attachments = input<PostAttachment[]>([]);

  /** Currently authenticated user id, used to determine author deletion permissions. */
  readonly currentUserId = input<string | null>(null);

  /** Whether the community is archived in read-only mode. */
  readonly isReadOnly = input<boolean>(false);

  /** Whether the post is locked. */
  readonly isLocked = input<boolean>(false);

  /** Emits when the user clicks download for an attachment. */
  readonly downloadRequested = output<PostAttachment>();

  /** Emits when the user confirms deletion of an attachment. */
  readonly deleteRequested = output<PostAttachment>();

  /** Controls two-way visibility of the delete confirmation modal. */
  readonly confirmingDelete = signal(false);

  /** Holds the attachment pending deletion confirmation. */
  readonly selectedAttachmentForDelete = signal<PostAttachment | null>(null);

  /** Tracks attachment IDs whose thumbnail image failed to load, to trigger the fallback. */
  readonly failedImageIds = signal<Set<string>>(new Set());

  /** Whether the larger preview is on screen. */
  readonly previewOpen = signal(false);

  /** Position, among the images, of the one the larger preview shows. */
  readonly previewIndex = signal(0);
  readonly pdfModalOpen = signal(false);
  readonly selectedPdf = signal<PostAttachment | null>(null);

  /** Image attachments with a safe preview URL, shown complete. */
  readonly images = computed(() => this.attachments().filter(item => this.shownAs(item, 'image')));

  /** Text attachments with a safe preview URL, shown in a code block. */
  readonly texts = computed(() => this.attachments().filter(item => this.shownAs(item, 'text')));

  /** Every other attachment, shown as a file list. */
  readonly files = computed(() =>
    this.attachments().filter(item => !this.shownAs(item, 'image') && !this.shownAs(item, 'text')),
  );

  /** The images in the shape the lightbox needs. */
  readonly lightboxImages = computed<LightboxImage[]>(() =>
    this.images().map(item => ({
      id: item.id,
      name: getAttachmentDisplayName(item),
      url: this.previewUrl(item) ?? undefined,
      failed: false,
    })),
  );

  /** Preview URL of an attachment, only when it is an absolute http(s) URL. */
  previewUrl(attachment: PostAttachment): string | null {
    return safePreviewUrl(attachment.previewUrl);
  }

  /** Resolves the display filename from the attachment filename property. */
  displayName(attachment: PostAttachment): string {
    return getAttachmentDisplayName(attachment);
  }

  /** Formats raw byte count into human-readable B, KB, or MB units. */
  formatFileSize(bytes: number | null | undefined): string {
    return formatFileSize(bytes);
  }

  /** Whether the bytes of an image did not load (an expired URL). */
  isThumbnailBroken(id: string): boolean {
    return this.failedImageIds().has(id);
  }

  /** Handles thumbnail image loading failure by recording the attachment ID. */
  onImageError(id: string): void {
    this.failedImageIds.update(set => {
      const next = new Set(set);
      next.add(id);
      return next;
    });
  }

  /** Resolves the kit icon of the attachment, by its extension. */
  iconNameFor(attachment: PostAttachment): GenericIconName {
    return attachmentIcon(this.displayName(attachment));
  }

  /** Whether an attachment is previewed as the given kind: right extension and a safe URL. */
  private shownAs(attachment: PostAttachment, kind: AttachmentPreviewKind): boolean {
    return (
      attachmentPreviewKind(this.displayName(attachment)) === kind && !!this.previewUrl(attachment)
    );
  }

  /** Evaluates if the current user has permission to delete the attachment. */
  canDelete(attachment: PostAttachment): boolean {
    if (this.isReadOnly() || this.isLocked()) {
      return false;
    }
    const userId = this.currentUserId();
    return !!userId && attachment.uploadedByUserId === userId;
  }

  /** Evaluates whether an attachment is a PDF with a valid signed preview URL. */
  isPdf(attachment: PostAttachment): boolean {
    return this.shownAs(attachment, 'pdf');
  }

  /** Opens the PDF viewer modal for the given PDF attachment. */
  openPdfPreview(attachment: PostAttachment): void {
    this.selectedPdf.set(attachment);
    this.pdfModalOpen.set(true);
  }

  /** Triggers download from within the PDF viewer modal. */
  onPdfModalDownload(): void {
    const pdf = this.selectedPdf();
    if (pdf) {
      this.onDownload(pdf);
    }
  }

  /** Opens the larger preview on the given image. */
  openPreview(attachment: PostAttachment): void {
    const position = this.images().findIndex(item => item.id === attachment.id);
    this.previewIndex.set(Math.max(0, position));
    this.previewOpen.set(true);
  }

  /** Download requested from the larger preview, by attachment id. */
  onPreviewDownload(id: string): void {
    const attachment = this.attachments().find(item => item.id === id);
    if (attachment) {
      this.onDownload(attachment);
    }
  }

  /** Triggers download emission. */
  onDownload(attachment: PostAttachment): void {
    this.downloadRequested.emit(attachment);
  }

  /** Opens the confirmation dialog for deleting an attachment. */
  onAskDelete(attachment: PostAttachment): void {
    this.selectedAttachmentForDelete.set(attachment);
    this.confirmingDelete.set(true);
  }

  constructor() {
    effect(() => this.restoreFocusAfterDeletion(this.attachments()));
    inject(DestroyRef).onDestroy(() => this.scheduleFocus());
  }

  /** Confirms deletion and emits deleteRequested with the target attachment. */
  onConfirmDelete(): void {
    const attachment = this.selectedAttachmentForDelete();
    if (attachment) {
      this.pendingFocus = this.planFocusAfterDeletion(attachment.id);
      this.deleteRequested.emit(attachment);
    }
    this.confirmingDelete.set(false);
    this.selectedAttachmentForDelete.set(null);
  }

  /** Cancels deletion dialog without emitting. */
  onCancelDelete(): void {
    this.confirmingDelete.set(false);
    this.selectedAttachmentForDelete.set(null);
  }

  /**
   * Plans where the focus goes after a deletion: the next delete button, else the previous one;
   * when none is left the section disappears, so the next control after it (for the post, the
   * file picker) or, failing that, the nearest focusable ancestor takes it.
   */
  private planFocusAfterDeletion(removedId: string): NonNullable<typeof this.pendingFocus> {
    const element = this.host.nativeElement;
    const ids = Array.from(
      element.querySelectorAll<HTMLElement>('[data-attachment-delete]'),
      button => button.dataset['attachmentDelete'] ?? '',
    );
    const position = ids.indexOf(removedId);
    const fallback = [element.nextElementSibling, element.closest('[tabindex]')].filter(
      (candidate): candidate is HTMLElement => candidate instanceof HTMLElement,
    );
    return {
      removedId,
      neighborId: ids[position + 1] ?? (position > 0 ? ids[position - 1] : null) ?? null,
      fallback,
    };
  }

  private restoreFocusAfterDeletion(attachments: readonly PostAttachment[]): void {
    const pending = this.pendingFocus;
    if (pending && !attachments.some(item => item.id === pending.removedId)) {
      this.scheduleFocus();
    }
  }

  /** Moves the focus once the view reflects the deletion. When the host drops the last attachment it destroys this component without
   * updating the input, so a plan still pending on destroy means the deletion went through. */
  private scheduleFocus(): void {
    const pending = this.pendingFocus;
    if (!pending) {
      return;
    }
    this.pendingFocus = null;
    const element = this.host.nativeElement;
    afterNextRender(
      () => {
        const active = this.document.activeElement;
        if (active && active !== this.document.body && !element.contains(active)) {
          return;
        }
        const neighbor = pending.neighborId
          ? element.querySelector<HTMLElement>(`[data-attachment-delete="${pending.neighborId}"]`)
          : null;
        if (neighbor) {
          neighbor.focus();
          return;
        }
        for (const candidate of pending.fallback) {
          const target = candidate.matches(FOCUSABLE)
            ? candidate
            : candidate.querySelector<HTMLElement>(FOCUSABLE);
          if (target) {
            target.focus();
            return;
          }
        }
      },
      { injector: this.environmentInjector },
    );
  }
}
