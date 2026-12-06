import { DOCUMENT } from '@angular/common';
import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';

import { I18nPort } from '../../../core/i18n/i18n.port';
import { ToastService } from '../../../core/services/toast.service';
import { attachmentPreviewKind } from './attachment-preview';
import { AttachmentUploadItem, PostAttachment, getAttachmentDisplayName } from './community.models';
import { CommunityService } from './community.service';
import {
  classifyAttachmentUploadError,
  communityAttachmentContentType,
  createAttachmentUploadItem,
  revalidateAttachmentQueue,
} from './community-attachments';

/**
 * Coordinates attachment operations for a community thread:
 * downloads, signed preview caching, sequential uploads queue, retries, and deletions.
 */
@Injectable()
export class ThreadAttachmentsCoordinator {
  /** Map of preview URLs for attachments, keeping view-state out of the domain model. */
  readonly attachmentUrls = signal<Map<string, string>>(new Map());

  /** Per-file upload state for the post author, kept separate from persisted attachments. */
  readonly attachmentUploads = signal<AttachmentUploadItem[]>([]);

  /** Prevents concurrent upload batches from starting in the same thread. */
  readonly isUploadingAttachments = signal(false);

  private nextAttachmentUploadId = 0;
  private readonly toastIds = new Set<string>();

  private readonly communityService = inject(CommunityService);
  private readonly toastService = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly document = inject(DOCUMENT);
  private readonly destroyRef = inject(DestroyRef);

  constructor() {
    this.destroyRef.onDestroy(() => this.dismissToasts());
  }

  /** Resets state between threads or navigations. */
  reset(): void {
    this.attachmentUrls.set(new Map());
    this.attachmentUploads.set([]);
    this.isUploadingAttachments.set(false);
    this.nextAttachmentUploadId = 0;
    this.dismissToasts();
  }

  /** Dismisses any active page toasts created by this coordinator. */
  dismissToasts(): void {
    for (const id of this.toastIds) {
      this.toastService.dismiss(id);
    }
    this.toastIds.clear();
  }

  /**
   * The upload answer carries no preview URL, so a just-uploaded image or text file gets one from
   * the download endpoint (signed the same way). The detail sends it for everything else.
   */
  loadUploadedAttachmentPreview(
    attachment: PostAttachment,
    onPreviewLoaded?: (previewUrl: string) => void,
  ): void {
    if (
      attachment.previewUrl ||
      !attachment.filename ||
      attachmentPreviewKind(attachment.filename) === 'none'
    ) {
      return;
    }
    this.communityService
      .getAttachmentDownloadUrl(attachment.id)
      .pipe(this.untilDestroyed())
      .subscribe({
        next: res => {
          this.attachmentUrls.update(map => new Map(map).set(attachment.id, res.url));
          onPreviewLoaded?.(res.url);
        },
        // Without a URL the file stays a download chip.
        error: () => undefined,
      });
  }

  /**
   * Handles download request from the attachments component.
   */
  onDownloadAttachment(attachment: PostAttachment): void {
    const filename = getAttachmentDisplayName(attachment);
    const cachedUrl = this.attachmentUrls().get(attachment.id);
    if (cachedUrl) {
      this.triggerBrowserDownload(cachedUrl, filename);
      return;
    }

    this.communityService
      .getAttachmentDownloadUrl(attachment.id)
      .pipe(this.untilDestroyed())
      .subscribe({
        next: res => {
          this.attachmentUrls.update(map => new Map(map).set(attachment.id, res.url));
          this.triggerBrowserDownload(res.url, filename);
        },
        error: () => {
          this.showToast('error', this.i18n.t('community.thread.attachments.downloadError'));
        },
      });
  }

  /**
   * Triggers browser download by dynamically creating and clicking an anchor element.
   */
  triggerBrowserDownload(url: string, filename: string): void {
    const anchor = this.document.createElement('a');
    anchor.href = url;
    anchor.download = filename;
    anchor.target = '_blank';
    anchor.rel = 'noopener noreferrer';
    this.document.body.appendChild(anchor);
    anchor.click();
    this.document.body.removeChild(anchor);
  }

  /**
   * Handles attachment deletion confirmed by the author.
   */
  onDeleteAttachment(attachment: PostAttachment, onDeleted?: (attachmentId: string) => void): void {
    this.communityService
      .deleteAttachment(attachment.id)
      .pipe(this.untilDestroyed())
      .subscribe({
        next: () => {
          onDeleted?.(attachment.id);
          this.attachmentUrls.update(map => {
            const next = new Map(map);
            next.delete(attachment.id);
            return next;
          });
          this.showToast('success', this.i18n.t('community.thread.attachments.deleteSuccess'));
        },
        error: () => {
          this.showToast('error', this.i18n.t('community.thread.attachments.deleteError'));
        },
      });
  }

