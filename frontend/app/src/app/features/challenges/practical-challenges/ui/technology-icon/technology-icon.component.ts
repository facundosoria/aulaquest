import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/** Icon file per catalog id; H2 reuses the SQL icon. */
const ICON_FILES: Readonly<Record<string, string>> = {
  java: 'java',
  csharp: 'csharp',
  javascript: 'javascript',
  typescript: 'typescript',
  angular: 'angular',
  'sql-query': 'sql-query',
  h2: 'sql-query',
};

/** Generic code icon for catalog technologies that have no logo yet. */
const FALLBACK_FILE = 'generic';

@Component({
  selector: 'app-technology-icon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span class="icon-frame" aria-hidden="true">
      @if (isDatabaseIcon()) {
        <span class="icon database-icon"></span>
      } @else {
        <img class="icon" [src]="src()" alt="" />
      }
    </span>
  `,
  styles: `
    :host {
      display: inline-flex;
      flex: none;
      width: 32px;
      height: 32px;
    }
    .icon-frame {
      display: grid;
      place-items: center;
      width: 32px;
      height: 32px;
      background: color-mix(in srgb, var(--tpi-text) 5%, var(--tpi-surface));
      border-radius: var(--radius-sm);
    }
    .icon {
      display: block;
      width: 24px;
      height: 24px;
    }
    .database-icon {
      background: var(--tpi-primary);
      mask: url('/assets/icons/tech/sql-query.svg') center / contain no-repeat;
    }
  `,
})
export class TechnologyIconComponent {
  /** Catalog id of the technology, e.g. `java`. */
  readonly technologyId = input.required<string>();

  protected readonly isDatabaseIcon = computed(() =>
    ['sql-query', 'h2'].includes(this.technologyId()),
  );

  protected readonly src = computed(
    () => `assets/icons/tech/${ICON_FILES[this.technologyId()] ?? FALLBACK_FILE}.svg`,
  );
}
