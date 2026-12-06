import { interactiveHtmlDocument } from './interactive-html';

describe('interactiveHtmlDocument', () => {
  it('keeps inline scripts and puts a restrictive policy before them', () => {
    const document = interactiveHtmlDocument(
      '<!doctype html><html><head></head><body><script>window.answer = 42</script></body></html>',
    );

    expect(document.indexOf('Content-Security-Policy')).toBeLessThan(
      document.indexOf('window.answer'),
    );
    expect(document).toContain("script-src 'unsafe-inline'");
    expect(document).toContain("connect-src 'none'");
    expect(document).toContain('window.answer = 42');
  });

  it('removes external navigation, frames, base URLs, and refresh directives', () => {
    const document = interactiveHtmlDocument(
      '<html><head><base href="https://example.org/"><meta http-equiv="refresh" content="0;url=https://example.org"></head>' +
        '<body><a href="https://example.org">External</a><a href="#part">Local</a><iframe></iframe></body></html>',
    );
    const parsed = new DOMParser().parseFromString(document, 'text/html');

    expect(parsed.querySelector('base, meta[http-equiv="refresh" i], iframe')).toBeNull();
    expect(parsed.querySelector('a[href^="https://"]')).toBeNull();
    expect(parsed.querySelector('a[href="#part"]')).not.toBeNull();
  });
});
