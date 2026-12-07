import { describe, expect, it } from 'vitest';

import {
  htmlPageBytes,
  htmlPageDocument,
  htmlPageFileName,
  htmlPageFragment,
  isHtmlPage,
  removalCount,
  renderHtmlPage,
  sanitizeHtmlPage,
} from './html-page';

describe('isHtmlPage', () => {
  it('knows a page by its type or its file name, and only among files', () => {
    expect(isHtmlPage({ type: 'FILE', fileName: 'a.bin', contentType: 'text/html' })).toBe(true);
    expect(
      isHtmlPage({ type: 'FILE', fileName: 'a', contentType: 'text/html; charset=utf-8' }),
    ).toBe(true);
    expect(isHtmlPage({ type: 'FILE', fileName: 'Clase.HTML', contentType: null })).toBe(true);
    expect(isHtmlPage({ type: 'FILE', fileName: 'guia.pdf', contentType: 'application/pdf' })).toBe(
      false,
    );
    expect(isHtmlPage({ type: 'LINK', fileName: 'x.html', contentType: 'text/html' })).toBe(false);
  });
});

describe('htmlPageFileName', () => {
  it('turns the title into a plain file name, never empty', () => {
    expect(htmlPageFileName('Programación III: Introducción')).toBe(
      'programacion-iii-introduccion.html',
    );
    expect(htmlPageFileName('¡¡!!')).toBe('pagina.html');
  });
});

describe('htmlPageBytes', () => {
  it('counts UTF-8 bytes, as the upload does', () => {
    expect(htmlPageBytes('ñ')).toBe(2);
  });
});

describe('sanitizeHtmlPage', () => {
  it('keeps formatting, inline styles, style blocks, tables and images', () => {
    const page =
      '<style>.box { color: red; }</style>' +
      '<div class="box" style="border: 1px solid #ccc">Hola <strong>mundo</strong></div>' +
      '<table><tr><td>1</td></tr></table>' +
      '<img src="https://example.com/a.png" alt="a"><img src="data:image/png;base64,AAAA" alt="b">' +
      '<a href="https://utn.edu.ar">UTN</a>';
    const result = sanitizeHtmlPage(page);
    expect(removalCount(result.removed)).toBe(0);
    expect(result.html).toContain('<style>.box { color: red; }</style>');
    expect(result.html).toContain('style="border: 1px solid #ccc"');
    expect(result.html).toContain('<table>');
    expect(result.html).toContain('data:image/png;base64,AAAA');
    expect(result.html).toContain('href="https://utn.edu.ar"');
  });

  it('reduces a pasted full document to its fragment, keeping its title, metas and styles', () => {
    const pasted = [
      '<!DOCTYPE html>',
      '<html lang="es">',
      '<head>',
      '  <meta charset="UTF-8">',
      '  <title>Página de prueba</title>',
      '  <style>h1 { color: teal; }</style>',
      '</head>',
      '<body>',
      '  <h1>¡Hola, mundo!</h1>',
      '  <p>Este es un párrafo de prueba en HTML.</p>',
      '</body>',
      '</html>',
    ].join('\n');
    const result = sanitizeHtmlPage(pasted);
    expect(removalCount(result.removed)).toBe(0);
    expect(result.html).not.toMatch(/<html|<head|<body|doctype/i);
    expect(result.html).toContain('<title>Página de prueba</title>');
    expect(result.html).toContain('<meta charset="UTF-8">');
    expect(result.html).toContain('<style>h1 { color: teal; }</style>');
    expect(result.html).toContain('<h1>¡Hola, mundo!</h1>');
    expect(result.html).toContain('<p>Este es un párrafo de prueba en HTML.</p>');
  });

  it('keeps a title or plain meta written in a fragment, but not a meta http-equiv', () => {
    const result = sanitizeHtmlPage(
      '<meta charset="UTF-8"><title>X</title><meta http-equiv="refresh" content="0"><p>Texto</p>',
    );
    expect(result.removed.embeds).toBe(1);
    expect(result.html).toBe('<meta charset="UTF-8"><title>X</title><p>Texto</p>');
  });

  it('takes out every way of running code and says how many', () => {
    const result = sanitizeHtmlPage(
      '<p onclick="steal()">a</p>' +
        '<script>alert(1)</script><noscript>x</noscript>' +
        '<iframe src="https://x"></iframe><object data="x"></object><embed src="x">' +
        '<base href="https://evil"><meta http-equiv="refresh" content="0;url=https://evil">' +
        '<a href="javascript:alert(1)">b</a><a href=" JAVASCRIPT:alert(1)">c</a>' +
        '<img src="data:text/html,<script>1</script>">' +
        '<div style="background: url(javascript:alert(1))">d</div>' +
        '<svg><a xlink:href="javascript:alert(1)">e</a></svg>',
    );
    expect(result.html).not.toMatch(/script|onclick|iframe|object|embed|<base|http-equiv/i);
    expect(result.html).not.toMatch(/javascript:/i);
    expect(result.removed).toEqual({ scripts: 2, embeds: 5, handlers: 1, unsafeUrls: 5 });
    expect(result.html).toContain('<p>a</p>');
  });

  it('keeps links to the web, mail and phone, which open in a new tab', () => {
    const page = sanitizeHtmlPage(
      '<a href="https://utn.edu.ar">a</a><a href="mailto:usuario35@example.com">b</a><a href="tel:123">c</a>',
    );
    expect(page.html).toBe(
      '<a href="https://utn.edu.ar">a</a><a href="mailto:usuario35@example.com">b</a><a href="tel:123">c</a>',
    );
  });

  it('keeps a jump to a part of the page inside the frame', () => {
    expect(sanitizeHtmlPage('<a href="#tema-2">Cursos</a>').html).toBe(
      '<a href="#tema-2" target="_self">Cursos</a>',
    );
  });

  it('stops placeholder and relative links, which would open the platform, without counting them', () => {
    const page = sanitizeHtmlPage(
      '<a class="btn" href="#">Ver material</a><a href="">b</a><a href="/dashboard">c</a>' +
        '<a href="clase-2.html">d</a>',
    );
    expect(page.html).toBe('<a class="btn">Ver material</a><a>b</a><a>c</a><a>d</a>');
    expect(removalCount(page.removed)).toBe(0);
  });

  it('keeps a style that uses scroll-behavior and drops only the old IE behavior', () => {
    const page = sanitizeHtmlPage(
      '<style>html { scroll-behavior: smooth } .a { overscroll-behavior:none }</style><p>a</p>',
    );
    expect(page.html).toContain('scroll-behavior: smooth');
    expect(page.removed.unsafeUrls).toBe(0);

    const ie = sanitizeHtmlPage(
      '<style>p { behavior: url(x.htc) }</style><p style="behavior:url(y)">b</p>',
    );
    expect(ie.html).not.toMatch(/behavior/);
    expect(ie.removed.unsafeUrls).toBe(2);
  });
});

