import { describe, expect, it } from 'vitest';

import { cleanRichHtml } from './html-sanitize';

describe('cleanRichHtml', () => {
  it('removes SVG animation that would turn a link into javascript: after cleaning', () => {
    const cleaned = cleanRichHtml(
      '<svg><a><animate attributeName="href" values="javascript:alert(1)"></animate>' +
        '<set attributeName="href" to="javascript:alert(2)"></set>' +
        '<animateMotion dur="1s"></animateMotion>' +
        '<animateTransform attributeName="transform"></animateTransform>' +
        '<text>Abrir</text></a></svg>',
    );

    expect(cleaned).not.toMatch(/animate|<set/i);
    expect(cleaned).not.toContain('javascript:');
    expect(cleaned).toContain('<text>Abrir</text>');
  });

  it('removes noscript, whose attribute text the page would read as live markup', () => {
    const cleaned = cleanRichHtml(
      '<p>Hola</p><noscript><p title="</noscript><img src=x onerror=alert(1)>"></p></noscript>',
    );

    expect(cleaned).not.toContain('noscript');
    expect(cleaned).not.toContain('onerror');
    expect(cleaned).toBe('<p>Hola</p>');
  });

  it('keeps the markup the course editor produces', () => {
    const html =
      '<p style="color: red">Texto</p><table><tbody><tr><td>1</td></tr></tbody></table>' +
      '<svg viewBox="0 0 10 10"><circle cx="5" cy="5" r="4"></circle></svg>';

    expect(cleanRichHtml(html)).toBe(html);
  });
});
