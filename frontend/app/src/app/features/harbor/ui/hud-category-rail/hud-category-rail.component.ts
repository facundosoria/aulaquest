import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/** One editor category tab of the avatar HUD rail. */
export interface HudRailCategory {
  readonly id: string;
  readonly labelKey: string;
  readonly hintKey: string;
}

/** Vertical category rail of the avatar editor HUD. Only presentation. */
@Component({
  selector: 'app-hud-category-rail',
  standalone: true,
  imports: [GenericButtonStyle, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <nav class="hud-rail" [class.inline]="inline()" [attr.aria-label]="ariaLabel()">
      @for (cat of categories(); track cat.id) {
        <button
          genericButton
          variant="quiet"
          type="button"
          class="hud-rail-tab"
          [class.is-active]="current() === cat.id"
          [attr.aria-pressed]="current() === cat.id"
          [title]="cat.hintKey | t"
          (click)="selected.emit(cat.id)"
        >
          <!-- Text-only category controls keep the editor compact and avoid emoji decoration. -->
          <span class="hud-tab-label">{{ cat.labelKey | t }}</span>
        </button>
      }
    </nav>
  `,
  styleUrl: './hud-category-rail.component.css',
})
export class HudCategoryRailComponent {
  readonly inline = input(false);
  /** Categories to render. */
  readonly categories = input.required<readonly HudRailCategory[]>();

  /** Id of the active category. */
  readonly current = input.required<string>();

  /** Accessible label of the navigation. */
  readonly ariaLabel = input.required<string>();

  /** Emits the picked category id. */
  readonly selected = output<string>();
}
