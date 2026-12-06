import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  input,
  model,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { GenericIcon } from '../icon/icon';
import { GenericButton } from '../button/button';
import { focusLeft } from '../forms/field-state';

/**
 * Predefined institutional or theme color preset.
 */
export interface GenericColorPreset {
  readonly id: string;
  readonly hex: string;
  readonly label: string;
  readonly gradientTo?: string;
}

/**
 * Converts a hex string (`#rgb` or `#rrggbb`) to RGB components (0-255).
 */
export function hexToRgb(hex: string): { r: number; g: number; b: number } | null {
  const cleanHex = hex.trim().replace(/^#/, '');
  if (/^[0-9a-f]{3}$/i.test(cleanHex)) {
    const r = parseInt(cleanHex[0] + cleanHex[0], 16);
    const g = parseInt(cleanHex[1] + cleanHex[1], 16);
    const b = parseInt(cleanHex[2] + cleanHex[2], 16);
    return { r, g, b };
  }
  if (/^[0-9a-f]{6}$/i.test(cleanHex)) {
    const r = parseInt(cleanHex.slice(0, 2), 16);
    const g = parseInt(cleanHex.slice(2, 4), 16);
    const b = parseInt(cleanHex.slice(4, 6), 16);
    return { r, g, b };
  }
  return null;
}

/**
 * Converts RGB components (0-255) to a `#rrggbb` hex string.
 */
export function rgbToHex(r: number, g: number, b: number): string {
  const toHex = (n: number) =>
    Math.max(0, Math.min(255, Math.round(n)))
      .toString(16)
      .padStart(2, '0');
  return `#${toHex(r)}${toHex(g)}${toHex(b)}`;
}

/**
 * Converts RGB components to HSV representation (h: 0-360, s: 0-100, v: 0-100).
 */
export function rgbToHsv(r: number, g: number, b: number): { h: number; s: number; v: number } {
  const rNorm = r / 255;
  const gNorm = g / 255;
  const bNorm = b / 255;
  const max = Math.max(rNorm, gNorm, bNorm);
  const min = Math.min(rNorm, gNorm, bNorm);
  const delta = max - min;

  let h = 0;
  const s = max === 0 ? 0 : (delta / max) * 100;
  const v = max * 100;

  if (delta !== 0) {
    if (max === rNorm) {
      h = ((gNorm - bNorm) / delta + (gNorm < bNorm ? 6 : 0)) * 60;
    } else if (max === gNorm) {
      h = ((bNorm - rNorm) / delta + 2) * 60;
    } else {
      h = ((rNorm - gNorm) / delta + 4) * 60;
    }
  }

  return { h: Math.round(h), s: Math.round(s), v: Math.round(v) };
}

/**
 * Converts HSV components to RGB components (0-255).
 */
export function hsvToRgb(h: number, s: number, v: number): { r: number; g: number; b: number } {
  const sNorm = s / 100;
  const vNorm = v / 100;
  const c = vNorm * sNorm;
  const x = c * (1 - Math.abs(((h / 60) % 2) - 1));
  const m = vNorm - c;

  let r1 = 0;
  let g1 = 0;
  let b1 = 0;

  if (h >= 0 && h < 60) {
    r1 = c;
    g1 = x;
    b1 = 0;
  } else if (h >= 60 && h < 120) {
    r1 = x;
    g1 = c;
    b1 = 0;
  } else if (h >= 120 && h < 180) {
    r1 = 0;
    g1 = c;
    b1 = x;
  } else if (h >= 180 && h < 240) {
    r1 = 0;
    g1 = x;
    b1 = c;
  } else if (h >= 240 && h < 300) {
    r1 = x;
    g1 = 0;
    b1 = c;
  } else if (h >= 300 && h <= 360) {
    r1 = c;
    g1 = 0;
    b1 = x;
  }

  return {
    r: Math.round((r1 + m) * 255),
    g: Math.round((g1 + m) * 255),
    b: Math.round((b1 + m) * 255),
  };
}

/**
 * Converts HSV values directly to `#rrggbb` hex.
 */
export function hsvToHex(h: number, s: number, v: number): string {
  const { r, g, b } = hsvToRgb(h, s, v);
  return rgbToHex(r, g, b);
}

/** Texts of the palette picker; override any of them to localize it. */
export interface GenericPalettePickerLabels {
  readonly presets: string;
  readonly spectrum: string;
  readonly hue: string;
  readonly hex: string;
  readonly clear: string;
}

const DEFAULT_PICKER_LABELS: GenericPalettePickerLabels = {
  presets: 'Preajustes de color',
  spectrum: 'Saturación y brillo',
  hue: 'Tono de color',
  hex: 'Código hexadecimal de color',
  clear: 'Limpiar color',
};

/**
 * Institutional palette and color picker component with curated swatches,
 * 2D saturation/brightness spectrum, hue slider, and two-way signal binding.
 */
@Component({
  selector: 'generic-palette-picker',
  imports: [GenericIcon, GenericButton],
  templateUrl: './palette-picker.html',
  styleUrl: './palette-picker.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericPalettePicker {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  protected readonly presetsLabelId = uniqueId('generic-palette-presets');
  protected readonly hueSliderId = uniqueId('generic-palette-hue');

  /** Two-way bound hex color value (`#rrggbb`). */
  readonly value = model.required<string>();

  /** List of curated presets/palettes. */
  readonly presets = input<readonly GenericColorPreset[]>([]);

  /** Whether to allow custom spectrum/hue picker in addition to presets. */
  readonly allowCustom = input(true, { transform: booleanAttribute });

  /** Disabled state. */
  readonly disabled = input(false, { transform: booleanAttribute });

  /** Accessible label for the picker control group. */
  readonly ariaLabel = input.required<string>();

  /** Visible and accessible texts, merged over the Spanish defaults. */
  readonly labels = input<Partial<GenericPalettePickerLabels>>({});

  /** Texts in use: the defaults with the provided overrides. */
  protected readonly text = computed<GenericPalettePickerLabels>(() => ({
    ...DEFAULT_PICKER_LABELS,
    ...this.labels(),
  }));

  /** Clear color button enabled. */
  readonly clearable = input(false, { transform: booleanAttribute });

  /** 2D spectrum canvas element reference. */
  readonly spectrumRef = viewChild<ElementRef<HTMLDivElement>>('spectrumArea');

  /** Internal HSV state. */
  readonly hue = signal<number>(0);
  readonly saturation = signal<number>(100);
  readonly valueBrightness = signal<number>(100);

  /** Pure hue CSS color for the spectrum background. */
  readonly pureHueCss = computed(() => `hsl(${this.hue()}, 100%, 50%)`);

  /** Pointer drag tracking for spectrum. */
  private isDraggingSpectrum = false;

  constructor() {
    // Keep internal HSV in sync when value() changes externally
    effect(() => {
      const val = this.value();
      if (!val) return;
      const own = untracked(() => hsvToHex(this.hue(), this.saturation(), this.valueBrightness()));
      // Our own emission: re-deriving HSV from the rounded hex would make the hue jump.
      if (val.toLowerCase() === own.toLowerCase()) return;
      const rgb = hexToRgb(val);
      if (rgb) {
        const hsv = rgbToHsv(rgb.r, rgb.g, rgb.b);
        // Preserve current hue if saturation or value is 0 (e.g. grayscale)
        if (hsv.s > 0 && hsv.v > 0) {
          this.hue.set(hsv.h);
        }
        this.saturation.set(hsv.s);
        this.valueBrightness.set(hsv.v);
      }
    });
  }

  /**
   * Checks if a preset matches the current color value.
   */
  isPresetSelected(preset: GenericColorPreset): boolean {
    const current = this.value()?.trim().toLowerCase();
    return current === preset.hex.trim().toLowerCase();
  }

  /**
   * Selects a predefined preset.
   */
  selectPreset(preset: GenericColorPreset): void {
    if (this.disabled()) return;
    this.value.set(preset.hex.toLowerCase());
  }

  /**
   * Updates saturation and value from pointer coordinates on the spectrum area.
   */
  onSpectrumPointerDown(event: PointerEvent): void {
    if (this.disabled()) return;
    this.isDraggingSpectrum = true;
    (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
    this.updateSpectrumFromEvent(event);
  }

  onSpectrumPointerMove(event: PointerEvent): void {
    if (!this.isDraggingSpectrum || this.disabled()) return;
    this.updateSpectrumFromEvent(event);
  }

  onSpectrumPointerUp(event: PointerEvent): void {
    if (!this.isDraggingSpectrum) return;
    this.isDraggingSpectrum = false;
    try {
      (event.currentTarget as HTMLElement).releasePointerCapture(event.pointerId);
    } catch {
      // Ignore if pointer capture already lost
    }
  }

  private updateSpectrumFromEvent(event: PointerEvent): void {
    const spectrumEl = this.spectrumRef()?.nativeElement;
    if (!spectrumEl) return;

    const rect = spectrumEl.getBoundingClientRect();
    const x = Math.max(0, Math.min(rect.width, event.clientX - rect.left));
    const y = Math.max(0, Math.min(rect.height, event.clientY - rect.top));

    const s = Math.round((x / rect.width) * 100);
    const v = Math.round(100 - (y / rect.height) * 100);

    this.saturation.set(s);
    this.valueBrightness.set(v);
    this.value.set(hsvToHex(this.hue(), s, v));
  }

  /**
   * Handles keyboard navigation on the 2D spectrum slider.
   */
  onSpectrumKeyDown(event: KeyboardEvent): void {
    if (this.disabled()) return;

    let s = this.saturation();
    let v = this.valueBrightness();
    let handled = false;

    switch (event.key) {
      case 'ArrowLeft':
        s = Math.max(0, s - (event.shiftKey ? 10 : 5));
        handled = true;
        break;
      case 'ArrowRight':
        s = Math.min(100, s + (event.shiftKey ? 10 : 5));
        handled = true;
        break;
      case 'ArrowDown':
        v = Math.max(0, v - (event.shiftKey ? 10 : 5));
        handled = true;
        break;
      case 'ArrowUp':
        v = Math.min(100, v + (event.shiftKey ? 10 : 5));
        handled = true;
        break;
      case 'Home':
        s = 0;
        handled = true;
        break;
      case 'End':
        s = 100;
        handled = true;
        break;
      case 'PageDown':
        v = Math.max(0, v - 20);
        handled = true;
        break;
      case 'PageUp':
        v = Math.min(100, v + 20);
        handled = true;
        break;
    }

    if (handled) {
      event.preventDefault();
      this.saturation.set(s);
      this.valueBrightness.set(v);
      this.value.set(hsvToHex(this.hue(), s, v));
    }
  }

  /**
   * Handles hue change from the hue slider.
   */
  onHueChange(event: Event): void {
    if (this.disabled()) return;
    const target = event.target as HTMLInputElement;
    const h = Math.max(0, Math.min(360, Number(target.value)));
    this.hue.set(h);
    this.value.set(hsvToHex(h, this.saturation(), this.valueBrightness()));
  }

  /**
   * Handles text input of hex code.
   */
  onHexChange(event: Event): void {
    if (this.disabled()) return;
    const target = event.target as HTMLInputElement;
    let text = target.value.trim();
    if (!text.startsWith('#')) {
      text = `#${text}`;
    }
    if (/^#[0-9a-fA-F]{6}$/.test(text)) {
      this.value.set(text.toLowerCase());
    }
  }

  /**
   * Clears the current color value if clearable.
   */
  clear(): void {
    if (this.disabled() || !this.clearable()) return;
    this.value.set('');
  }
}
