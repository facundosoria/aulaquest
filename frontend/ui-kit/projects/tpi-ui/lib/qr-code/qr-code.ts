import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import qrcode from 'qrcode-generator';

/**
 * Rendered side of the code: `sm` 144px, `md` 192px and `lg` 256px, or `fill`, which takes the whole
 * width of its container and stays square. With `fill` the container sets the size: cap it with
 * `max-width` on the component when the box is wider than the code should be.
 */
export type GenericQrCodeSize = 'sm' | 'md' | 'lg' | 'fill';

/**
 * Error correction level. Higher levels read through more damage or a logo on top, at the cost of
 * a denser code: `L` recovers about 7% of the code, `M` 15%, `Q` 25% and `H` 30%.
 */
export type GenericQrCodeCorrection = 'L' | 'M' | 'Q' | 'H';

/** The code as it is drawn: the side of its square in modules and the path that fills them. */
interface QrDrawing {
  readonly side: number;
  readonly path: string;
}

/**
 * The text as a string whose characters are the bytes of its UTF-8 encoding. The QR library turns
 * each character into one byte (`charCode & 0xff`) and does not do UTF-8 by itself, so an accent or
 * any character past Latin-1 would be read back wrong. With the bytes already in place it stores
 * them as they are, and a scanner reads the text as UTF-8.
 */
function utf8Bytes(text: string): string {
  let bytes = '';
  for (const byte of new TextEncoder().encode(text)) bytes += String.fromCharCode(byte);
  return bytes;
}

/** Empty modules the QR specification asks for around the code so a camera can find its edges. */
const QUIET_ZONE = 4;

/**
 * A QR code drawn as an inline SVG, for things a person scans with a phone, such as the
 * `otpauth://` link of an authenticator app.
 *
 * It is always dark on light, whatever the theme, because that is what scanners read. When there
 * is nothing to draw (an empty value, or one too long for a QR code) the projected content is shown
 * instead, so the screen can offer the same information as text.
 */
@Component({
  selector: 'generic-qr-code',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './qr-code.html',
  styleUrl: './qr-code.css',
  host: { '[class.fill]': "size() === 'fill'" },
})
export class GenericQrCode {
  /** Text to encode, for example an `otpauth://` link. */
  readonly value = input.required<string>();
  /** Accessible name of the image: say what the code is for, not that it is a QR code. */
  readonly label = input.required<string>();
  /** Rendered side of the code. See {@link GenericQrCodeSize}. */
  readonly size = input<GenericQrCodeSize>('md');
  /**
   * Text shown in place of the code when the value does not fit in a QR code and no fallback
   * content is projected.
   */
  readonly unavailableLabel = input('El contenido es demasiado largo para generar un código QR.');
  /** Error correction level. See {@link GenericQrCodeCorrection}. */
  readonly correction = input<GenericQrCodeCorrection>('M');

  /** What to draw, or `null` when there is nothing to draw and the fallback is shown. */
  protected readonly drawing = computed(() => this.draw(this.value(), this.correction()));

  private draw(value: string, correction: GenericQrCodeCorrection): QrDrawing | null {
    if (!value) return null;
    try {
      // Type number 0 lets the library pick the smallest version that fits the text.
      const code = qrcode(0, correction);
      code.addData(utf8Bytes(value), 'Byte');
      code.make();
      const modules = code.getModuleCount();
      let path = '';
      for (let row = 0; row < modules; row++) {
        // One rectangle per run of dark modules in a row, not one per module: the path stays short.
        let col = 0;
        while (col < modules) {
          if (!code.isDark(row, col)) {
            col++;
            continue;
          }
          const start = col;
          while (col < modules && code.isDark(row, col)) col++;
          path += `M${start + QUIET_ZONE} ${row + QUIET_ZONE}h${col - start}v1h-${col - start}z`;
        }
      }
      return { side: modules + 2 * QUIET_ZONE, path };
    } catch {
      // The text does not fit in the largest QR code.
      return null;
    }
  }
}
