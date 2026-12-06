import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';

import { GenericBadge, GenericCard, GenericDisclosure } from '@2026-p4-fe/ui';

/**
 * One numbered section of the generation request (HU92): its number, its title, a badge at the
 * right that says how it stands, and a hint. It can fold, as a kit disclosure. Presentational.
 *
 * TODO(ui-kit#348): `GenericSectionCard` has no slot at the right of its header and its status is
 * always neutral. Back to it once the kit lets a section say its state in color.
 */
@Component({
  selector: 'app-generator-section',
  imports: [GenericBadge, GenericCard, GenericDisclosure, NgTemplateOutlet],
  template: `
    <!-- One projection point for both layouts: a second <ng-content> would take the content away. -->
    <ng-template #content>
      @if (hint()) {
        <p [id]="hintId()" class="hint">{{ hint() }}</p>
      }
      <ng-content />
    </ng-template>
    @if (collapsible()) {
      <!-- Folded, the body stays in the page: what was typed in it is kept. -->
      <generic-disclosure
        [order]="number()"
        [title]="heading()"
        [open]="shown()"
        (openChange)="open.set($event)"
      >
        <generic-badge disclosureBadges size="sm" appearance="soft" [tone]="tone()">
          {{ badge() }}
        </generic-badge>
        <div class="body">
          <ng-container [ngTemplateOutlet]="content" />
        </div>
      </generic-disclosure>
    } @else {
      <generic-card padding="md">
        <div class="section">
          <header class="head">
            <span class="number" [attr.data-tone]="tone()" aria-hidden="true">{{ number() }}</span>
            <h2 class="title">{{ heading() }}</h2>
            <generic-badge class="badge" size="sm" appearance="soft" [tone]="tone()">
              {{ badge() }}
            </generic-badge>
          </header>
          <ng-container [ngTemplateOutlet]="content" />
        </div>
      </generic-card>
    }
  `,
  styleUrl: './generator-section.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GeneratorSectionComponent {
  /** Its place in the form. */
  readonly number = input.required<number>();
  readonly heading = input.required<string>();
  /** How the section stands, as a short text. */
  readonly badge = input.required<string>();
  /** Green once the section is filled in. */
  readonly tone = input<'success' | 'neutral'>('neutral');
  readonly hint = input('');
  /** Id of the hint, for the group that it describes. */
  readonly hintId = input<string | null>(null);
  /** The header folds and unfolds the section. */
  readonly collapsible = input(false);
  /** Keeps it open whatever the header says, e.g. while it has an error to show. */
  readonly forceOpen = input(false);

  protected readonly open = signal(true);
  protected readonly shown = computed(() => !this.collapsible() || this.open() || this.forceOpen());
}
