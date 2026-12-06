import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import qrcode from 'qrcode-generator';
import { describe, expect, it } from 'vitest';
import { GenericQrCode, GenericQrCodeCorrection, GenericQrCodeSize } from './qr-code';

const OTPAUTH =
  'otpauth://totp/UTN%20FRC%20TUP:ana%40frc.utn.edu.ar?secret=JBSWY3DPEHPK3PXP&issuer=UTN%20FRC%20TUP&algorithm=SHA1&digits=6&period=30';

/** Side, in px, each size renders at, mirroring `qr-code.css`. */
const SIZES: Record<GenericQrCodeSize, string> = {
  sm: '144px',
  md: '192px',
  lg: '256px',
  fill: '100%',
};

/** Quiet zone, in modules, around the code. */
const QUIET_ZONE = 4;

@Component({
  imports: [GenericQrCode],
  template: `<generic-qr-code [value]="value()" label="Código para tu app">
    <p class="projected">Clave en texto</p>
  </generic-qr-code>`,
})
class Host {
  readonly value = signal('');
}

@Component({
  imports: [GenericQrCode],
  template: `<generic-qr-code [value]="value()" label="Código para tu app" />`,
})
class BareHost {
  readonly value = signal('');
}

/** The cells a path of `M x y h n v1 h-n z` runs covers, as `row,col` in code coordinates. */
function darkCells(path: string): Set<string> {
  const cells = new Set<string>();
  for (const run of path.matchAll(/M(\d+) (\d+)h(\d+)v1h-\d+z/g)) {
    const [col, row, length] = [Number(run[1]), Number(run[2]), Number(run[3])];
    for (let i = 0; i < length; i++) cells.add(`${row - QUIET_ZONE},${col - QUIET_ZONE + i}`);
  }
  return cells;
}

/** The text as the characters of its UTF-8 bytes, which is what the library stores as it is. */
function utf8(text: string): string {
  return String.fromCharCode(...new TextEncoder().encode(text));
}

/** The cells the library itself marks as dark for a text, as `row,col`. */
function expectedCells(value: string, correction: GenericQrCodeCorrection): Set<string> {
  const code = qrcode(0, correction);
  code.addData(utf8(value), 'Byte');
  code.make();
  const cells = new Set<string>();
  for (let row = 0; row < code.getModuleCount(); row++) {
    for (let col = 0; col < code.getModuleCount(); col++) {
      if (code.isDark(row, col)) cells.add(`${row},${col}`);
    }
  }
  return cells;
}