  /** Adds selected files to the thread queue after checking upload rules. */
  onAttachmentFilesSelected(files: File[], canUpload: boolean, currentCount: number): void {
    if (!canUpload) return;
    const selected = files.map(file =>
      createAttachmentUploadItem(file, `thread-attachment-${++this.nextAttachmentUploadId}`),
    );
    this.attachmentUploads.update(items =>
      revalidateAttachmentQueue([...items, ...selected], currentCount),
    );
  }

  /** Removes a queued file and recalculates any capacity errors for the remaining files. */
  onAttachmentUploadRemoved(id: string, currentCount: number): void {
    this.attachmentUploads.update(items =>
      revalidateAttachmentQueue(
        items.filter(item => item.id !== id),
        currentCount,
      ),
    );
  }

  /** Starts all valid queued files in order, leaving individual failures available for retry. */
  onUploadAttachments(
    postId: string,
    canUpload: boolean,
    onAttachmentUploaded?: (attachment: PostAttachment) => void,
    onPreviewLoaded?: (attachmentId: string, previewUrl: string) => void,
  ): void {
    if (!canUpload || this.isUploadingAttachments()) return;
    const queued = this.attachmentUploads().filter(item => item.status === 'queued');
    if (queued.length) {
      this.uploadNextAttachment(postId, queued, 0, 0, onAttachmentUploaded, onPreviewLoaded);
    }
  }

  /** Retries only the selected failed file. */
  onRetryAttachmentUpload(
    id: string,
    postId: string,
    canUpload: boolean,
    onAttachmentUploaded?: (attachment: PostAttachment) => void,
    onPreviewLoaded?: (attachmentId: string, previewUrl: string) => void,
  ): void {
    if (!canUpload || this.isUploadingAttachments()) return;
    const item = this.attachmentUploads().find(entry => entry.id === id);
    if (item?.status !== 'failed' || item.retryable === false) return;
    this.updateAttachmentUpload(id, { status: 'queued', errorKey: null, progress: 0 });
    this.uploadNextAttachment(
      postId,
      [{ ...item, status: 'queued', errorKey: null, progress: 0 }],
      0,
      0,
      onAttachmentUploaded,
      onPreviewLoaded,
    );
  }

  /** Performs direct transfer and confirmation one file at a time to keep progress attributable. */
  private uploadNextAttachment(
    postId: string,
    pending: AttachmentUploadItem[],
    index: number,
    completedCount: number,
    onAttachmentUploaded?: (attachment: PostAttachment) => void,
    onPreviewLoaded?: (attachmentId: string, previewUrl: string) => void,
  ): void {
    if (index === 0) this.isUploadingAttachments.set(true);
    if (index >= pending.length) {
      this.isUploadingAttachments.set(false);
      if (completedCount > 0) {
        this.showToast('success', this.i18n.t('community.attachments.success'));
      }
      return;
    }

    const item = pending[index];
    this.updateAttachmentUpload(item.id, {
      status: 'uploading',
      progress: 0,
      errorKey: null,
    });
    this.communityService
      .uploadAttachment(
        postId,
        item.file,
        {
          filename: item.file.name,
          contentType: communityAttachmentContentType(item.file),
          size: item.file.size,
        },
        progress =>
          this.updateAttachmentUpload(item.id, {
            status: progress.phase,
            progress: progress.percent,
            errorKey: null,
          }),
      )
      .pipe(this.untilDestroyed())
      .subscribe({
        next: attachment => {
          onAttachmentUploaded?.(attachment);
          this.attachmentUploads.update(items => items.filter(entry => entry.id !== item.id));
          this.loadUploadedAttachmentPreview(attachment, previewUrl => {
            onPreviewLoaded?.(attachment.id, previewUrl);
          });
          this.uploadNextAttachment(
            postId,
            pending,
            index + 1,
            completedCount + 1,
            onAttachmentUploaded,
            onPreviewLoaded,
          );
        },
        error: (err: unknown) => {
          const failure = classifyAttachmentUploadError(err);
          this.updateAttachmentUpload(item.id, {
            status: 'failed',
            errorKey: failure.errorKey,
            retryable: failure.retryable,
          });
          this.uploadNextAttachment(
            postId,
            pending,
            index + 1,
            completedCount,
            onAttachmentUploaded,
            onPreviewLoaded,
          );
        },
      });
  }

  /** Applies a typed state transition to one visible upload item. */
  private updateAttachmentUpload(
    id: string,
    patch: Partial<Pick<AttachmentUploadItem, 'status' | 'progress' | 'errorKey' | 'retryable'>>,
  ): void {
    this.attachmentUploads.update(items =>
      items.map(item => (item.id === id ? { ...item, ...patch } : item)),
    );
  }

  private showToast(kind: 'success' | 'info' | 'error', message: string): void {
    this.toastIds.add(this.toastService[kind](message));
  }

  private untilDestroyed<T>(): (source: Observable<T>) => Observable<T> {
    return (source: Observable<T>): Observable<T> =>
      source.pipe(takeUntilDestroyed<T>(this.destroyRef));
  }
}
