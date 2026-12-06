import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericCard, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import type { WellbeingFeedbackView } from '../../data-access/wellbeing.view';

/** Praise or suggestion card of the wellbeing screen. */
@Component({
  selector: 'app-wellbeing-feedback-card',
  standalone: true,
  imports: [GenericCard, GenericIcon, TPipe],
  template: `
    <generic-card padding="none">
      <article class="feedback" [attr.data-tone]="tone()">
        <header class="feedback__head">
          <span class="feedback__icon" aria-hidden="true">
            <generic-icon [name]="tone() === 'good' ? 'star' : 'bot'" [size]="18" />
          </span>
          <h2 class="eyebrow">{{ titleKey() | t }}</h2>
        </header>

        @if (items().length === 0) {
          <p class="feedback__empty">{{ emptyKey() | t }}</p>
        } @else {
          <ul class="feedback__list">
            @for (item of items(); track $index) {
              <li class="feedback__item">
                @if (item.title) {
                  <h3 class="feedback__title">{{ item.title }}</h3>
                }
                <p class="feedback__text">{{ item.text }}</p>

                @if (item.comparison; as comparison) {
                  <span class="feedback__comparison">
                    {{ comparison.key | t: comparison.params }}
                  </span>
                }
              </li>
            }
          </ul>
        }
      </article>
    </generic-card>
  `,
  styles: `
    :host {
      display: block;
      height: 100%;
    }

    generic-card {
      display: grid;
      grid-template: 1fr / 1fr;
      height: 100%;
    }

    .feedback {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
      height: 100%;
      padding: 1.35rem;
      border-radius: var(--radius-card, 1rem);
      background: color-mix(in srgb, var(--tpi-success) 9%, var(--tpi-surface));
    }

    .feedback[data-tone='improve'] {
      background: color-mix(in srgb, #e0b15a 18%, var(--tpi-surface));
      border: 1px solid color-mix(in srgb, #e0b15a 55%, transparent);
    }

    .feedback__head {
      display: flex;
      align-items: center;
      gap: 0.6rem;
    }

    .feedback__icon {
      display: grid;
      place-items: center;
      width: 2.15rem;
      height: 2.15rem;
      border-radius: 0.7rem;
      color: var(--tpi-success);
      background: color-mix(in srgb, var(--tpi-success) 16%, transparent);
    }

    .feedback[data-tone='improve'] .feedback__icon {
      color: #c4922a;
      background: color-mix(in srgb, #e0b15a 28%, transparent);
    }

    .eyebrow {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: 0.68rem;
      font-weight: 700;
      letter-spacing: 0.12em;
      text-transform: uppercase;
    }

    .feedback__list {
      display: grid;
      gap: 0.85rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .feedback__item {
      display: grid;
      gap: 0.45rem;
      min-width: 0;
    }

    .feedback__title {
      margin: 0;
      color: var(--tpi-text);
      font-size: clamp(1.05rem, 2vw, 1.35rem);
      font-weight: 700;
      line-height: 1.25;
    }

    .feedback__text {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: 0.9rem;
      line-height: 1.5;
      white-space: pre-line;
    }

    .feedback__comparison {
      color: var(--tpi-success);
      font-size: 0.9rem;
      font-weight: 700;
    }

    .feedback[data-tone='improve'] .feedback__comparison {
      color: #c4922a;
    }

    .feedback__empty {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: 0.9rem;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WellbeingFeedbackCardComponent {
  readonly titleKey = input.required<string>();
  readonly emptyKey = input.required<string>();
  readonly tone = input.required<'good' | 'improve'>();
  readonly items = input.required<readonly WellbeingFeedbackView[]>();
}
