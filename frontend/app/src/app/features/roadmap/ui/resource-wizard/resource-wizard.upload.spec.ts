import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import type { CourseContentService } from '../../../courses/data-access/course-content.service';
import { uploadResourceFile, type ResourceUploadEvent } from './resource-wizard.upload';

/** A simulated XMLHttpRequest: the test drives the progress and the answer of each PUT. */
class FakeXhr {
  static instances: FakeXhr[] = [];
  upload: { onprogress: ((event: ProgressEvent) => void) | null } = { onprogress: null };
  onload: (() => void) | null = null;
  onerror: (() => void) | null = null;
  status = 0;
  url = '';
  constructor() {
    FakeXhr.instances.push(this);
  }
  open(_method: string, url: string): void {
    this.url = url;
  }
  setRequestHeader(): void {
    return undefined;
  }
  send(): void {
    return undefined;
  }
  abort(): void {
    return undefined;
  }
  progress(loaded: number, total: number): void {
    this.upload.onprogress?.({ lengthComputable: true, loaded, total } as ProgressEvent);
  }
  answer(status: number): void {
    this.status = status;
    this.onload?.();
  }
}

const CONTENT_ID = 'content-1';

function contentsMock(): {
  create: ReturnType<typeof vi.fn>;
  confirm: ReturnType<typeof vi.fn>;
  deleteContent: ReturnType<typeof vi.fn>;
} {
  return {
    create: vi.fn(() =>
      of({
        content: { id: CONTENT_ID, title: 'Apunte' },
        upload: { uploadUrl: 'https://storage.example/o?sig=1', contentType: 'application/pdf' },
      }),
    ),
    confirm: vi.fn(() => of({ id: CONTENT_ID, title: 'Apunte', rowVersion: 2 })),
    deleteContent: vi.fn(() => of(undefined)),
  };
}

function asService(mock: ReturnType<typeof contentsMock>): CourseContentService {
  return mock as unknown as CourseContentService;
}

const pdf = new File(['contenido'], 'apunte.pdf', { type: 'application/pdf' });

describe('uploadResourceFile', () => {
  beforeEach(() => {
    FakeXhr.instances = [];
    vi.stubGlobal('XMLHttpRequest', FakeXhr);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('creates the pending content, reports its progress, and confirms it when storage has the bytes', () => {
    const contents = contentsMock();
    const events: ResourceUploadEvent[] = [];
    uploadResourceFile(asService(contents), 'cohort-1', 'section-1', pdf, 'Apunte').subscribe(
      event => events.push(event),
    );

    expect(contents.create).toHaveBeenCalledWith('cohort-1', {
      type: 'FILE',
      title: 'Apunte',
      fileName: 'apunte.pdf',
      contentType: 'application/pdf',
      size: pdf.size,
      courseSectionId: 'section-1',
    });
    const xhr = FakeXhr.instances[0];
    expect(xhr.url).toBe('https://storage.example/o?sig=1');

    xhr.progress(1, 2);
    xhr.answer(200);

    expect(events).toEqual([
      { kind: 'created', contentId: CONTENT_ID },
      { kind: 'progress', percent: 50 },
      { kind: 'progress', percent: 100 },
      { kind: 'done', contentId: CONTENT_ID, rowVersion: 2 },
    ]);
    expect(contents.confirm).toHaveBeenCalledWith(CONTENT_ID);
  });

  it('deletes the pending content and fails when storage refuses the bytes', () => {
    const contents = contentsMock();
    const error = vi.fn();
    uploadResourceFile(asService(contents), 'cohort-1', undefined, pdf, 'Apunte').subscribe({
      error,
    });

    FakeXhr.instances[0].answer(403);

    expect(contents.deleteContent).toHaveBeenCalledWith(CONTENT_ID, { quiet: true });
    expect(contents.confirm).not.toHaveBeenCalled();
    expect(error).toHaveBeenCalledWith(
      expect.objectContaining({ message: 'Upload failed with status 403' }),
    );
  });

  it('fails without uploading when the backend gives no upload address', () => {
    const contents = contentsMock();
    contents.create.mockReturnValueOnce(
      of({ content: { id: CONTENT_ID, title: 'Apunte' }, upload: null }),
    );
    const error = vi.fn();
    uploadResourceFile(asService(contents), 'cohort-1', undefined, pdf, 'Apunte').subscribe({
      error,
    });

    expect(error).toHaveBeenCalledWith(
      expect.objectContaining({ message: 'The backend did not return an upload URL.' }),
    );
    expect(FakeXhr.instances).toHaveLength(0);
  });

  it('does not create anything until it is subscribed', () => {
    const contents = contentsMock();
    uploadResourceFile(asService(contents), 'cohort-1', undefined, pdf, 'Apunte');
    expect(contents.create).not.toHaveBeenCalled();
  });

  it('refuses a file type the course does not accept, before creating anything', () => {
    const contents = contentsMock();
    const error = vi.fn();
    const exe = new File(['x'], 'programa.exe', { type: 'application/x-msdownload' });
    uploadResourceFile(asService(contents), 'cohort-1', undefined, exe, 'Programa').subscribe({
      error,
    });

    expect(error).toHaveBeenCalled();
    expect(contents.create).not.toHaveBeenCalled();
  });
});
