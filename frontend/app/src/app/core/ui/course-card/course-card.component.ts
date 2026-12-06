import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton, GenericCard, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../i18n';

/** What the student has in one course, from the accounting. */
export interface CourseStats {
  /** `null` while Roadmap has not answered. */
  readonly xp: number | null;
  readonly coins: number;
  readonly lives: number;
  readonly maxLives: number;
  /** Lives held by open attempts: shown as locked, never only by colour. */
  readonly reservedLives?: number;
}

/**
 * What the card shows: the course name and, when the accounting has them, the student's
 * stats. Missing stats show as grey dashes, so the card keeps its shape.
 */
export interface CourseCardData {
  readonly id: string;
  readonly name: string;
  readonly stats?: CourseStats | null;
}

/**
 * Course card of the student: name, the student's lives / coins / XP and the way in. Presentational: it emits the
 * picked course id and leaves navigation to the container.
 */
@Component({
  selector: 'app-course-card',
  imports: [DecimalPipe, GenericButton, GenericCard, GenericIcon, TPipe],
  template: `
    <!-- eslint-disable @angular-eslint/template/click-events-have-key-events, @angular-eslint/template/interactive-supports-focus -->
    <generic-card padding="none">
      <article class="card" (click)="onCardClick($event)">
        <header class="banner">
          <h3 class="name" [title]="course().name">{{ course().name }}</h3>
        </header>

        <div class="body">
          <dl class="stats" [class.unknown]="!course().stats">
            <div class="stat lives">
              <dt class="sr-only">{{ 'courses.courseCard.lives' | t }}</dt>
              <dd>
                <svg viewBox="0 0 24 24" aria-hidden="true">
                  <path
                    d="M12 21s-7.5-4.6-9.5-9.2C1.1 8.4 3 5 6.4 5c2 0 3.6 1.1 4.6 2.7h2C14 6.1 15.6 5 17.6 5 21 5 22.9 8.4 21.5 11.8 19.5 16.4 12 21 12 21Z"
                  />
                </svg>
                @if (course().stats; as stats) {
                  {{
                    'courses.courseCard.livesValue' | t: { lives: stats.lives, max: stats.maxLives }
                  }}
                } @else {
                  {{ 'courses.courseCard.livesUnknown' | t }}
                }
              </dd>
            </div>
            <div class="stat coins">
              <dt class="sr-only">{{ 'courses.courseCard.coins' | t }}</dt>
              <dd>
                @if (course().stats; as stats) {
                  <b class="num">{{ stats.coins | number: '1.0-0' }}</b>
                  {{
                    (stats.coins === 1
                      ? 'courses.courseCard.coinOne'
                      : 'courses.courseCard.coinOther'
                    ) | t
                  }}
                } @else {
                  <b class="num">—</b>
                  {{ 'courses.courseCard.coinOther' | t }}
                }
              </dd>
            </div>
            <div class="stat xp">
              <dt class="sr-only">XP</dt>
              <dd>
                @if (course().stats?.xp; as xp) {
                  <b class="num">{{ xp | number: '1.0-0' }}</b>
                } @else if (course().stats?.xp === 0) {
                  <b class="num">0</b>
                } @else {
                  <b class="num">—</b>
                }
                XP
              </dd>
            </div>
          </dl>

          <div class="actions">
            <generic-button
              class="roadmap"
              variant="gold"
              size="sm"
              type="button"
              [ariaLabel]="'courses.card.roadmapAria' | t: { name: course().name }"
              (click)="openRoadmap.emit(course().id)"
            >
              <generic-icon name="star" [size]="14" />
              {{ 'courses.card.roadmap' | t }}
            </generic-button>
            <generic-button
              class="enter"
              variant="primary"
              size="sm"
              type="button"
              [block]="true"
              [ariaLabel]="enterLabel() + ': ' + course().name"
              (click)="opened.emit(course().id)"
            >
              {{ enterLabel() }}
              <span class="enter-arrow" aria-hidden="true">›</span>
            </generic-button>
            @if (chat()) {
              <generic-button
                variant="secondary"
                size="sm"
                type="button"
                [ariaLabel]="'courses.courseCard.chatAria' | t: { name: course().name }"
                (click)="chatOpened.emit(course().id)"
              >
                {{ 'courses.courseCard.chat' | t }}
              </generic-button>
            }
          </div>
        </div>
      </article>
    </generic-card>
  `,
  styles: `
    :host {
      display: block;
    }

    .card {
      display: flex;
      flex-direction: column;
      height: 100%;
      overflow: hidden;
      cursor: pointer;
    }

    .body {
      display: flex;
      flex: 1;
      flex-direction: column;
      gap: 0.75rem;
      padding: 0.875rem 1rem;
    }

    .banner {
      display: flex;
      align-items: flex-end;
      aspect-ratio: 1 / 1;
      padding: 1rem 1.125rem;
      background:
        repeating-linear-gradient(
          135deg,
          transparent 0 1rem,
          color-mix(in srgb, white 7%, transparent) 1rem 2rem
        ),
        linear-gradient(
          135deg,
          color-mix(in srgb, var(--tpi-primary) 45%, black),
          color-mix(in srgb, var(--tpi-primary) 65%, black)
        );

      /* Fixed light text: the banner stays dark in both themes, so it keeps its contrast. */
      color: white;
    }

    .name {
      margin: 0;
      font-size: 1.5rem;
      font-weight: 800;
      line-height: 1.15;

      /* The theme paints headings with the page text colour, which is dark in light mode. */
      color: white;
      overflow-wrap: anywhere;
      display: -webkit-box;
      -webkit-line-clamp: 3;
      -webkit-box-orient: vertical;
      overflow: hidden;
    }

    .stats {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 0.375rem 0.75rem;
      margin: 0;
      padding: 0.5rem 0.75rem;
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-control, 6px);
      font-size: var(--fs-small);
    }

    .stat dd {
      display: inline-flex;
      align-items: center;
      gap: 0.375rem;
      margin: 0;
      font-variant-numeric: tabular-nums;
    }

    .lives dd {
      color: var(--tpi-danger);
      font-weight: 600;
    }

    .lives svg {
      width: 1rem;
      height: 1rem;
      fill: currentcolor;
    }

    .coins dd {
      color: var(--tpi-text-secondary);
    }

    .coins b {
      color: var(--accent-gold);
    }

    .xp dd {
      color: var(--tpi-primary);
      font-weight: 700;
    }

    /* Without accounting data the whole row goes grey, so it reads as "not loaded". */
    .unknown .stat dd,
    .unknown .coins b {
      color: var(--tpi-text-secondary);
      font-weight: 400;
    }

    .actions {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.5rem;
      margin-top: auto;
    }

    .actions > generic-button {
      min-width: 0;
    }

    .roadmap {
      flex: 0 1 auto;
    }

    .enter {
      flex: 1 1 9rem;
    }

    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      margin: -1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }

    @media (prefers-reduced-motion: no-preference) {
      generic-card {
        border-radius: var(--radius-card);
        transition:
          transform 0.18s var(--ease-out),
          box-shadow 0.18s var(--ease-out);
      }

      :host(:hover) generic-card {
        transform: translateY(-2px);
        box-shadow: var(--shadow-card);
      }

      .enter-arrow {
        display: inline-block;
        transition: transform 0.18s var(--ease-out);
      }

      :host(:hover) .enter-arrow {
        transform: translateX(3px);
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseCardComponent {
  readonly course = input.required<CourseCardData>();
  readonly enterLabel = input.required<string>();
  /** Shows the chat button; only for hosts that handle `chatOpened`. */
  readonly chat = input(false);
  readonly opened = output<string>();
  readonly chatOpened = output<string>();
  /** The student opens this course in Adventure Mode (the 3D roadmap). */
  readonly openRoadmap = output<string>();

  /** The whole card opens the course, like its "enter" button, except clicks on its own controls. */
  protected onCardClick(event: MouseEvent): void {
    const target = event.target as Element | null;
    if (target?.closest('a, button, generic-button, input, select, textarea, [role="dialog"]')) {
      return;
    }
    this.opened.emit(this.course().id);
  }
}
