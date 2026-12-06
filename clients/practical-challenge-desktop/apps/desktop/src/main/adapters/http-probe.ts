import http from 'node:http';

/** True when `url` answers an HTTP request with a status below 500. Never rejects. */
export function probeHttp(url: string, timeoutMs = 2_000): Promise<boolean> {
  return new Promise((resolve) => {
    const request = http.get(url, (response) => {
      response.resume();
      resolve((response.statusCode ?? 500) < 500);
    });
    request.setTimeout(timeoutMs, () => {
      request.destroy();
    });
    request.on('error', () => {
      resolve(false);
    });
  });
}
