import { Observable, defer, finalize, from, map } from 'rxjs';

/**
 * PUTs the bytes straight to object storage.
 *
 * Native `fetch` on purpose: the target is another origin and must carry no cookies,
 * interceptors or Authorization header (storage rejects a request with two signatures).
 * Content-Type must match the one signed when the presigned url was requested; it defaults to
 * the file's own type and can be passed when the backend returns the signed value.
 */
export function putFileToPresignedUrl(
  url: string,
  file: File,
  contentType: string = file.type,
): Observable<void> {
  // Lazy and cancellable: the PUT starts on subscribe, a retry sends it again, an unsubscribe aborts it.
  return defer(() => {
    const controller = new AbortController();
    return from(
      fetch(url, {
        method: 'PUT',
        body: file,
        headers: { 'Content-Type': contentType },
        credentials: 'omit',
        signal: controller.signal,
      }),
    ).pipe(
      map(res => {
        if (!res.ok) throw new Error(`Upload failed with status ${res.status}`);
      }),
      // Aborting after completion is a no-op, so this only cuts an upload that is still running.
      finalize(() => controller.abort()),
    );
  });
}
