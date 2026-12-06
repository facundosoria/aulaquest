import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericFileModal,
  GenericIcon,
  GenericProgress,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  COMMUNITY_ATTACHMENT_EXTENSIONS,
  COMMUNITY_ATTACHMENT_MAX_BYTES,
  COMMUNITY_ATTACHMENT_MAX_COUNT,
  isImageFile,
} from '../../data-access/community-attachments';
import { AttachmentUploadItem } from '../../data-access/community.models';

/** Shared attachment queue UI used by the post editor and the author's thread view. */
@Component({
  selector: 'app-post-attachment-upload',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericFileModal,
    GenericIcon,
    GenericProgress,
    GenericTooltip,
    TPipe,
  ],
  templateUrl: './post-attachment-upload.component.html',
  styleUrl: './post-attachment-upload.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PostAttachmentUploadComponent {
  private readonly i18n = inject(I18nPort);
  private readonly objectUrls = new Map<string, string>();
  private readonly document = inject(DOCUMENT);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** Set when the user removes a file: the item to refocus once the host drops the removed one. */
  private pendingFocus: { removedId: string; neighborId: string | null } | null = null;

  /** Current selected upload queue, including per-file validation and transfer state. */
  readonly items = input<readonly AttachmentUploadItem[]>([]);

  /** Number of files already registered on the post, used to communicate the remaining capacity. */
  readonly existingCount = input(0);

  /** Locks selection and queue actions while a host screen is changing post state. */
  readonly disabled = input(false);

  /** Shows an explicit upload action in an existing thread; the editor uploads on post submit. */
  readonly showUploadAction = input(false);

  /** Shows per-file retry controls in an existing thread. */
  readonly showRetryAction = input(false);

  /** Emits the files the user confirms in the UI kit's accessible picker. */
  readonly filesSelected = output<File[]>();

  /** Emits a queue item id when the user removes that file. */
  readonly removeRequested = output<string>();

  /** Emits when the author requests upload in an existing thread. */
  readonly uploadRequested = output<void>();

  /** Emits a failed queue item's id for a retry in an existing thread. */
  readonly retryRequested = output<string>();

  /** Local thumbnails of the queued image files, by queue item id, drawn before they are uploaded. */
  readonly previews = signal<ReadonlyMap<string, string>>(new Map());

  readonly pickerOpen = signal(false);
  readonly pickerFiles = signal<File[]>([]);
  readonly acceptedExtensions = COMMUNITY_ATTACHMENT_EXTENSIONS.join(',');
  readonly maxFileSizeMb = Math.round(COMMUNITY_ATTACHMENT_MAX_BYTES / (1024 * 1024));
  readonly capacity = computed(() =>
    Math.max(
      0,
      COMMUNITY_ATTACHMENT_MAX_COUNT -
        this.existingCount() -
        this.items().filter(item => item.status !== 'invalid').length,
    ),
  );
  readonly maxSizeHint = (maxSizeMb: number): string =>
    this.i18n.t('community.attachments.maxSizeHint', { maxSizeMb });
  readonly rejectionMessage = (name: string, maxSizeMb: number): string =>
    this.i18n.t('community.attachments.rejectionMessage', { name, maxSizeMb });

  constructor() {
    effect(() => this.syncPreviews(this.items()));
    effect(() => this.restoreFocusAfterRemoval(this.items()));
    inject(DestroyRef).onDestroy(() => this.revokeAll());
  }

  /**
   * Emits the removal of a queued file and remembers which control should take the focus once the
   * host updates the list: the next remove button, else the previous one, else the file picker.
   */
  requestRemove(id: string): void {
    const ids = Array.from(
      this.host.nativeElement.querySelectorAll<HTMLElement>('[data-remove-id]'),
      element => element.dataset['removeId'] ?? '',
    );
    const position = ids.indexOf(id);
    this.pendingFocus = {
      removedId: id,
      neighborId: ids[position + 1] ?? (position > 0 ? ids[position - 1] : null) ?? null,
    };
    this.removeRequested.emit(id);
  }

  /** Emits the confirmed picker selection and resets modal state for the next use. */
  confirmSelection(): void {
    const files = this.pickerFiles();
    if (files.length) {
      this.filesSelected.emit(files);
      if (this.showUploadAction()) {
        this.uploadRequested.emit();
      }
    }
    this.pickerFiles.set([]);
    this.pickerOpen.set(false);
  }

  /** Clears the UI kit modal queue when it is dismissed without confirmation. */
  onPickerOpenChange(open: boolean): void {
    this.pickerOpen.set(open);
    if (!open) this.pickerFiles.set([]);
  }

  /** Returns a translated and accessible label for the current upload phase. */
  progressLabel(item: AttachmentUploadItem): string {
    const phase =
      item.status === 'confirming'
        ? 'community.attachments.status.confirming'
        : 'community.attachments.status.uploading';
    return this.i18n.t(phase, { filename: item.file.name });
  }

  /** Returns the complete sentence exposed as aria-valuetext by GenericProgress. */
  progressValueText(item: AttachmentUploadItem): string {
    return this.i18n.t('community.attachments.status.percent', { percent: item.progress });
  }

  /** Converts the queue status into its translated textual representation. */
  statusKey(item: AttachmentUploadItem): string {
    return `community.attachments.status.${item.status}`;
  }

  /** Once the removed item leaves the list, moves the focus to its neighbor (or the file picker). */
  private restoreFocusAfterRemoval(items: readonly AttachmentUploadItem[]): void {
    const pending = this.pendingFocus;
    if (!pending || items.some(item => item.id === pending.removedId)) {
      return;
    }
    this.pendingFocus = null;
    afterNextRender(
      () => {
        const active = this.document.activeElement;
        const element = this.host.nativeElement;
        if (active && active !== this.document.body && !element.contains(active)) {
          return;
        }
        const neighbor = pending.neighborId
          ? element.querySelector<HTMLElement>(`[data-remove-id="${pending.neighborId}"] button`)
          : null;
        (neighbor ?? element.querySelector<HTMLElement>('[data-queue-picker] button'))?.focus();
      },
      { injector: this.injector },
    );
  }

  /** Creates an object URL for each new image file and revokes the ones whose item left the queue. */
  private syncPreviews(items: readonly AttachmentUploadItem[]): void {
    if (typeof URL === 'undefined' || typeof URL.createObjectURL !== 'function') {
      return;
    }
    const live = new Set(items.map(item => item.id));
    let changed = false;
    for (const [id, url] of this.objectUrls) {
      if (!live.has(id)) {
        URL.revokeObjectURL(url);
        this.objectUrls.delete(id);
        changed = true;
      }
    }
    for (const item of items) {
      if (!this.objectUrls.has(item.id) && isImageFile(item.file)) {
        this.objectUrls.set(item.id, URL.createObjectURL(item.file));
        changed = true;
      }
    }
    if (changed) {
      this.previews.set(new Map(this.objectUrls));
    }
  }

  private revokeAll(): void {
    for (const url of this.objectUrls.values()) {
      URL.revokeObjectURL(url);
    }
    this.objectUrls.clear();
  }
}
