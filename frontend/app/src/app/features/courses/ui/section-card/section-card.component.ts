import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericBadge, GenericButton, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { RichContentComponent } from '../rich-content/rich-content.component';

import {
  SectionResponse,
  VisibilityConfig,
  visibilityConfig,
} from '../../data-access/section.models';

interface VisibilityAction {
  /** i18n key of the action label. */
  label: string;
  icon: 'lock' | 'check';
  /** i18n key of the screen-reader label; takes the section `title` param. */
  ariaLabel: string;
}

/**
 * Presentational card representing a single cohort section in the list.
 * Accessible via Tab navigation and screen readers; the visibility state is
 * conveyed by icon + text + aria-label (never by color alone).
 */
@Component({
  selector: 'app-section-card',
  standalone: true,
  imports: [GenericBadge, GenericButton, GenericIcon, RichContentComponent, TPipe],
  template: `
    <article
      class="section-card"
      tabindex="0"
      role="article"
      [attr.aria-labelledby]="'section-title-' + section().id"
      (keydown.enter)="$event.target === $event.currentTarget && onViewSection()"
    >
      <header class="card-header">
        <div class="header-main">
          <span class="order-index" aria-hidden="true">#{{ section().orderIndex + 1 }}</span>
          <h2 class="section-title" [id]="'section-title-' + section().id">
            {{ section().title }}
          </h2>
        </div>

        <generic-badge
          [tone]="visibility().tone"
          appearance="solid"
          size="sm"
          [attr.aria-label]="visibility().ariaLabel | t"
        >
          <span class="badge-content">
            <generic-icon [name]="visibility().icon" [size]="14" />
            <span class="badge-text">{{ visibility().label | t }}</span>
          </span>
        </generic-badge>
      </header>

      <div class="card-body">
        @if (section().description) {
          <app-rich-content class="section-description" [html]="section().description" />
        } @else {
          <p class="section-description empty">{{ 'courses.sectionCard.noDescription' | t }}</p>
        }

        <div class="section-meta">
          <span
            class="meta-chip"
            [attr.aria-label]="
              'courses.sectionListCard.orderAria' | t: { order: section().orderIndex + 1 }
            "
          >
            <generic-icon name="scroll" [size]="14" />
            {{ 'courses.sectionListCard.order' | t: { order: section().orderIndex + 1 } }}
          </span>
          <span
            class="meta-chip"
            [attr.aria-label]="
              'courses.sectionListCard.activitiesAria' | t: { count: section().activeActivityCount }
            "
          >
            <generic-icon name="quiz" [size]="14" />
            {{ 'courses.sectionListCard.activities' | t: { count: section().activeActivityCount } }}
          </span>
        </div>
      </div>

      <footer class="card-footer">
        <generic-button
          variant="ghost"
          size="sm"
          [attr.aria-label]="'courses.sectionListCard.viewAria' | t: { title: section().title }"
          (click)="onViewSection()"
        >
          {{ 'courses.sectionListCard.view' | t }}
        </generic-button>
        @if (canWrite()) {
          <generic-button
            variant="ghost"
            size="sm"
            [disabled]="busy()"
            [attr.aria-label]="visibilityAction().ariaLabel | t: { title: section().title }"
            (click)="onToggleVisibility()"
          >
            {{ visibilityAction().label | t }}
          </generic-button>
          <generic-button
            variant="primary"
            size="sm"
            [disabled]="busy()"
            [attr.aria-label]="'courses.sectionListCard.editAria' | t: { title: section().title }"
            (click)="onEditSection()"
          >
            {{ 'courses.sectionListCard.edit' | t }}
          </generic-button>
          <generic-button
            variant="danger"
            size="sm"
            [disabled]="busy()"
            [attr.aria-label]="'courses.sectionListCard.deleteAria' | t: { title: section().title }"
            (click)="onDeleteSection()"
          >
            {{ 'courses.sectionCard.menu.delete' | t }}
          </generic-button>
        }
      </footer>
    </article>
  `,
  styles: `
    :host {
      display: block;
      height: 100%;
    }

    .section-card {
      display: flex;
      flex-direction: column;
      justify-content: space-between;
      gap: 0.75rem;
      height: 100%;
      padding: 1.25rem;
      background: var(--tpi-surface);
      border: 1px solid var(--tpi-border);
      border-radius: 12px;
    }

    .section-card:hover {
      transform: translateY(-2px);
      border-color: var(--tpi-primary);
    }

    .section-card:focus-visible {
      outline: 2px solid var(--tpi-primary);
      outline-offset: 2px;
    }

    .card-header {
      display: flex;
      align-items: flex-start;
      justify-content: space-between;
      gap: 0.5rem;
      padding-bottom: 0.75rem;
      border-bottom: 1px solid var(--tpi-border);
    }

    .header-main {
      display: flex;
      align-items: baseline;
      gap: 0.5rem;
      min-width: 0;
    }

    .order-index {
      font-family: var(--tpi-font-family);
      font-size: 0.875rem;
      color: var(--tpi-text-secondary);
      font-weight: 700;
    }

    .section-title {
      margin: 0;
      font-size: clamp(1.35rem, 1.2rem + 0.45vw, 1.6rem);
      font-weight: 700;
      overflow-wrap: anywhere;
    }

    .badge-content {
      display: inline-flex;
      align-items: center;
      gap: 0.35rem;
    }

    .card-body {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
      flex-grow: 1;
    }

    .section-description {
      margin: 0;
      font-size: 0.9rem;
      color: var(--tpi-text);
    }

    .section-description.empty {
      color: var(--tpi-text-secondary);
      font-style: italic;
    }

    .section-meta {
      display: flex;
      flex-wrap: wrap;
      gap: 0.5rem;
    }

    .meta-chip {
      display: inline-flex;
      align-items: center;
      gap: 0.35rem;
      padding: 0.35rem 0.65rem;
      background: color-mix(in srgb, var(--tpi-text) 6%, var(--tpi-surface));
      border: 1px solid var(--tpi-border);
      border-radius: 8px;
      font-size: 0.8125rem;
      color: var(--tpi-text-secondary);
    }

    .card-footer {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 0.5rem;
      padding-top: 0.75rem;
      border-top: 1px solid var(--tpi-border);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionCardComponent {
  readonly section = input.required<SectionResponse>();
  /** Whether write actions (edit, show/hide, baja) are available for the current role. */
  readonly canWrite = input<boolean>(false);
  /** Disables the write actions while a mutation for this section is in flight. */
  readonly busy = input<boolean>(false);

  readonly viewSection = output<SectionResponse>();
  readonly editSection = output<SectionResponse>();
  readonly toggleVisibility = output<SectionResponse>();
  readonly deleteSection = output<SectionResponse>();

  readonly visibility = computed<VisibilityConfig>(() =>
    visibilityConfig(this.section().isVisible),
  );

  /** Descriptor for the show/hide action, based on the current visibility. */
  readonly visibilityAction = computed<VisibilityAction>(() => {
    return this.section().isVisible
      ? {
          label: 'courses.sectionCard.menu.hide',
          icon: 'lock',
          ariaLabel: 'courses.sectionListCard.hideAria',
        }
      : {
          label: 'courses.sectionCard.menu.show',
          icon: 'check',
          ariaLabel: 'courses.sectionListCard.showAria',
        };
  });

  onViewSection(): void {
    this.viewSection.emit(this.section());
  }

  onEditSection(): void {
    this.editSection.emit(this.section());
  }

  onToggleVisibility(): void {
    this.toggleVisibility.emit(this.section());
  }

  onDeleteSection(): void {
    this.deleteSection.emit(this.section());
  }
}