describe('htmlPageFragment', () => {
  it('keeps the body of a full document and moves its head to the top', () => {
    const fragment = htmlPageFragment(
      '<!doctype html><html><head><title>t</title><style>h1{color:blue}</style></head>' +
        '<body><h1>Hola</h1></body></html>',
    );
    expect(fragment).toBe('<title>t</title>\n<style>h1{color:blue}</style>\n<h1>Hola</h1>');
  });

  it('takes back only what the professor wrote from a stored page, not the platform head', () => {
    const own = '<title>Mía</title>\n<style>p{color:red}</style>\n<p>Hola</p>';
    const fragment = htmlPageFragment(htmlPageDocument(own, 'T'));
    expect(fragment).toBe(own);
    // Saved again and reopened, nothing piles up.
    expect(htmlPageFragment(htmlPageDocument(fragment, 'T'))).toBe(own);
  });

  it('leaves a fragment as it is', () => {
    expect(htmlPageFragment('  <p>Hola</p> ')).toBe('<p>Hola</p>');
  });
});

describe('htmlPageDocument and renderHtmlPage', () => {
  it('wraps the page with a policy that blocks scripts and links that open apart', () => {
    const doc = htmlPageDocument('<p>Hola</p>', 'Clase <1>');
    expect(doc).toContain('<meta http-equiv="Content-Security-Policy"');
    expect(doc).toContain("default-src 'none'");
    expect(doc).not.toMatch(/script-src/);
    expect(doc).toContain('<base target="_blank">');
    expect(doc).toContain('<title>Clase &lt;1&gt;</title>');
    expect(doc).toContain('<p>Hola</p>');
  });

  it('sanitizes a stored page again before showing it', () => {
    const shown = renderHtmlPage(
      '<html><body><p>ok</p><script>alert(1)</script></body></html>',
      'x',
    );
    expect(shown).toContain('<p>ok</p>');
    expect(shown).not.toContain('alert(1)');
  });
});
