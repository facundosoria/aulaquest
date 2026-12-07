import { vi } from 'vitest';
import {
  buildPreviewDocument,
  descriptionToPlain,
  looksLikeHtmlSource,
  sanitizeStyle,
  htmlToPlain,
  isHtmlDescription,
  legacyPlainToHtml,
  normalizeDescription,
  ownBackgroundColor,
  safeChallengeUrl,
  sanitizeDescriptionHtml,
  sanitizeDescriptionHtmlChecked,
} from './challenge-html.util';

/** The text color of the shell in each theme, as the page reads it from the browser. */
const TEXT = { light: '#1e293b', dark: '#f8fafc' } as const;

describe('challenge HTML', () => {
  const kept: [string, string][] = [
    ['<p>hola</p>', '<p>hola</p>'],
    ['<br>', '<br>'],
    ['<strong>x</strong>', '<strong>x</strong>'],
    ['<b>x</b>', '<b>x</b>'],
    ['<em>x</em>', '<em>x</em>'],
    ['<i>x</i>', '<i>x</i>'],
    ['<code>x</code>', '<code>x</code>'],
    ['<pre>x</pre>', '<pre>x</pre>'],
    ['<ul><li>x</li></ul>', '<ul><li>x</li></ul>'],
    ['<ol><li>x</li></ol>', '<ol><li>x</li></ol>'],
    ['<blockquote>x</blockquote>', '<blockquote>x</blockquote>'],
    ['<h2>x</h2>', '<h2>x</h2>'],
    ['<h3>x</h3>', '<h3>x</h3>'],
  ];
  for (const [source, expected] of kept)
    it(`keeps ${source}`, () => expect(sanitizeDescriptionHtml(source)).toBe(expected));
  const removed: [string, string][] = [
    ['<span class="x" id="y">hi</span>', '<span>hi</span>'],
    ['<p onclick="evil()">hi</p>', '<p>hi</p>'],
    ['<script>alert(1)</script>', ''],
    ['<style>body{}</style>', ''],
    ['<iframe src="https://x">x</iframe>', ''],
    ['<img src=x onerror=evil()>', ''],
    ['<svg onload=evil()>x</svg>', ''],
    ['<input value=x>', ''],
  ];
  for (const [source, expected] of removed)
    it(`removes unsafe ${source}`, () => expect(sanitizeDescriptionHtml(source)).toBe(expected));
  it('allows https links and forces isolation', () =>
    expect(sanitizeDescriptionHtml('<a href="https://x.test" onclick="x()">go</a>')).toBe(
      '<a href="https://x.test" rel="noopener noreferrer" target="_blank">go</a>',
    ));
  it('allows mailto links', () =>
    expect(sanitizeDescriptionHtml('<a href="mailto:a@b.test">mail</a>')).toContain(
      'href="mailto:a@b.test"',
    ));
  it('drops javascript links', () =>
    expect(sanitizeDescriptionHtml('<a href="javascript:alert(1)">x</a>')).toBe('<a>x</a>'));
  it('drops data links', () =>
    expect(sanitizeDescriptionHtml('<a href="data:text/html,x">x</a>')).toBe('<a>x</a>'));
  it('drops http links', () =>
    expect(sanitizeDescriptionHtml('<a href="http://x.test">x</a>')).toBe('<a>x</a>'));
  it('drops relative links', () =>
    expect(sanitizeDescriptionHtml('<a href="/x">x</a>')).toBe('<a>x</a>'));
  it('allows a safe URL', () =>
    expect(safeChallengeUrl(' https://x.test ')).toBe('https://x.test'));
  it('rejects a malformed URL', () => expect(safeChallengeUrl('https://')).toBe(''));
  it('converts one plain paragraph', () => expect(legacyPlainToHtml('hello')).toBe('<p>hello</p>'));
  it('converts single newlines to breaks', () =>
    expect(legacyPlainToHtml('a\nb')).toBe('<p>a<br>b</p>'));
  it('converts blank lines to paragraphs', () =>
    expect(legacyPlainToHtml('a\n\nb')).toBe('<p>a</p><p>b</p>'));
  it('escapes legacy plain text', () =>
    expect(legacyPlainToHtml('<b>x</b>')).toBe('<p>&lt;b&gt;x&lt;/b&gt;</p>'));
  it('keeps an empty legacy description empty', () => expect(legacyPlainToHtml('  ')).toBe(''));
  it('detects HTML paragraphs', () => expect(isHtmlDescription('<p>x</p>')).toBe(true));
  it('does not mistake plain comparison signs for HTML', () =>
    expect(isHtmlDescription('a < b')).toBe(false));
  it('normalizes legacy plain descriptions', () =>
    expect(normalizeDescription('a\nb')).toBe('<p>a<br>b</p>'));
  it('renders a Markdown description', () =>
    expect(normalizeDescription('Hola **mundo**\n\n- uno\n- dos')).toBe(
      '<p>Hola <strong>mundo</strong></p>\n<ul>\n<li>uno</li>\n<li>dos</li>\n</ul>',
    ));
  it('renders a Markdown link with the https policy', () =>
    expect(normalizeDescription('[guía](https://ejemplo.test/g)')).toContain(
      '<a href="https://ejemplo.test/g" rel="noopener noreferrer" target="_blank">guía</a>',
    ));
  it('never reads raw HTML typed inside Markdown as markup', () => {
    const html = normalizeDescription('H</</</ y **negrita**');
    expect(html).toBe('<p>H&lt;/&lt;/&lt;/ y <strong>negrita</strong></p>');
  });
  it('shows an image as a link instead of loading it', () => {
    const html = normalizeDescription('![logo](https://ejemplo.test/a.png)');
    expect(html).not.toContain('<img');
    expect(html).toContain('logo');
  });
  it('drops a javascript link from Markdown', () =>
    expect(normalizeDescription('[x](javascript:alert(1))')).not.toContain('javascript'));
  it('does not mistake a tag inside code for an HTML description', () => {
    expect(isHtmlDescription('Usá `<p>` para párrafos')).toBe(false);
    expect(normalizeDescription('Usá `<p>` para párrafos')).toContain('<code>&lt;p&gt;</code>');
  });
  it('detects HTML saved by the old editor, even when it starts with text', () => {
    expect(isHtmlDescription('<p>x</p>')).toBe(true);
    expect(isHtmlDescription('  \n<div>x</div>')).toBe(true);
    expect(isHtmlDescription('hola <strong>mundo</strong>')).toBe(true);
    expect(isHtmlDescription('ver la <a href="https://x.test">guía</a>')).toBe(true);
    expect(isHtmlDescription('<strong>Atención:</strong> leé todo')).toBe(true);
  });
  it('renders old descriptions that start with text or a format tag as HTML', () => {
    expect(normalizeDescription('hola <strong>mundo</strong>')).toBe('hola <strong>mundo</strong>');
    expect(normalizeDescription('<strong>Atención:</strong> leé todo')).toBe(
      '<strong>Atención:</strong> leé todo',
    );
    expect(normalizeDescription('ver la <a href="https://x.test">guía</a>')).toBe(
      'ver la <a href="https://x.test" rel="noopener noreferrer" target="_blank">guía</a>',
    );
  });
  it('keeps Markdown that only mentions a tag that is never closed', () => {
    expect(isHtmlDescription('Usá <div> para **agrupar**')).toBe(false);
    expect(isHtmlDescription('Usá <p> y <ul> en tu página')).toBe(false);
    expect(isHtmlDescription('Usá `<b>x</b>` para negrita')).toBe(false);
  });
  it('keeps the Markdown of a description that mentions a tag in the middle', () => {
    const html = normalizeDescription('Usá <div> para **agrupar**');
    expect(html).toContain('<strong>agrupar</strong>');
    expect(html).toContain('&lt;div&gt;');
  });
  it('never reads Markdown when extracting plain text from HTML', () => {
    expect(htmlToPlain('1. Introducción')).toBe('1. Introducción');
    expect(htmlToPlain('# Motor de desafíos')).toBe('# Motor de desafíos');
  });
  it('extracts plain text from a Markdown description, keeping the list markers', () => {
    expect(descriptionToPlain('Hola **mundo**\n\n- uno\n- dos')).toBe('Hola mundo\n- uno\n- dos');
    expect(descriptionToPlain('Pasos:\n\n1. Uno\n2. Dos')).toBe('Pasos:\n1. Uno\n2. Dos');
  });
  it('extracts plain text from an HTML description with the same markers', () =>
    expect(descriptionToPlain('<ol><li>a</li><li>b</li></ol><ul><li>c</li></ul>')).toBe(
      '1. a\n2. b\n\n- c',
    ));
  it('normalizes stored HTML', () =>
    expect(normalizeDescription('<p onclick="x()">a</p>')).toBe('<p>a</p>'));
  it('extracts plain text with block boundaries', () =>
    expect(htmlToPlain('<p>a</p><p>b<br>c</p>')).toBe('a\nb\nc'));
  it('extracts list items on separate lines', () =>
    expect(htmlToPlain('<ul><li>a</li><li>b</li></ul>')).toBe('a\nb'));
});

