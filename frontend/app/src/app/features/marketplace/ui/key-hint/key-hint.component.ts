import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * Visual keyboard shortcut chip shown inside a button ("Comprar por 150 monedas [Enter]").
 *
 * Hidden from assistive technology: the button announces the shortcut through
 * `aria-keyshortcuts`, so its accessible name stays the action alone. It inherits the
 * text color of the button, so it reads on every button variant.
 *
 * TODO(ui-kit): replace with the kit keyboard hint once it ships one (the kit only
 * styles `.tpi-search-kbd` inside `generic-search-field`).
 */
@Component({
  selector: 'app-key-hint',
  standalone: true,
  host: { 'aria-hidden': 'true' },
  template: `
    <kbd>{{ key() }}</kbd>
  `,
  styles: `
    :host {
      display: inline-flex;
      flex: none;
    }

    kbd {
      padding: 2px 5px;
      font-family: var(--font-ui, inherit);
      font-size: var(--fs-micro);
      font-weight: 700;
      line-height: 1;
      letter-spacing: 0.04em;
      color: inherit;
      background: color-mix(in srgb, currentcolor 14%, transparent);
      border: 1px solid color-mix(in srgb, currentcolor 45%, transparent);
      border-radius: 3px;
      user-select: none;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class KeyHintComponent {
  /** Visible name of the key, e.g. "Enter" or "Esc". */
  readonly key = input.required<string>();
}
