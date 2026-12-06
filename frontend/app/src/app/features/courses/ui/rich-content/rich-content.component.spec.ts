import { ComponentFixture, TestBed } from '@angular/core/testing';

import { cleanRichHtml } from '../../../../core/ui/html-sanitize/html-sanitize';
import { RichContentComponent } from './rich-content.component';

describe('RichContentComponent', () => {
  let fixture: ComponentFixture<RichContentComponent>;

  const render = (html: string): HTMLElement => {
    fixture.componentRef.setInput('html', html);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  beforeEach(() => {
    fixture = TestBed.createComponent(RichContentComponent);
  });

  it('renders buttons, tables and code samples as markup', () => {
    const host = render(
      '<button type="button">Ir</button><table><tr><td>A</td></tr></table><pre><code>x = 1</code></pre>',
    );

    expect(host.querySelector('button')?.textContent).toBe('Ir');
    expect(host.querySelector('table td')?.textContent).toBe('A');
    expect(host.querySelector('pre code')?.textContent).toBe('x = 1');
  });

  it('keeps style attributes and links', () => {
    const host = render('<p style="color: red"><a href="https://example.org">link</a></p>');

    expect(host.querySelector('p')?.getAttribute('style')).toContain('color');
    expect(host.querySelector('a')?.getAttribute('href')).toBe('https://example.org');
  });

  it('keeps whitelisted inline styles and discards unsafe or unapproved declarations', () => {
    const kept = cleanRichHtml('<p style="color:red">text</p>');
    expect(kept).toContain('style="color: red"');
    expect(kept).toContain('text');

    const unsafeUrl = cleanRichHtml('<p style="background:url(x)">text</p>');
    expect(unsafeUrl).not.toContain('style');
    expect(unsafeUrl).toBe('<p>text</p>');

    const unapprovedProp = cleanRichHtml('<p style="position:fixed">text</p>');
    expect(unapprovedProp).not.toContain('style');
    expect(unapprovedProp).toBe('<p>text</p>');
  });

  it('filters mixed style declarations leaving only safe whitelisted ones', () => {
    const mixed = cleanRichHtml(
      '<div style="color: red; position: fixed; background: url(evil.png); font-size: 14px; margin-top: 8px; border-radius: 4px; padding: 2px 4px; max-width: 100%">content</div>',
    );
    expect(mixed).toContain('color: red');
    expect(mixed).toContain('font-size: 14px');
    expect(mixed).toContain('margin-top: 8px');
    expect(mixed).toContain('border-radius: 4px');
    expect(mixed).toContain('padding: 2px 4px');
    expect(mixed).toContain('max-width: 100%');
    expect(mixed).not.toContain('position');
    expect(mixed).not.toContain('evil.png');
  });

  it('discards style declarations with code execution vectors or backslashes', () => {
    const badStyles = cleanRichHtml(
      '<span style="color: red; width: expression(alert(1)); @import url(styles.css); text-align: -moz-binding; letter-spacing: behavior; font-family: \\\\">test</span>',
    );
    expect(badStyles).toContain('style="color: red"');
    expect(badStyles).not.toContain('expression');
    expect(badStyles).not.toContain('@import');
    expect(badStyles).not.toContain('-moz-binding');
    expect(badStyles).not.toContain('behavior');
    expect(badStyles).not.toContain('\\');
  });

  it('blocks external image functions and border-image properties in inline styles', () => {
    const borderImageSource = cleanRichHtml(
      '<p style=\'border-image-source:image-set("http://x" 1x)\'>text</p>',
    );
    expect(borderImageSource).toBe('<p>text</p>');

    const borderImageUrl = cleanRichHtml('<p style="border-image:url(a)">text</p>');
    expect(borderImageUrl).toBe('<p>text</p>');

    const borderImageSlice = cleanRichHtml('<p style="border-image-slice:10">text</p>');
    expect(borderImageSlice).toBe('<p>text</p>');

    const bgColorImageSet = cleanRichHtml('<p style="background-color:image-set(...)">text</p>');
    expect(bgColorImageSet).toBe('<p>text</p>');

    const colorSrc = cleanRichHtml('<p style="color:src(x)">text</p>');
    expect(colorSrc).toBe('<p>text</p>');

    const safeBorder = cleanRichHtml('<p style="border:1px solid red">text</p>');
    expect(safeBorder).toContain('style="border: 1px solid red"');

    const safeBorderRadius = cleanRichHtml('<p style="border-radius:4px">text</p>');
    expect(safeBorderRadius).toContain('style="border-radius: 4px"');
  });

  it('strips scripts, inline handlers and javascript urls', () => {
    const cleaned = cleanRichHtml(
      '<script>alert(1)</script><button onclick="alert(1)">x</button><a href="javascript:alert(1)">y</a>',
    );

    expect(cleaned).not.toContain('script');
    expect(cleaned).not.toContain('onclick');
    expect(cleaned).not.toContain('javascript:');
    expect(cleaned).toContain('<button>x</button>');
  });

  it('blocks obfuscated javascript: urls with control characters and whitespace', () => {
    const cleaned = cleanRichHtml(
      '<a href="java\tscript:alert(1)">tab</a><a href="java\nscript:alert(2)">newline</a><a href="jav&#x09;ascript:alert(3)">entity</a>',
    );

    expect(cleaned).not.toContain('href');
  });

  it('blocks vbscript: and data: urls', () => {
    const cleaned = cleanRichHtml(
      '<a href="vbscript:msgbox(1)">vb</a><a href="data:text/html,<script>alert(1)</script>">data</a>',
    );

    expect(cleaned).not.toContain('vbscript:');
    expect(cleaned).not.toContain('data:text/html');
    expect(cleaned).not.toContain('href');
  });

  it('blocks xlink:href and srcdoc with code execution vectors', () => {
    const cleaned = cleanRichHtml(
      '<svg><a xlink:href="javascript:alert(1)">svg-link</a></svg><div srcdoc="<h1>hi</h1>">content</div>',
    );

    expect(cleaned).not.toContain('xlink:href');
    expect(cleaned).not.toContain('srcdoc');
  });

  it('blocks <style> and <form> tags', () => {
    const cleaned = cleanRichHtml(
      '<style>body { background: red; }</style><form action="/evil"><input name="bad"></form>',
    );

    expect(cleaned).not.toContain('<style');
    expect(cleaned).not.toContain('background: red');
    expect(cleaned).not.toContain('<form');
    expect(cleaned).not.toContain('action="/evil"');
  });

  it('blocks iframe and other embed tags', () => {
    const cleaned = cleanRichHtml(
      '<iframe src="https://evil.com"></iframe><embed src="test.swf"><object data="test.pdf"></object>',
    );

    expect(cleaned).not.toContain('<iframe');
    expect(cleaned).not.toContain('<embed');
    expect(cleaned).not.toContain('<object');
  });

  it('enforces rel="noopener noreferrer" on target="_blank" links to prevent tabnabbing', () => {
    const cleaned = cleanRichHtml(
      '<a href="https://example.org" target="_blank">external link</a>',
    );

    expect(cleaned).toContain('rel="noopener noreferrer"');
    expect(cleaned).toContain('target="_blank"');
  });

  it('allows safe data:image/ urls on img elements while blocking data: on links and other tags', () => {
    const cleaned = cleanRichHtml(
      '<img src="data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=" alt="dot"><a href="data:text/html,<script>alert(1)</script>">bad link</a>',
    );

    expect(cleaned).toContain('<img');
    expect(cleaned).toContain('src="data:image/png;base64,');
    expect(cleaned).not.toContain('href="data:text/html');
  });
});
