import { describe, expect, it } from 'vitest';
import consentText from '../main/consent/consent-2026-1.md?raw';
import { parseConsent, parseInline } from './consent-view';

describe('parseInline', () => {
  it('marks bold segments and drops empty ones', () => {
    expect(parseInline('a **b** c')).toEqual([
      { text: 'a ', bold: false },
      { text: 'b', bold: true },
      { text: ' c', bold: false },
    ]);
    expect(parseInline('**only**')).toEqual([{ text: 'only', bold: true }]);
    expect(parseInline('')).toEqual([]);
  });

  it('never produces markup: angle brackets stay text', () => {
    expect(parseInline('<img src=x onerror=alert(1)>')).toEqual([
      { text: '<img src=x onerror=alert(1)>', bold: false },
    ]);
  });
});

describe('parseConsent', () => {
  it('reads headings, paragraphs and lists', () => {
    const blocks = parseConsent(
      '# Title\n\nSome text\nover two lines.\n\n## Part\n\n- one\n- two\n',
    );
    expect(blocks.map((b) => b.kind)).toEqual(['heading', 'paragraph', 'heading', 'list']);
    expect(blocks[1]).toEqual({
      kind: 'paragraph',
      parts: [{ text: 'Some text over two lines.', bold: false }],
    });
    expect(blocks[3]).toMatchObject({
      kind: 'list',
      items: [expect.any(Array), expect.any(Array)],
    });
  });

  it('joins the continuation lines of a bullet', () => {
    const blocks = parseConsent('- first line\n  second line\n- other\n');
    expect(blocks).toHaveLength(1);
    const list = blocks[0];
    expect(list?.kind === 'list' ? list.items[0]?.map((p) => p.text).join('') : '').toBe(
      'first line second line',
    );
  });

  it('shows every sentence of the real consent text 2026-1', () => {
    const blocks = parseConsent(consentText);
    const shown = blocks
      .flatMap((b) =>
        b.kind === 'list'
          ? b.items.map((i) => i.map((p) => p.text).join(''))
          : [b.parts.map((p) => p.text).join('')],
      )
      .join(' ');
    for (const needle of [
      '5 years',
      'professor of the course',
      'ADMIN',
      'GESTOR',
      'nothing is sent to the server',
    ]) {
      expect(shown).toContain(needle);
    }
  });
});
