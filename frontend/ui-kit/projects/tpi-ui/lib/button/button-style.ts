import { Directive, booleanAttribute, computed, input } from '@angular/core';
import { ArcadeSize } from '../types';
import { ButtonVariant, CurrentButtonVariant, toButtonVariant } from './button';

/**
 * Gives a native `<button>` or `<a>` the look of a {@link GenericButton}.
 *
 * Use it when the element must stay in the host's control, which is the case for
 * navigation: an `<a>` keeps working with `routerLink`, so the kit never has to
 * depend on the router. A `<button>` that navigates is not a link, and nesting a
 * `<generic-button>` inside an `<a>` is invalid, because a link may not contain
 * interactive content.
 *
 * This directive only applies styling. The element's own semantics stay with the
 * host: use the native `disabled` on a `<button>`, and on an `<a>` drop the `href`
 * (or `routerLink`) and set `aria-disabled="true"`, since `aria-disabled` alone
 * does not stop a link from being activated.
 *
 * @example
 * ```html
 * <a genericButton variant="secondary" routerLink="/my-courses">View my courses</a>
 * <button genericButton variant="danger" type="button" (click)="remove()">Delete</button>
 * ```
 */
@Directive({
  selector: 'button[genericButton], a[genericButton]',
  host: {
    '[class]': 'hostClasses()',
  },
})
export class GenericButtonStyle {
  /** Visual variant. Legacy names (`cyan`, `magenta`, `green`) are mapped. */
  readonly variant = input<CurrentButtonVariant, ButtonVariant>('primary', {
    transform: toButtonVariant,
  });
  /** Control height, matching {@link GenericButton}. */
  readonly size = input<ArcadeSize>('md');
  /** Square icon-only button; give the element an `aria-label`. */
  readonly iconOnly = input(false, { transform: booleanAttribute });
  /** Full-width button. */
  readonly block = input(false, { transform: booleanAttribute });
  /** Red text for destructive actions on the `ghost` and `quiet` variants. */
  readonly destructive = input(false, { transform: booleanAttribute });

  /**
   * Kit classes for the host element. The `link` variant uses `tpi-linkbtn`
   * instead of the `tpi-btn` family, mirroring {@link GenericButton}'s template.
   */
  readonly hostClasses = computed(() => {
    const variant = this.variant();
    if (variant === 'link') {
      return this.destructive() ? 'tpi-linkbtn tpi-danger' : 'tpi-linkbtn';
    }
    const size = this.size();
    return [
      'tpi-btn',
      `tpi-btn-${variant}`,
      size === 'sm' ? 'tpi-btn-sm' : '',
      size === 'lg' ? 'tpi-btn-lg' : '',
      this.iconOnly() ? 'tpi-btn-icon' : '',
      this.block() ? 'tpi-btn-block' : '',
      this.destructive() ? 'tpi-danger' : '',
    ]
      .filter(Boolean)
      .join(' ');
  });
}
