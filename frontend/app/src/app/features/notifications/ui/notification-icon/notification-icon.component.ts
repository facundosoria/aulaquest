import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericIcon } from '@2026-p4-fe/ui';

import { notificationVisual } from '../../data-access/notification-visual';

/**
 * Tinted square with the icon of a notification category, as the bell and the history show
 * it next to each notice. Decorative: the category is also written next to the notice.
 */
@Component({
  selector: 'app-notification-icon',
  imports: [GenericIcon],
  template: `
    <span class="tile" [attr.data-tone]="visual().tone" aria-hidden="true">
      <generic-icon [name]="visual().icon" [size]="size() === 'sm' ? 16 : 20" />
    </span>
  `,
  styles: `
    :host {
      display: inline-flex;
      flex: none;
    }

    .tile {
      --tile-color: var(--tpi-text-secondary);

      display: inline-grid;
      place-items: center;
      width: 2.25rem;
      height: 2.25rem;
      border: 1px solid color-mix(in srgb, var(--tile-color) 30%, transparent);
      border-radius: var(--radius-control);
      background: color-mix(in srgb, var(--tile-color) 14%, transparent);
      color: var(--tile-color);
    }

    :host([size='md']) .tile {
      width: 3rem;
      height: 3rem;
    }

    .tile[data-tone='success'] {
      --tile-color: var(--tpi-success);
    }

    .tile[data-tone='info'] {
      --tile-color: var(--tpi-primary);
    }

    .tile[data-tone='accent'] {
      --tile-color: var(--accent-secondary);
    }

    .tile[data-tone='warning'] {
      --tile-color: var(--tpi-warning);
    }

    .tile[data-tone='danger'] {
      --tile-color: var(--tpi-danger);
    }
  `,
  host: { '[attr.size]': 'size()' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotificationIconComponent {
  /** Category code of the notice; unknown codes show the bell. */
  readonly category = input<string | null | undefined>(null);
  /** Event type and parameters used to select community visuals. */
  readonly notificationType = input<string | null | undefined>(null);
  readonly params = input<Readonly<Record<string, unknown>> | null | undefined>(null);
  /** `sm` in the bell panel, `md` in the history. */
  readonly size = input<'sm' | 'md'>('sm');

  protected readonly visual = computed(() =>
    notificationVisual(this.category(), this.notificationType(), this.params()),
  );
}
