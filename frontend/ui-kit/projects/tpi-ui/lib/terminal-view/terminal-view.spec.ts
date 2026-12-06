import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { parseAnsi, stripAnsi } from './ansi';
import { GenericTerminalView } from './terminal-view';

const ESC = '\u001b';

describe('parseAnsi', () => {
  it('should split lines on \\n and \\r\\n', () => {
    expect(stripAnsi('a\nb\r\nc')).toBe('a\nb\nc');
  });

  it('should apply colours and resets', () => {
    const [line] = parseAnsi(`${ESC}[31mred${ESC}[0m plain`);
    expect(line[0]).toMatchObject({ text: 'red', fg: 1 });
    expect(line[1]).toMatchObject({ text: ' plain', fg: null });
  });

  it('should support bright colours, backgrounds and attributes', () => {
    const [line] = parseAnsi(`${ESC}[1;4;92;44mx`);
    expect(line[0]).toMatchObject({
      bold: true,
      underline: true,
      fg: 2,
      fgBright: true,
      bg: 4,
      bgBright: false,
    });
  });

  it('should carry the style across lines until reset', () => {
    const lines = parseAnsi(`${ESC}[32mone\ntwo${ESC}[m\nthree`);
    expect(lines[1][0].fg).toBe(2);
    expect(lines[2][0].fg).toBeNull();
  });

  it('should drop unsupported escapes and skip extended colour arguments', () => {
    expect(stripAnsi(`${ESC}[2K${ESC}[1A${ESC}]0;title\u0007ok`)).toBe('ok');
    const [line] = parseAnsi(`${ESC}[38;5;200mx${ESC}[38;2;1;2;3my`);
    expect(line.map(s => [s.text, s.fg])).toEqual([
      ['x', null],
      ['y', null],
    ]);
  });

  it('should keep only the last overwrite of a carriage return', () => {
    expect(stripAnsi('10%\r50%\r100%')).toBe('100%');
  });
});

describe('GenericTerminalView', () => {
  const render = (text: string, inputs: Record<string, unknown> = {}) => {
    const fixture = TestBed.createComponent(GenericTerminalView);
    fixture.componentRef.setInput('text', text);
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
    return { fixture, root: fixture.nativeElement as HTMLElement };
  };

  it('should be a labelled log region and a keyboard tab stop', () => {
    const { root } = render('hi', { label: 'Build output' });
    const log = root.querySelector('[role="log"]') as HTMLElement;
    expect(log.getAttribute('aria-label')).toBe('Build output');
    expect(log.tabIndex).toBe(0);
  });

  it('should render one element per line with ANSI colour classes', () => {
    const { root } = render(`${ESC}[31mfail${ESC}[0m\nok`);
    expect(root.querySelectorAll('.tpi-term-line')).toHaveLength(2);
    expect(root.querySelector('.tpi-ansi-fg-1')?.textContent).toBe('fail');
  });

  it('should render markup in the text as text, not HTML', () => {
    const { root } = render('<img src=x onerror=alert(1)>');
    expect(root.querySelector('img')).toBeNull();
    expect(root.querySelector('.tpi-term-line')?.textContent).toContain('<img');
  });

  it('should offer a labelled copy button and allow hiding it', () => {
    const { fixture, root } = render('x');
    expect(root.querySelector('generic-copy-button button')?.getAttribute('aria-label')).toBe(
      'Copiar salida',
    );
    fixture.componentRef.setInput('showCopyButton', false);
    fixture.detectChanges();
    expect(root.querySelector('generic-copy-button')).toBeNull();
  });

  it('should show scroll-to-end only when scrolled away and scroll on click', () => {
    const { fixture, root } = render('a\nb\nc');
    const viewport = root.querySelector('.tpi-term-viewport') as HTMLElement;
    Object.defineProperty(viewport, 'scrollHeight', { value: 500, configurable: true });
    Object.defineProperty(viewport, 'clientHeight', { value: 100, configurable: true });
    expect(root.querySelector('.tpi-term-tools .tpi-btn-quiet')).toBeNull();

    viewport.scrollTop = 0;
    viewport.dispatchEvent(new Event('scroll'));
    fixture.detectChanges();
    const button = root.querySelector('.tpi-term-tools .tpi-btn-quiet') as HTMLButtonElement;
    expect(button.textContent?.trim()).toBe('Ir al final');

    button.click();
    fixture.detectChanges();
    expect(viewport.scrollTop).toBe(500);
    expect(root.querySelector('.tpi-term-tools .tpi-btn-quiet')).toBeNull();
  });

  it('should follow the output once the new lines are rendered', () => {
    const { fixture, root } = render('a');
    const viewport = root.querySelector('.tpi-term-viewport') as HTMLElement;
    Object.defineProperty(viewport, 'scrollHeight', { value: 800, configurable: true });
    Object.defineProperty(viewport, 'clientHeight', { value: 100, configurable: true });
    fixture.componentRef.setInput('text', 'x'.repeat(50));
    fixture.detectChanges();
    expect(viewport.scrollTop).toBe(800);
  });
});
