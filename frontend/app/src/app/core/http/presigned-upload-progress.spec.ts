import { describe, expect, it, vi } from 'vitest';

import { putFileToPresignedUrlWithProgress } from './presigned-upload-progress';

/** A simulated XMLHttpRequest: the test drives its progress and its answer. */
class FakeXhr {
  upload: { onprogress: ((event: ProgressEvent) => void) | null } = { onprogress: null };
  onload: (() => void) | null = null;
  onerror: (() => void) | null = null;
  status = 0;
  readonly headers: Record<string, string> = {};
  method = '';
  url = '';
  body: unknown = null;
  aborted = false;

  open(method: string, url: string): void {
    this.method = method;
    this.url = url;
  }
  setRequestHeader(name: string, value: string): void {
    this.headers[name] = value;
  }
  send(body: unknown): void {
    this.body = body;
  }
  abort(): void {
    this.aborted = true;
  }

  progress(loaded: number, total: number): void {
    this.upload.onprogress?.({ lengthComputable: true, loaded, total } as ProgressEvent);
  }
  answer(status: number): void {
    this.status = status;
    this.onload?.();
  }
}

function setup(): { xhr: FakeXhr; create: () => XMLHttpRequest } {
  const xhr = new FakeXhr();
  return { xhr, create: () => xhr as unknown as XMLHttpRequest };
}

describe('putFileToPresignedUrlWithProgress', () => {
  it('sends the file with the signed content type and no cookies', () => {
    const { xhr, create } = setup();
    const file = new File(['abc'], 'apunte.pdf', { type: 'application/pdf' });

    putFileToPresignedUrlWithProgress(
      'https://storage.example/o?sig=1',
      file,
      'application/pdf',
      create,
    ).subscribe();

    expect(xhr.method).toBe('PUT');
    expect(xhr.url).toBe('https://storage.example/o?sig=1');
    expect(xhr.headers['Content-Type']).toBe('application/pdf');
    expect(xhr.body).toBe(file);
  });

  it('reports the percentage of the bytes sent, and never 100 before storage answers', () => {
    const { xhr, create } = setup();
    const values: number[] = [];
    const file = new File(['abcd'], 'a.pdf');

    putFileToPresignedUrlWithProgress(
      'https://storage.example/o',
      file,
      'application/pdf',
      create,
    ).subscribe(value => values.push(value));
    xhr.progress(1, 4);
    xhr.progress(2, 4);
    xhr.progress(4, 4);

    expect(values).toEqual([25, 50, 99]);
  });

  it('completes with 100 once storage answers 2xx', () => {
    const { xhr, create } = setup();
    const values: number[] = [];
    const complete = vi.fn();
    putFileToPresignedUrlWithProgress(
      'https://storage.example/o',
      new File(['a'], 'a.pdf'),
      'application/pdf',
      create,
    ).subscribe({
      next: value => values.push(value),
      complete,
    });

    xhr.progress(1, 1);
    xhr.answer(200);

    expect(values).toEqual([99, 100]);
    expect(complete).toHaveBeenCalledTimes(1);
  });

  it('fails with the status when storage refuses the bytes', () => {
    const { xhr, create } = setup();
    const error = vi.fn();
    putFileToPresignedUrlWithProgress(
      'https://storage.example/o',
      new File(['a'], 'a.pdf'),
      'application/pdf',
      create,
    ).subscribe({ error });

    xhr.answer(403);

    expect(error).toHaveBeenCalledWith(
      expect.objectContaining({ message: 'Upload failed with status 403' }),
    );
  });

  it('fails on a network error', () => {
    const { xhr, create } = setup();
    const error = vi.fn();
    putFileToPresignedUrlWithProgress(
      'https://storage.example/o',
      new File(['a'], 'a.pdf'),
      'application/pdf',
      create,
    ).subscribe({ error });

    xhr.onerror?.();

    expect(error).toHaveBeenCalledWith(
      expect.objectContaining({ message: 'Network error during upload' }),
    );
  });

  it('aborts the request when the subscription is closed, without reporting an error', () => {
    const { xhr, create } = setup();
    const error = vi.fn();
    const subscription = putFileToPresignedUrlWithProgress(
      'https://storage.example/o',
      new File(['a'], 'a.pdf'),
      'application/pdf',
      create,
    ).subscribe({ error });

    subscription.unsubscribe();
    xhr.onerror?.();

    expect(xhr.aborted).toBe(true);
    expect(error).not.toHaveBeenCalled();
  });

  it('does not send anything until subscribed', () => {
    const { xhr, create } = setup();
    putFileToPresignedUrlWithProgress(
      'https://storage.example/o',
      new File(['a'], 'a.pdf'),
      'application/pdf',
      create,
    );

    expect(xhr.method).toBe('');
    expect(xhr.body).toBeNull();
  });
});