describe('rich HTML descriptions', () => {
  const page = `<!DOCTYPE html>
<html lang="es"><head><meta charset="UTF-8"><title>Desafío | CodeQuest</title></head>
<body style="margin:0;font-family:Arial,sans-serif;background:#0f172a;color:#e2e8f0;">
<header style="padding:20px 7%;display:flex;justify-content:space-between;border-bottom:1px solid #334155;">
<h2 style="margin:0;color:#38bdf8;">CodeQuest</h2><span style="color:#94a3b8;">Nivel 03</span></header>
</body></html>`;

  it('renders a whole page pasted as source: structure and safe styles are kept', () => {
    const html = sanitizeDescriptionHtml(page);
    expect(html).toContain('<header style="padding:20px 7%;display:flex;');
    expect(html).toContain('<h2 style="margin:0;color:#38bdf8">CodeQuest</h2>');
    expect(html).toContain('<span style="color:#94a3b8">Nivel 03</span>');
    expect(html).not.toMatch(/<!doctype|<html|<head[\s>]|<meta|<title|Desafío \| CodeQuest/i);
  });

  it('moves the style of <body> to a wrapper so the page keeps its background', () => {
    const html = sanitizeDescriptionHtml(page);
    expect(
      html.startsWith('<div style="margin:0;font-family:Arial,sans-serif;background:#0f172a;'),
    ).toBe(true);
  });

  it('keeps the styles of ordinary blocks', () => {
    expect(sanitizeDescriptionHtml('<div style="color:red;padding:8px">x</div>')).toBe(
      '<div style="color:red;padding:8px">x</div>',
    );
  });

  const blocked: [string, string][] = [
    ['<p style="position:fixed;top:0">x</p>', '<p>x</p>'],
    ['<p style="background:url(https://evil.test/a.png)">x</p>', '<p>x</p>'],
    ['<p style="width:expression(alert(1))">x</p>', '<p>x</p>'],
    ['<p style="color:red;z-index:9999;transform:scale(9)">x</p>', '<p style="color:red">x</p>'],
    ['<p style="display:none">x</p>', '<p>x</p>'],
    ['<p style="background:var(--x)">x</p>', '<p>x</p>'],
    ['<p style="color:\\72ed">x</p>', '<p>x</p>'],
    ['<p class="a" id="b" onclick="bad()">x</p>', '<p>x</p>'],
    ['<style>p{color:red}</style><p>x</p>', '<p>x</p>'],
    ['<link rel="stylesheet" href="https://evil.test/a.css"><p>x</p>', '<p>x</p>'],
    ['<img src="https://evil.test/a.png" onerror="bad()"><p>x</p>', '<p>x</p>'],
  ];
  for (const [source, expected] of blocked) {
    it(`drops ${source}`, () => expect(sanitizeDescriptionHtml(source)).toBe(expected));
  }

  it('sanitizes a style attribute declaration by declaration', () => {
    expect(sanitizeStyle('color:red;position:absolute;margin:0 auto;background:url(x)')).toBe(
      'color:red;margin:0 auto',
    );
    expect(sanitizeStyle('')).toBe('');
    expect(sanitizeStyle('display:flex;display:inline-block')).toBe(
      'display:flex;display:inline-block',
    );
  });

  it('rejects resource-loading and unknown CSS functions, including nested functions', () => {
    for (const value of [
      "image-set('https://evil.example/p.png' 1x)",
      "-webkit-image-set('https://evil.example/p.png' 1x)",
      "src('https://evil.example/p.png')",
      "image('https://evil.example/p.png')",
      "cross-fade('https://evil.example/p.png', red)",
      'linear-gradient(red, image-set("https://evil.example/p.png" 1x))',
      'element(#external)',
    ]) {
      expect(sanitizeStyle(`background-image:${value};color:red`)).toBe('color:red');
    }
    expect(
      sanitizeStyle('background:linear-gradient(rgb(1, 2, 3), #fff);width:calc(100% - 2px)'),
    ).toBe('background:linear-gradient(rgb(1, 2, 3), #fff);width:calc(100% - 2px)');
  });

  it('rejects obfuscated resource-loading functions (case, spacing, comments, escapes)', () => {
    for (const value of [
      "IMAGE-SET('https://evil.example/p.png' 1x)",
      "image-set   ('https://evil.example/p.png' 1x)",
      "ima/**/ge-set('https://evil.example/p.png' 1x)",
      "\\69mage-set('https://evil.example/p.png' 1x)",
      '\\75rl(https://evil.example/p.png)',
      'URL (https://evil.example/p.png)',
      'expression(alert(1))',
      'paint(evil)',
    ]) {
      expect(sanitizeStyle(`background-image:${value};color:red`)).toBe('color:red');
    }
  });

  it('returns a dark page background when the light theme text cannot read on it but the dark one can', () => {
    expect(ownBackgroundColor('<div style="background:#1a2a6c">x</div>', TEXT.dark)).toBe(
      '#1a2a6c',
    );
    expect(ownBackgroundColor('<div style="background-color:#080816">x</div>', TEXT.dark)).toBe(
      '#080816',
    );
    expect(ownBackgroundColor('<div style="background:#000">x</div>', TEXT.dark)).toBe('#000');
  });

  it('returns a light page background for the light theme', () => {
    expect(ownBackgroundColor('<div style="background:#ffffff">x</div>', TEXT.light)).toBe(
      '#ffffff',
    );
    expect(ownBackgroundColor('<div style="background:#f1f5f9">x</div>', TEXT.light)).toBe(
      '#f1f5f9',
    );
  });

  it('reads the shell text as the browser reports it, in rgb()', () => {
    const dark = 'rgb(248, 250, 252)';
    expect(ownBackgroundColor('<div style="background:#1a2a6c">x</div>', dark)).toBe('#1a2a6c');
    expect(ownBackgroundColor('<div style="background:#ffffff">x</div>', dark)).toBeNull();
    expect(ownBackgroundColor('<div style="background:#ffffff">x</div>', 'rgb(30 41 59)')).toBe(
      '#ffffff',
    );
  });

  it('paints nothing when the shell text color cannot be read', () => {
    for (const text of ['', 'currentcolor', 'transparent', 'red']) {
      expect(ownBackgroundColor('<div style="background:#1a2a6c">x</div>', text)).toBeNull();
    }
  });

  it('rejects a background the active theme text cannot be read on', () => {
    expect(ownBackgroundColor('<div style="background:#1a2a6c">x</div>', TEXT.light)).toBeNull();
    expect(ownBackgroundColor('<div style="background:#ffffff">x</div>', TEXT.dark)).toBeNull();
  });

  it('never paints the shell with transparent, invalid, or insufficient-contrast colors', () => {
    for (const theme of ['light', 'dark'] as const) {
      const text = TEXT[theme];
      for (const color of [
        'transparent',
        'inherit',
        'initial',
        'unset',
        'revert',
        'revert-layer',
        'currentcolor',
        'notacolor',
        '#12345',
        '#fff8',
        '#888888',
        'rgba(0,0,0,0.5)',
        'white',
        'navy',
        'linear-gradient(#000,#111)',
      ]) {
        expect(ownBackgroundColor(`<div style="background:${color}">x</div>`, text)).toBeNull();
      }
    }
  });

  it('survives known mXSS payloads: the output is stable and has no active markup', () => {
    const payloads = [
      '<noscript><p title="</noscript><img src=x onerror=alert(1)>">x</p></noscript>',
      '<style><a title="</style><img src=x onerror=alert(1)>">x</a></style>',
      '<svg><style><a title="</style><img src=x onerror=alert(1)>"></style></svg>',
      '<math><mtext><table><mglyph><style><img src=x onerror=alert(1)>',
      '<form><math><mtext></form><form><mglyph><style></math><img src onerror=alert(1)>',
      '<svg></p><style><a id="</style><img src=1 onerror=alert(1)>">',
      '<p><template><img src=x onerror=alert(1)></template></p>',
      '<div style="background:url(javascript:alert(1))">x</div>',
    ];
    for (const payload of payloads) {
      const out = sanitizeDescriptionHtml(payload);
      const doc = new DOMParser().parseFromString(out, 'text/html');
      expect(doc.querySelector('img,svg,math,style,script,noscript,template,form')).toBeNull();
      expect(doc.querySelector('[onerror],[onclick]')).toBeNull();
      expect(sanitizeDescriptionHtml(out)).toBe(out);
    }
  });

  it('says when the mXSS guard refuses the markup and shows only its text', () => {
    const parse = DOMParser.prototype.parseFromString;
    let calls = 0;
    // The second sanitization reads the markup differently: the pattern the guard looks for.
    const spy = vi.spyOn(DOMParser.prototype, 'parseFromString').mockImplementation(function (
      this: DOMParser,
      text,
      type,
    ) {
      // Each sanitization reads the text twice (DOMPurify, then the link pass): the fourth read is the
      // body of the second sanitization.
      const sanitizedRead = text === '<p>Hola <b>mundo</b></p>';
      if (sanitizedRead) calls += 1;
      return parse.call(this, sanitizedRead && calls === 4 ? '<p>changed</p>' : text, type);
    });
    try {
      const result = sanitizeDescriptionHtmlChecked('<p>Hola <b>mundo</b></p>');
      expect(result.rejected).toBe(true);
      expect(result.html).toBe('<p>Hola mundo</p>');
    } finally {
      spy.mockRestore();
    }
  });

  it('does not flag a description that passes the guard', () => {
    expect(sanitizeDescriptionHtmlChecked('<p>Hola</p>')).toEqual({
      html: '<p>Hola</p>',
      rejected: false,
    });
    expect(sanitizeDescriptionHtmlChecked('  ')).toEqual({ html: '', rejected: false });
  });

  it('keeps headings level one to six', () => {
    expect(sanitizeDescriptionHtml('<h1>A</h1><h4>B</h4>')).toBe('<h1>A</h1><h4>B</h4>');
  });

  it('keeps tables', () => {
    const table =
      '<table><tbody><tr><th colspan="2">T</th></tr><tr><td>a</td><td>b</td></tr></tbody></table>';
    expect(sanitizeDescriptionHtml(table)).toBe(table);
  });

  it('recognizes HTML source pasted as text', () => {
    expect(looksLikeHtmlSource(page)).toBe(true);
    expect(looksLikeHtmlSource('<div><p>x</p></div>')).toBe(true);
    expect(looksLikeHtmlSource('  <section>hola</section>  ')).toBe(true);
  });

  it('does not take ordinary text for HTML source', () => {
    expect(looksLikeHtmlSource('Usá la etiqueta <div> para agrupar')).toBe(false);
    expect(looksLikeHtmlSource('a < b y c > d')).toBe(false);
    expect(looksLikeHtmlSource('<br>')).toBe(false);
    expect(looksLikeHtmlSource('')).toBe(false);
  });

  it('detects stored HTML made of the new block tags', () => {
    expect(isHtmlDescription('<div style="color:red">x</div>')).toBe(true);
    expect(isHtmlDescription('<header>x</header>')).toBe(true);
  });

  it('reads the text of block layouts on separate lines', () => {
    expect(htmlToPlain('<div>uno</div><div>dos</div>')).toBe('uno\ndos');
  });
});

describe('preview page', () => {
  it('is a full page with the title as heading and the description after it', () => {
    const doc = buildPreviewDocument('Mi título', '<p>Cuerpo</p>');
    expect(doc.startsWith('<!doctype html>')).toBe(true);
    expect(doc).toContain('<h1 class="challenge-title">Mi título</h1><p>Cuerpo</p>');
  });

  it('has no heading while there is no title', () => {
    expect(buildPreviewDocument('  ', '<p>x</p>')).not.toContain('challenge-title">');
  });

  it('escapes the title and sanitizes the description', () => {
    const doc = buildPreviewDocument('<b>t</b>', '<p onclick="bad()">x</p><script>bad()</script>');
    expect(doc).toContain('&lt;b&gt;t&lt;/b&gt;');
    expect(doc).not.toContain('onclick');
    expect(doc).not.toContain('<script>bad');
  });

  it('keeps the styles of the description so it looks as in the challenges', () => {
    expect(buildPreviewDocument('T', '<div style="color:red">x</div>')).toContain(
      '<div style="color:red">x</div>',
    );
  });
});
