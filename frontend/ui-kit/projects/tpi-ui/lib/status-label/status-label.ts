import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { GenericStatusIcon, GenericStatusTone } from '../status-icon/status-icon';

/** Compact status text with a redundant decorative glyph and optional explanation. */
@Component({
  selector: 'generic-status-label',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericStatusIcon],
  template: `<span class="status tone-{{ tone() }}"
      ><generic-status-icon [tone]="iconTone()" [size]="16" /><span>{{ label() }}</span></span
    >
    @if (detail()) {
      <span class="detail">{{ detail() }}</span>
    }`,
  styles: `
    :host {
      display: inline-flex;
      flex-direction: column;
      gap: 4px;
      min-width: 0;
      overflow-wrap: anywhere;
    }
    .status {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      font-weight: 600;
    }
    .tone-info {
      color: var(--accent-secondary);
    }
    .tone-neutral {
      color: var(--text-muted);
    }
    .tone-success {
      color: var(--good);
    }
    .tone-warning {
      color: var(--accent-gold);
    }
    .tone-warn {
      color: var(--warn);
    }
    .tone-warn ::ng-deep generic-status-icon {
      color: var(--warn);
    }
    .tone-danger {
      color: var(--urgent);
    }
    .detail {
      color: var(--text-muted);
      font-size: var(--fs-small);
    }
  `,
})
export class GenericStatusLabel {
  /** Visible status, always required independently of its color. */
  readonly label = input.required<string>();
  /** Semantic feedback tone and glyph. `'warn'` renders the ⚠ glyph in `--warn`. */
  readonly tone = input<GenericStatusTone | 'neutral' | 'warn'>('info');
  /** Optional explanatory line. This component is not a live region. */
  readonly detail = input('');

  protected iconTone(): GenericStatusTone | 'neutral' {
    return this.tone() === 'warn' ? 'warning' : (this.tone() as GenericStatusTone | 'neutral');
  }
}
