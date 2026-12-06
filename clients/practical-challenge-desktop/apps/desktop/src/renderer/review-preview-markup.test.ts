import { describe, expect, it } from 'vitest';
import { reviewPreviewMarkup } from './review-preview-markup';

describe('review preview page', () => {
  it('lists one tab and one iframe per origin, front first', () => {
    const page = reviewPreviewMarkup([
      { label: 'Front', origin: 'http://127.0.0.1:4001', path: '/' },
      { label: 'api', origin: 'http://127.0.0.1:4002', path: '/swagger-ui/index.html' },
    ]);
    expect(page).toContain('role="tablist"');
    expect(page).toContain('>Front</button>');
    expect(page).toContain('>api</button>');
    expect(page).not.toContain('id="tab-api"');
    expect(page).toContain('src="http://127.0.0.1:4001/"');
    expect(page).toContain('src="http://127.0.0.1:4002/swagger-ui/index.html"');
    expect(page.match(/id="panel-/g)).toHaveLength(2);
    expect(page).toContain('id="panel-1" class="review-preview__panel" role="tabpanel"');
    expect(page).toContain('aria-labelledby="tab-1" hidden');
  });

  it('adds the API tab that hosts the Postman client in the same page', () => {
    const page = reviewPreviewMarkup(
      [{ label: 'Front', origin: 'http://127.0.0.1:4001', path: '/' }],
      'es',
      { api: true },
    );
    expect(page).toContain('id="tab-api"');
    expect(page).toContain('id="panel-api"');
    expect(page).toContain('id="api-panel"');
    expect(page).not.toContain('tpi-assessment://review-api');
  });

  it('escapes a tab label and an origin instead of interpolating markup', () => {
    const page = reviewPreviewMarkup([
      { label: '<img src=x onerror=alert(1)>', origin: 'http://127.0.0.1:4001', path: '/' },
    ]);
    expect(page).not.toContain('<img src=x');
    expect(page).toContain('&lt;img src=x onerror=alert(1)&gt;');
  });
});
