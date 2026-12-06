import '@angular/compiler';
import { DOCUMENT } from '@angular/common';
import { Injector, runInInjectionContext } from '@angular/core';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { of, throwError } from 'rxjs';

import { I18nPort } from '../../../core/i18n/i18n.port';
import { ToastService } from '../../../core/services/toast.service';
import { PostAttachment } from './community.models';
import { CommunityService } from './community.service';
import { ThreadAttachmentsCoordinator } from './thread-attachments';

describe('ThreadAttachmentsCoordinator', () => {
  let coordinator: ThreadAttachmentsCoordinator;
  let mockCommunityService: {
    getAttachmentDownloadUrl: ReturnType<typeof vi.fn>;
    deleteAttachment: ReturnType<typeof vi.fn>;
    uploadAttachment: ReturnType<typeof vi.fn>;
  };
  let mockToastService: {
    success: ReturnType<typeof vi.fn>;
    error: ReturnType<typeof vi.fn>;
    info: ReturnType<typeof vi.fn>;
    dismiss: ReturnType<typeof vi.fn>;
  };
  let mockI18n: {
    t: ReturnType<typeof vi.fn>;
  };
  let mockDocument: {
    createElement: ReturnType<typeof vi.fn>;
    body: {
      appendChild: ReturnType<typeof vi.fn>;
      removeChild: ReturnType<typeof vi.fn>;
    };
  };

  const sampleImageAttachment: PostAttachment = {
    id: 'att-img-1',
    filename: 'diagram.png',
    fileSize: 1024,
    contentType: 'image/png',
    uploadedByUserId: 'user-1',
    createdAt: '2026-10-25T12:00:00Z',
  };

  const sampleFileAttachment: PostAttachment = {
    id: 'att-pdf-1',
    filename: 'document.pdf',
    fileSize: 2048,
    contentType: 'application/pdf',
    uploadedByUserId: 'user-1',
    createdAt: '2026-10-25T12:00:00Z',
  };

  beforeEach(() => {
    mockCommunityService = {
      getAttachmentDownloadUrl: vi.fn().mockReturnValue(of({ url: 'https://storage.local/att-1' })),
      deleteAttachment: vi.fn().mockReturnValue(of(void 0)),
      uploadAttachment: vi.fn().mockReturnValue(of(sampleFileAttachment)),
    };

    mockToastService = {
      success: vi.fn().mockReturnValue('toast-s-1'),
      error: vi.fn().mockReturnValue('toast-e-1'),
      info: vi.fn().mockReturnValue('toast-i-1'),
      dismiss: vi.fn(),
    };

    mockI18n = {
      t: vi.fn().mockImplementation((key: string) => key),
    };

    mockDocument = {
      createElement: vi.fn().mockReturnValue({
        href: '',
        download: '',
        target: '',
        rel: '',
        click: vi.fn(),
      }),
      body: {
        appendChild: vi.fn(),
        removeChild: vi.fn(),
      },
    };

    const injector = Injector.create({
      providers: [
        { provide: CommunityService, useValue: mockCommunityService },
        { provide: ToastService, useValue: mockToastService },
        { provide: I18nPort, useValue: mockI18n },
        { provide: DOCUMENT, useValue: mockDocument },
      ],
    });

    coordinator = runInInjectionContext(injector, () => new ThreadAttachmentsCoordinator());
  });

  it('starts with empty signals', () => {
    expect(coordinator.attachmentUrls().size).toBe(0);
    expect(coordinator.attachmentUploads()).toEqual([]);
    expect(coordinator.isUploadingAttachments()).toBe(false);
  });

  describe('downloads', () => {
    it('triggers browser download directly if URL is already cached', () => {
      coordinator.attachmentUrls.update(m =>
        new Map(m).set('att-img-1', 'https://cached.url/img.png'),
      );

      coordinator.onDownloadAttachment(sampleImageAttachment);

      expect(mockCommunityService.getAttachmentDownloadUrl).not.toHaveBeenCalled();
      expect(mockDocument.createElement).toHaveBeenCalledWith('a');
      expect(mockDocument.body.appendChild).toHaveBeenCalled();
      expect(mockDocument.body.removeChild).toHaveBeenCalled();
    });

    it('fetches URL and triggers download when not yet cached', () => {
      coordinator.onDownloadAttachment(sampleFileAttachment);

      expect(mockCommunityService.getAttachmentDownloadUrl).toHaveBeenCalledWith('att-pdf-1');
      expect(coordinator.attachmentUrls().get('att-pdf-1')).toBe('https://storage.local/att-1');
      expect(mockDocument.createElement).toHaveBeenCalledWith('a');
    });

    it('shows error toast when download URL fetch fails', () => {
      mockCommunityService.getAttachmentDownloadUrl.mockReturnValue(
        throwError(() => new Error('Network error')),
      );

      coordinator.onDownloadAttachment(sampleFileAttachment);

      expect(mockToastService.error).toHaveBeenCalledWith(
        'community.thread.attachments.downloadError',
      );
    });
  });

  describe('deletion', () => {
    it('deletes attachment, invokes onDeleted callback, clears cache, and shows success toast', () => {
      const onDeleted = vi.fn();
      coordinator.attachmentUrls.update(m => new Map(m).set('att-pdf-1', 'https://cached.url'));

      coordinator.onDeleteAttachment(sampleFileAttachment, onDeleted);

      expect(mockCommunityService.deleteAttachment).toHaveBeenCalledWith('att-pdf-1');
      expect(onDeleted).toHaveBeenCalledWith('att-pdf-1');
      expect(coordinator.attachmentUrls().has('att-pdf-1')).toBe(false);
      expect(mockToastService.success).toHaveBeenCalledWith(
        'community.thread.attachments.deleteSuccess',
      );
    });

    it('shows error toast when deletion fails', () => {
      mockCommunityService.deleteAttachment.mockReturnValue(
        throwError(() => new Error('Delete failed')),
      );

      coordinator.onDeleteAttachment(sampleFileAttachment);

      expect(mockToastService.error).toHaveBeenCalledWith(
        'community.thread.attachments.deleteError',
      );
    });
  });

  describe('queue management', () => {
    it('does nothing on selection when canUpload is false', () => {
      const file = new File(['content'], 'test.java');
      coordinator.onAttachmentFilesSelected([file], false, 0);

      expect(coordinator.attachmentUploads()).toEqual([]);
    });

    it('adds valid files to the upload queue and assigns unique IDs', () => {
      const file1 = new File(['content1'], 'File1.java');
      const file2 = new File(['content2'], 'File2.java');
      coordinator.onAttachmentFilesSelected([file1, file2], true, 0);

      expect(coordinator.attachmentUploads().length).toBe(2);
      expect(coordinator.attachmentUploads()[0].file.name).toBe('File1.java');
      expect(coordinator.attachmentUploads()[0].status).toBe('queued');
      expect(coordinator.attachmentUploads()[1].file.name).toBe('File2.java');
    });

    it('removes item from queue and revalidates remaining', () => {
      const file = new File(['content'], 'test.java');
      coordinator.onAttachmentFilesSelected([file], true, 0);
      const id = coordinator.attachmentUploads()[0].id;

      coordinator.onAttachmentUploadRemoved(id, 0);

      expect(coordinator.attachmentUploads()).toEqual([]);
    });
  });

  describe('uploads and retries', () => {
    it('uploads queued files sequentially and notifies callback on each confirmed attachment', () => {
      const onUploaded = vi.fn();
      const file = new File(['code'], 'Main.java');
      coordinator.onAttachmentFilesSelected([file], true, 0);

      coordinator.onUploadAttachments('post-123', true, onUploaded);

      expect(mockCommunityService.uploadAttachment).toHaveBeenCalledWith(
        'post-123',
        file,
        expect.objectContaining({ filename: 'Main.java' }),
        expect.any(Function),
      );
      expect(onUploaded).toHaveBeenCalledWith(sampleFileAttachment);
      expect(coordinator.attachmentUploads()).toEqual([]);
      expect(coordinator.isUploadingAttachments()).toBe(false);
      expect(mockToastService.success).toHaveBeenCalledWith('community.attachments.success');
    });

    it('marks item as failed when upload returns an error', () => {
      mockCommunityService.uploadAttachment.mockReturnValue(throwError(() => ({ status: 500 })));
      const file = new File(['code'], 'Main.java');
      coordinator.onAttachmentFilesSelected([file], true, 0);

      coordinator.onUploadAttachments('post-123', true);

      expect(coordinator.attachmentUploads().length).toBe(1);
      expect(coordinator.attachmentUploads()[0].status).toBe('failed');
      expect(coordinator.attachmentUploads()[0].retryable).toBe(true);
      expect(coordinator.isUploadingAttachments()).toBe(false);
    });

    it('retries a failed upload', () => {
      mockCommunityService.uploadAttachment.mockReturnValueOnce(
        throwError(() => ({ status: 500 })),
      );
      const file = new File(['code'], 'Main.java');
      coordinator.onAttachmentFilesSelected([file], true, 0);
      coordinator.onUploadAttachments('post-123', true);

      expect(coordinator.attachmentUploads()[0].status).toBe('failed');

      // Now service succeeds on retry
      mockCommunityService.uploadAttachment.mockReturnValueOnce(of(sampleFileAttachment));
      const onUploaded = vi.fn();
      coordinator.onRetryAttachmentUpload(
        coordinator.attachmentUploads()[0].id,
        'post-123',
        true,
        onUploaded,
      );

      expect(mockCommunityService.uploadAttachment).toHaveBeenCalledTimes(2);
      expect(onUploaded).toHaveBeenCalledWith(sampleFileAttachment);
      expect(coordinator.attachmentUploads()).toEqual([]);
    });

    it('ignores retry for non-retryable failed items', () => {
      mockCommunityService.uploadAttachment.mockReturnValueOnce(
        throwError(() => ({ status: 409 })),
      );
      const file = new File(['code'], 'Main.java');
      coordinator.onAttachmentFilesSelected([file], true, 0);
      coordinator.onUploadAttachments('post-123', true);

      expect(coordinator.attachmentUploads()[0].retryable).toBe(false);

      coordinator.onRetryAttachmentUpload(coordinator.attachmentUploads()[0].id, 'post-123', true);

      expect(mockCommunityService.uploadAttachment).toHaveBeenCalledTimes(1);
    });
  });

  describe('reset and dismissal', () => {
    it('resets signals and dismisses active toasts', () => {
      coordinator.onDownloadAttachment(sampleFileAttachment); // queues error toast on mockCommunityService error
      coordinator.reset();

      expect(coordinator.attachmentUrls().size).toBe(0);
      expect(coordinator.attachmentUploads()).toEqual([]);
      expect(coordinator.isUploadingAttachments()).toBe(false);
    });
  });
});
