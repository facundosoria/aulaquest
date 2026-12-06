import { ChangeDetectionStrategy, Component, inject, input, signal } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericDisclosure,
  GenericIcon,
  GenericStatusLabel,
} from '@2026-p4-fe/ui';
import type { GenericIconName } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { PracticeNodeId, StudentTourState } from '../../student-tour.state';

interface PracticeNode {
  readonly id: PracticeNodeId;
  readonly icon: GenericIconName;
}

const NODES: readonly PracticeNode[] = [
  { id: 'theory', icon: 'quiz' },
  { id: 'practical', icon: 'swords' },
];

/**
 * The practice unit of the student tour: a unit with two nodes, drawn only while the tour runs and
 * saved nowhere. It looks like a unit of the roadmap so the first challenge is entered the way
 * every challenge is: by its name in the list.
 */
@Component({
  selector: 'app-tour-practice-unit',
  imports: [GenericBadge, GenericButton, GenericDisclosure, GenericIcon, GenericStatusLabel, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="unit" [attr.aria-label]="'studentTour.practiceUnit.title' | t">
      <generic-disclosure
        flush
        [title]="'studentTour.practiceUnit.title' | t"
        [open]="open()"
        (openChange)="open.set($event)"
      >
        <generic-badge disclosureBadges tone="gold" appearance="outline" size="sm">
          {{ 'studentTour.practiceUnit.badge' | t }}
        </generic-badge>
        @if (open()) {
          <ul class="challenge-list">
            @for (node of nodes; track node.id) {
              <li [attr.data-tour-node]="node.id">
                <span class="node-icon" aria-hidden="true">
                  <generic-icon [name]="node.icon" [size]="20" />
                </span>
                <span class="node-copy">
                  <generic-button
                    class="node-title-link"
                    variant="link"
                    size="sm"
                    (click)="enter(node.id)"
                  >
                    <span class="node-name">
                      {{ 'studentTour.practiceUnit.' + node.id + '.name' | t }}
                    </span>
                  </generic-button>
                  <span class="node-details">
                    {{ 'studentTour.practiceUnit.' + node.id + '.detail' | t }}
                  </span>
                </span>
                <span class="node-side">
                  <generic-status-label
                    tone="neutral"
                    [label]="'studentTour.practiceUnit.status' | t"
                  />
                </span>
              </li>
            }
          </ul>
        }
      </generic-disclosure>
    </section>
  `,
  styles: `
    :host {
      display: block;
    }

    .challenge-list {
      display: grid;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .challenge-list li {
      display: grid;
      grid-template-columns: auto minmax(0, 1fr) auto;
      align-items: center;
      gap: var(--space-3);
      padding-block: var(--space-3);
    }

    .challenge-list li + li {
      border-block-start: var(--border-width) solid var(--border-subtle);
    }

    .node-icon {
      display: grid;
      place-items: center;
      color: var(--tpi-text-secondary);
    }

    .node-copy {
      display: grid;
      min-width: 0;
      gap: var(--space-1);
    }

    .node-title-link {
      display: inline-flex;
      max-width: 100%;
    }

    .node-name {
      overflow: hidden;
      color: var(--tpi-primary);
      font-weight: 600;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .node-details {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-micro);
    }

    .node-side {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: flex-end;
      gap: var(--space-3);
      font-size: var(--fs-small);
    }
  `,
})
export class TourPracticeUnitComponent {
  private readonly state = inject(StudentTourState);

  /** The course the student is in: the practice challenges lead back to it. */
  readonly courseId = input.required<string>();

  protected readonly nodes = NODES;
  protected readonly open = signal(true);

  protected enter(node: PracticeNodeId): void {
    this.state.enter(node, this.courseId());
  }
}
