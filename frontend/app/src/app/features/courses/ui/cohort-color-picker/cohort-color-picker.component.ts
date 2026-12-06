import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  model,
  signal,
  untracked,
} from '@angular/core';

import { GenericButton, GenericIcon, GenericTooltip } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

import {
  ACCENT_PRESETS,
  DEFAULT_ACCENT,
  Hsv,
  contrastOn,
  hexToHsv,
  hsvToHex,
  normalizeHex,
} from '../../../../core/accent/accent-color';
import { CohortColorPreviewComponent } from '../cohort-color-preview/cohort-color-preview.component';

let nextPickerId = 0;

/**
 * Advanced color picker for course cohorts.
 * Follows the design of the profile accent picker:
 * - Recommended palette swatches
 * - Live course card preview showing accent bar, background gradient and color mark
 * - Interactive 2D spectrum with hue slider, hex field, and native eyedropper
 */
@Component({
  selector: 'app-cohort-color-picker',
  standalone: true,
  imports: [GenericButton, GenericIcon, GenericTooltip, CohortColorPreviewComponent, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './cohort-color-picker.component.html',
  styleUrl: './cohort-color-picker.component.css',
})
export class CohortColorPickerComponent {
  /** Selected color as `#rrggbb`; empty string means no color. */
  readonly color = model<string>('');
  readonly disabled = input<boolean>(false);
  readonly courseName = input<string>('Programación IV');
  /** Whether to show the live card preview (true for courses, false for sections). */
  readonly showPreview = input<boolean>(true);

  protected readonly presets = ACCENT_PRESETS;
  protected readonly hsv = signal<Hsv>(hexToHsv(DEFAULT_ACCENT));
  protected readonly hexDraft = signal(DEFAULT_ACCENT.slice(1).toUpperCase());

  protected readonly current = computed(() => {
    return this.color() ? (normalizeHex(this.color()) ?? hsvToHex(this.hsv())) : '';
  });

  protected readonly activeColor = computed(() => {
    return this.current() || hsvToHex(this.hsv());
  });

  protected readonly onCurrent = computed(() => contrastOn(this.activeColor()));
  protected readonly hueDegrees = computed(() => Math.round(this.hsv().h));
  protected readonly saturationPercent = computed(() => Math.round(this.hsv().s * 100));
  protected readonly hexValid = computed(() => normalizeHex(this.hexDraft()) !== null);
  protected readonly hexErrorId = `cohort-hex-error-${nextPickerId++}`;
  protected readonly spectrumBackground = computed(() => `hsl(${this.hsv().h}, 100%, 50%)`);

  constructor() {
    effect(() => {
      const val = this.color();
      untracked(() => {
        if (val) {
          const norm = normalizeHex(val);
          if (norm) {
            this.setColor(norm, false);
          }
        }
      });
    });
  }

  protected isPreset(hex: string): boolean {
    return this.current().toLowerCase() === hex.toLowerCase();
  }

  protected pickPreset(hex: string): void {
    if (this.disabled()) return;
    this.setColor(hex, true);
  }

  protected clearColor(): void {
    if (this.disabled()) return;
    this.color.set('');
  }

  protected onHexInput(event: Event): void {
    if (this.disabled()) return;
    const raw = (event.target as HTMLInputElement).value.replace(/[^0-9a-fA-F]/g, '').slice(0, 6);
    this.hexDraft.set(raw.toUpperCase());
    const hex = normalizeHex(raw.length === 3 || raw.length === 6 ? raw : null);
    if (hex) this.setColor(hex, true, false);
  }

  protected onNativePicker(event: Event): void {
    if (this.disabled()) return;
    this.setColor((event.target as HTMLInputElement).value, true);
  }

  protected onHue(event: Event): void {
    if (this.disabled()) return;
    const h = Number((event.target as HTMLInputElement).value);
    this.updateHsv({ ...this.hsv(), h });
  }

  protected onSpectrumDown(event: PointerEvent): void {
    if (this.disabled()) return;
    const el = event.currentTarget as HTMLElement;
    el.setPointerCapture(event.pointerId);
    this.pickFromPointer(el, event);
  }

  protected onSpectrumMove(event: PointerEvent): void {
    if (this.disabled()) return;
    const el = event.currentTarget as HTMLElement;
    if (el.hasPointerCapture(event.pointerId)) this.pickFromPointer(el, event);
  }

  protected onSpectrumKey(event: KeyboardEvent): void {
    if (this.disabled()) return;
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
    this.color.set(hex);
  }

  private setColor(hex: string, emit: boolean, syncDraft = true): void {
    const value = normalizeHex(hex);
    if (!value) return;
    const parsed = hexToHsv(value);
    const keep = this.hsv();
    this.hsv.set(parsed.s === 0 ? { ...parsed, h: keep.h } : parsed);
    if (syncDraft) this.hexDraft.set(value.slice(1).toUpperCase());
    if (emit) this.color.set(value);
  }
}
