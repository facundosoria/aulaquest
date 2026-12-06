import { Observable } from 'rxjs';

/**
 * Same PUT as `putFileToPresignedUrl`, but it reports how much of the file is already sent. Only
 * the resource wizard uses it: the course editor keeps the `fetch` version.
 *
 * It emits percentages (0 to 100) while the bytes go and completes once storage answers 2xx, with
 * 100 as the last value. Unsubscribing aborts the request. Same rules as the fetch version: no
 * cookies, no Authorization header, the signed Content-Type.
 */
export function putFileToPresignedUrlWithProgress(
  url: string,
  file: File,
  contentType: string = file.type,
  createRequest: () => XMLHttpRequest = () => new XMLHttpRequest(),
): Observable<number> {
  return new Observable<number>((subscriber): (() => void) => {
    const request = createRequest();
    request.open('PUT', url, true);
    request.setRequestHeader('Content-Type', contentType);
    request.upload.onprogress = (event): void => {
      if (!event.lengthComputable || event.total <= 0) return;
      // 100 only comes with the answer: the bytes can be sent and storage still refuse them.
      subscriber.next(Math.min(99, Math.floor((event.loaded / event.total) * 100)));
    };
    request.onload = (): void => {
      if (request.status >= 200 && request.status < 300) {
        subscriber.next(100);
        subscriber.complete();
        return;
      }
      subscriber.error(new Error(`Upload failed with status ${request.status}`));
    };
    request.onerror = (): void => subscriber.error(new Error('Network error during upload'));
    request.send(file);

    return () => {
      // Teardown after the answer must not report an error: the handlers go before the abort.
      request.onload = null;
      request.onerror = null;
      request.upload.onprogress = null;
      request.abort();
    };
  });
}
