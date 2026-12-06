/** Content policy applied to interactive activities before they enter the sandbox. */
const INTERACTIVE_HTML_CSP = [
  "default-src 'none'",
  "script-src 'unsafe-inline'",
  "style-src 'unsafe-inline'",
  'img-src data: blob:',
  'media-src data: blob:',
  'font-src data:',
  "connect-src 'none'",
  "form-action 'none'",
  "frame-src 'none'",
  "object-src 'none'",
  "base-uri 'none'",
].join('; ');

/** Keeps activities that use localStorage functional without exposing browser or platform storage. */
const OPAQUE_STORAGE_SHIM = `(() => {
  const values = new Map();
  const storage = {
    get length() { return values.size; },
    clear() { values.clear(); },
    getItem(key) { return values.has(String(key)) ? values.get(String(key)) : null; },
    key(index) { return [...values.keys()][index] ?? null; },
    removeItem(key) { values.delete(String(key)); },
    setItem(key, value) { values.set(String(key), String(value)); },
  };
  Object.defineProperty(window, 'localStorage', { configurable: false, value: storage });
})();`;

/**
 * Adds a restrictive policy to a complete, self-contained HTML document. DOMParser keeps scripts
 * inert while parsing; the returned string is only run later inside an opaque-origin sandbox.
 */
export function interactiveHtmlDocument(source: string): string {
  const parsed = new DOMParser().parseFromString(source, 'text/html');
  parsed
    .querySelectorAll('base, iframe, meta[http-equiv="refresh" i]')
    .forEach(node => node.remove());
  parsed
    .querySelectorAll('meta[http-equiv="content-security-policy" i]')
    .forEach(node => node.remove());

  const policy = parsed.createElement('meta');
  policy.httpEquiv = 'Content-Security-Policy';
  policy.content = INTERACTIVE_HTML_CSP;
  parsed.head.prepend(policy);

  const storageShim = parsed.createElement('script');
  storageShim.textContent = OPAQUE_STORAGE_SHIM;
  policy.after(storageShim);

  parsed.querySelectorAll('a[href], area[href]').forEach(link => {
    const href = link.getAttribute('href')?.trim() ?? '';
    if (href && !href.startsWith('#')) {
      link.removeAttribute('href');
    }
  });

  return `<!doctype html>${parsed.documentElement.outerHTML}`;
}
