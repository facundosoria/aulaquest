import { booleanAttribute, ChangeDetectionStrategy, Component, input } from '@angular/core';
import { GenericCard } from '../card/card';
import { GenericBadge } from '../badge/badge';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';
import { ArcadeTone, Tone, toTone } from '../types';

/**
 * Titled section surface with optional availability label and projected content. Content marked
 * `headerEnd` is placed at the right end of the header, e.g. a status badge or an action.
 */
@Component({
  selector: 'generic-section-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericCard, GenericBadge, GenericIcon],
  host: { '[class.is-fill]': 'fill()' },
  template: `<generic-card [fill]="fill()" [stack]="stack()">
    <header>
      @if (icon(); as name) {
        <generic-icon [name]="name" [size]="20" />
      }
      @switch (headingLevel()) {
        @case (2) {
          <h2>{{ title() }}</h2>
        }
        @case (4) {
          <h4>{{ title() }}</h4>
        }
        @case (5) {
          <h5>{{ title() }}</h5>
        }
        @case (6) {
          <h6>{{ title() }}</h6>
        }
        @default {
          <h3>{{ title() }}</h3>
        }
      }
      @if (status()) {
        <generic-badge [tone]="statusTone()" size="sm">{{ status() }}</generic-badge>
      }
      <div class="header-end"><ng-content select="[headerEnd]" /></div>
    </header>
    @if (description()) {
      <p>{{ description() }}</p>
    }
    <ng-content />
  </generic-card>`,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    /* Same stretch as GenericCard's fill; the inner card then grows down the column. */
    :host(.is-fill) {
      display: flex;
      flex-direction: column;
      align-self: stretch;
    }
    :host(.is-fill) > generic-card {
      flex: 1 1 auto;
    }
    header {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 8px;
    }
    .header-end {
      margin-left: auto;
      display: flex;
      align-items: center;
      gap: 8px;
    }
    .header-end:empty {
      display: none;
    }
    h2,
    h3,
    h4,
    h5,
    h6 {
      margin: 0;
      font-size: var(--fs-h3);
      overflow-wrap: anywhere;
    }
    p {
      margin: 8px 0 0;
      color: var(--text-muted);
      overflow-wrap: anywhere;
    }
  `,
})
export class GenericSectionCard {
  /** Section heading. */
  readonly title = input.required<string>();
  /** Heading level in the consumer page outline. */
  readonly headingLevel = input<2 | 3 | 4 | 5 | 6>(3);
  /** Optional decorative heading icon. */
  readonly icon = input<GenericIconName | undefined>(undefined);
  /** Optional localized availability text. */
  readonly status = input('');
  /**
   * Tone of the `status` badge. The status is always text, so the colour is never the only signal
   * (e.g. pass `success` with "Completa").
   */
  readonly statusTone = input<Tone, ArcadeTone>('neutral', { transform: toTone });
  /** Optional section description. */
  readonly description = input('');
  /** Stretches the card to the height of its grid or flex cell, e.g. panels side by side. */
  readonly fill = input(false, { transform: booleanAttribute });
  /** Lays the content out as a column, so a child (a plain empty state) can take the free height. */
  readonly stack = input(false, { transform: booleanAttribute });
}