describe('GenericQrCode', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericQrCode);
    fixture.componentRef.setInput('value', OTPAUTH);
    fixture.componentRef.setInput('label', 'Código para tu app de autenticación');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    return { fixture, host, svg: host.querySelector('svg') as SVGSVGElement | null };
  }

  it('should draw an image with the accessible name it was given', () => {
    const { svg } = setup();

    expect(svg).not.toBeNull();
    expect(svg?.getAttribute('role')).toBe('img');
    expect(svg?.getAttribute('aria-label')).toBe('Código para tu app de autenticación');
  });

  it('should follow the label when it changes', () => {
    const { fixture, svg } = setup();

    fixture.componentRef.setInput('label', 'Otro nombre');
    fixture.detectChanges();

    expect(svg?.getAttribute('aria-label')).toBe('Otro nombre');
  });

  it('should not be a stop for the keyboard or an assistive technology tab order', () => {
    const { host, svg } = setup();

    expect(svg?.getAttribute('focusable')).toBe('false');
    expect(host.querySelector('[tabindex]')).toBeNull();
    expect(host.querySelector('a, button, input')).toBeNull();
  });

  it('should fill exactly the modules the QR library marks as dark', () => {
    const { host } = setup();

    const path = host.querySelector('.ink')?.getAttribute('d') ?? '';

    expect(darkCells(path)).toEqual(expectedCells(OTPAUTH, 'M'));
  });

  it('should leave a quiet zone of four modules around the code', () => {
    const { host, svg } = setup();
    const side = Number(svg?.getAttribute('viewBox')?.split(' ')[2]);
    const modules = side - 2 * QUIET_ZONE;

    const cells = darkCells(host.querySelector('.ink')?.getAttribute('d') ?? '');
    const rows = [...cells].map(cell => Number(cell.split(',')[0]));
    const cols = [...cells].map(cell => Number(cell.split(',')[1]));

    // A QR code has 21 modules a side at version 1 and four more per version after that.
    expect(modules).toBeGreaterThanOrEqual(21);
    expect((modules - 21) % 4).toBe(0);
    // The dark modules reach the edge of the code, and the paper goes four modules past them.
    expect(Math.min(...rows, ...cols)).toBe(0);
    expect(Math.max(...rows, ...cols)).toBe(modules - 1);
    expect(svg?.getAttribute('viewBox')).toBe(`0 0 ${side} ${side}`);
    expect(host.querySelector('.paper')?.getAttribute('width')).toBe(String(side));
  });

  it('should be dark on a light paper whatever the theme', () => {
    const { host } = setup();

    expect(host.querySelector('.paper')).not.toBeNull();
    expect(host.querySelector('.ink')).not.toBeNull();
  });

  it.each(Object.entries(SIZES) as [GenericQrCodeSize, string][])(
    'should render the %s size at %s',
    (size, px) => {
      const { svg } = setup({ size });

      expect(svg?.classList.contains(`size-${size}`)).toBe(true);
      expect(
        getComputedStyle(svg as SVGSVGElement)
          .getPropertyValue('--size')
          .trim(),
      ).toBe(px);
    },
  );

  it('should take the whole width of its container, as a block, with the fill size', () => {
    const { host, svg } = setup({ size: 'fill' });

    expect(host.classList.contains('fill')).toBe(true);
    expect(getComputedStyle(host).display).toBe('block');
    expect(getComputedStyle(host).width).toBe('100%');
    expect(svg?.classList.contains('size-fill')).toBe(true);
    expect(svg?.getAttribute('viewBox')?.split(' ')[2]).toBe(
      svg?.getAttribute('viewBox')?.split(' ')[3],
    );
  });

  it('should stay inline, and not a block, with a fixed size', () => {
    const { host } = setup({ size: 'md' });

    expect(host.classList.contains('fill')).toBe(false);
    expect(getComputedStyle(host).display).toBe('inline-block');
  });

  it('should leave the fill size when the size changes back to a fixed one', () => {
    const { fixture, host, svg } = setup({ size: 'fill' });

    fixture.componentRef.setInput('size', 'lg');
    fixture.detectChanges();

    expect(host.classList.contains('fill')).toBe(false);
    expect(svg?.classList.contains('size-lg')).toBe(true);
    expect(svg?.classList.contains('size-fill')).toBe(false);
  });

  it('should redraw on every change of a rotating value, on the same element and with nothing left of the previous code', () => {
    const { fixture, host, svg } = setup();
    const base = 'https://aula.example.edu.ar/attendance/scan#c=4f1d2c9e&t=';

    for (const token of ['aaaa1111', 'bbbb2222', 'cccc3333', 'dddd4444', 'eeee5555']) {
      fixture.componentRef.setInput('value', base + token);
      fixture.detectChanges();

      // The same svg stays in the page: the code is redrawn in place, not removed and added again.
      expect(host.querySelector('svg')).toBe(svg);
      expect(host.querySelectorAll('svg')).toHaveLength(1);
      const drawn = darkCells(host.querySelector('.ink')?.getAttribute('d') ?? '');
      expect(drawn).toEqual(expectedCells(base + token, 'M'));
    }
  });

  it('should default to the medium size and the medium correction', () => {
    const { svg, host } = setup();

    expect(svg?.classList.contains('size-md')).toBe(true);
    expect(darkCells(host.querySelector('.ink')?.getAttribute('d') ?? '')).toEqual(
      expectedCells(OTPAUTH, 'M'),
    );
  });

  it.each<GenericQrCodeCorrection>(['L', 'M', 'Q', 'H'])(
    'should draw the same modules as the library at correction %s',
    correction => {
      const { host } = setup({ correction });

      expect(darkCells(host.querySelector('.ink')?.getAttribute('d') ?? '')).toEqual(
        expectedCells(OTPAUTH, correction),
      );
    },
  );

  it('should need a denser code for a higher correction level', () => {
    const low = setup({ correction: 'L' }).svg?.getAttribute('viewBox');
    const high = setup({ correction: 'H' }).svg?.getAttribute('viewBox');

    expect(Number(high?.split(' ')[2])).toBeGreaterThan(Number(low?.split(' ')[2]));
  });

  it('should encode accents and any other character as UTF-8, not as Latin-1', () => {
    const value = 'otpauth://totp/Ñandú%20Pérez?secret=ABCDEFGHIJKLMNOP&issuer=Cátedra ✓';
    const { host } = setup({ value });

    const drawn = darkCells(host.querySelector('.ink')?.getAttribute('d') ?? '');

    expect(drawn).toEqual(expectedCells(value, 'M'));
    // The library on its own would store one byte per character and lose what is past Latin-1.
    const latin1 = qrcode(0, 'M');
    latin1.addData(value);
    latin1.make();
    expect(drawn.size).not.toBe(
      [...Array(latin1.getModuleCount()).keys()].reduce(
        (sum, row) =>
          sum +
          [...Array(latin1.getModuleCount()).keys()].filter(col => latin1.isDark(row, col)).length,
        0,
      ),
    );
  });

  it('should draw another code when the value changes', () => {
    const { fixture, host } = setup();
    const before = host.querySelector('.ink')?.getAttribute('d');

    fixture.componentRef.setInput('value', 'https://example.com/otro');
    fixture.detectChanges();

    expect(host.querySelector('.ink')?.getAttribute('d')).not.toBe(before);
  });

  it('should show the projected content, and no image, when there is nothing to draw', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;

    expect(host.querySelector('svg')).toBeNull();
    expect(host.querySelector('.projected')?.textContent).toContain('Clave en texto');
  });

  it('should show the projected content when the value is too long for a QR code', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.value.set('a'.repeat(8000));
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;

    expect(host.querySelector('svg')).toBeNull();
    expect(host.querySelector('.projected')).not.toBeNull();
  });

  it('should say why there is no code when the value is too long and nothing is projected', () => {
    const fixture = TestBed.createComponent(BareHost);
    fixture.componentInstance.value.set('a'.repeat(8000));
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;

    expect(host.querySelector('svg')).toBeNull();
    expect(host.querySelector('.fallback-text')?.textContent).toContain('demasiado largo');
  });

  it('should stay quiet while there is nothing to draw yet and nothing is projected', () => {
    const fixture = TestBed.createComponent(BareHost);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;

    expect(host.querySelector('.fallback-text')).toBeNull();
  });

  it('should prefer the projected content over the default message', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.value.set('a'.repeat(8000));
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;

    expect(host.querySelector('.fallback-text')).toBeNull();
    expect(host.querySelector('.projected')).not.toBeNull();
  });

  it('should not show the projected content while there is a code', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.value.set(OTPAUTH);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;

    expect(host.querySelector('svg')).not.toBeNull();
    expect(host.querySelector('.projected')).toBeNull();
  });

  it('should go back to the fallback when the value is emptied', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.value.set(OTPAUTH);
    fixture.detectChanges();

    fixture.componentInstance.value.set('');
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;

    expect(host.querySelector('svg')).toBeNull();
    expect(host.querySelector('.projected')).not.toBeNull();
  });
});
