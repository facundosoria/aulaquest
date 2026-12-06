import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import { GenericButton, GenericColorField } from '@2026-p4-fe/ui';

import {
  ACCENT_PRESETS,
  DEFAULT_ACCENT,
  Hsv,
  contrastOn,
  hexToHsv,
  hsvToHex,
  moderateAccent,
  normalizeHex,
} from '../../../core/accent/accent-color';
import { TPipe } from '../../../core/i18n';

/**
 * Accent colour picker of the appearance tab: recommended palettes, free 2D spectrum
 * with hue slider, the kit colour field (HEX text plus system picker) and a live preview of the three
 * key zones (button, sidebar, focus badge). Presentational: the parent applies,
 * saves or resets the colour.
 */
@Component({
  selector: 'app-accent-picker',
  standalone: true,
  imports: [GenericButton, GenericColorField, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './accent-picker.component.html',
  styleUrl: './accent-picker.component.css',
})
export class AccentPickerComponent {
  /** Saved accent as `#rrggbb`; `null` is the theme default. */
  readonly value = input<string | null>(null);
  /** Active theme name (kept for the parent binding; the preview no longer tints the sidebar). */
  readonly theme = input('dark');
  /** Hides the save button when the parent takes every previewed colour as the value (create forms). */
  readonly showSave = input(true);

  /** Emitted on every change before saving, to show it live. */
  readonly previewColor = output<string>();
  readonly saveColor = output<string>();
  readonly resetColor = output<void>();

  protected readonly presets = ACCENT_PRESETS;
  protected readonly hsv = signal<Hsv>(hexToHsv(DEFAULT_ACCENT));
  protected readonly hexDraft = signal(DEFAULT_ACCENT.slice(1).toUpperCase());

  protected readonly current = computed(() => hsvToHex(this.hsv()));
  /** What is applied: the picked colour kept within the palette's range (see `moderateAccent`). */
  protected readonly shown = computed(() => moderateAccent(this.current()));
  protected readonly onCurrent = computed(() => contrastOn(this.shown()));
  protected readonly hueDegrees = computed(() => Math.round(this.hsv().h));
  protected readonly saturationPercent = computed(() => Math.round(this.hsv().s * 100));
  protected readonly hexValid = computed(() => normalizeHex(this.hexDraft()) !== null);
  protected readonly spectrumBackground = computed(() => `hsl(${this.hsv().h}, 100%, 50%)`);

  constructor() {
    // Follows the saved accent (first load, reset, or saved from another place).
    // `setColor` reads and writes `hsv`, so it runs untracked or the effect would retrigger itself.
    effect(() => {
      const saved = this.value() ?? DEFAULT_ACCENT;
      // A parent that adopts each previewed colour echoes it back; rewriting the hex draft then would
      // expand a half-typed shorthand like `abc` under the user's cursor.
      untracked(() => {
        if (normalizeHex(saved) !== this.current()) this.setColor(saved, false);
      });
    });
  }

  protected isPreset(hex: string): boolean {
    return this.current() === hex;
  }

  protected pickPreset(hex: string): void {
    this.setColor(hex, true);
  }

  /**
   * Text typed in the colour field, or the `#rrggbb` its system picker chose: keeps up to six
   * hex digits as the draft and previews it once it is a full colour.
   */
  protected onHexText(text: string): void {
    const raw = text.replace(/[^0-9a-fA-F]/g, '').slice(0, 6);
    this.hexDraft.set(raw.toUpperCase());
    const hex = normalizeHex(raw.length === 3 || raw.length === 6 ? raw : null);
    if (hex) this.setColor(hex, true, false);
  }

  protected onHue(event: Event): void {
    const h = Number((event.target as HTMLInputElement).value);
    this.updateHsv({ ...this.hsv(), h });
  }

  protected onSpectrumDown(event: PointerEvent): void {
    const el = event.currentTarget as HTMLElement;
    el.setPointerCapture(event.pointerId);
    this.pickFromPointer(el, event);
  }

  protected onSpectrumMove(event: PointerEvent): void {
    const el = event.currentTarget as HTMLElement;
    if (el.hasPointerCapture(event.pointerId)) this.pickFromPointer(el, event);
  }

  protected onSpectrumKey(event: KeyboardEvent): void {
    const step = event.shiftKey ? 0.1 : 0.02;
    const { s, v } = this.hsv();
    const next: Partial<Record<string, Hsv>> = {
      ArrowLeft: { ...this.hsv(), s: Math.max(0, s - step) },
      ArrowRight: { ...this.hsv(), s: Math.min(1, s + step) },
      ArrowUp: { ...this.hsv(), v: Math.min(1, v + step) },
      ArrowDown: { ...this.hsv(), v: Math.max(0, v - step) },
    };
    const target = next[event.key];
    if (!target) return;
    event.preventDefault();
    this.updateHsv(target);
  }

  protected save(): void {
    if (this.hexValid()) this.saveColor.emit(this.shown());
  }

  protected reset(): void {
    this.resetColor.emit();
  }

  private pickFromPointer(el: HTMLElement, event: PointerEvent): void {
    const rect = el.getBoundingClientRect();
    const s = Math.min(1, Math.max(0, (event.clientX - rect.left) / rect.width));
    const v = 1 - Math.min(1, Math.max(0, (event.clientY - rect.top) / rect.height));
    this.updateHsv({ ...this.hsv(), s, v });
  }

  private updateHsv(hsv: Hsv): void {
    this.hsv.set(hsv);
    const hex = hsvToHex(hsv);
    this.hexDraft.set(hex.slice(1).toUpperCase());
    this.previewColor.emit(moderateAccent(hex));
  }

  /** Sets the colour; a grey keeps the current hue so the slider does not jump to red. */
  private setColor(hex: string, emit: boolean, syncDraft = true): void {
    const value = normalizeHex(hex);
    if (!value) return;
    const parsed = hexToHsv(value);
    const keep = this.hsv();
    this.hsv.set(parsed.s === 0 ? { ...parsed, h: keep.h } : parsed);
    if (syncDraft) this.hexDraft.set(value.slice(1).toUpperCase());
    if (emit) this.previewColor.emit(moderateAccent(value));
  }
}
