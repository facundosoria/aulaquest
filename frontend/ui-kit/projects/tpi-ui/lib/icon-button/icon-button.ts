import { Directive, input } from '@angular/core';

/**
 * Standalone square icon button (the mock's `.icon-btn`). Apply it to a native `<button>` or
 * `<a>` and project a line icon; always give it an `aria-label`. For buttons inside a form
 * that should not submit, add `type="button"`.
 *
 * @example
 * ```html
 * <button genericIconButton type="button" aria-label="Descargar">
 *   <svg class="tpi-icon">…</svg>
 * </button>
 * ```
 */
@Directive({
  selector: 'button[genericIconButton], a[genericIconButton]',
  host: {
    class: 'tpi-icon-btn',
    '[class.tpi-sm]': "size() === 'sm'",
  },
})
export class GenericIconButton {
  /** `md` is 36px, `sm` is 32px. */
  readonly size = input<'sm' | 'md'>('md');
}
