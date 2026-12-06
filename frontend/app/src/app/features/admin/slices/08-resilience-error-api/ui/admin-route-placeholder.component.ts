import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericEmptyState } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

/**
 * Shared placeholder screen mounted by admin stub routes whose real feature
 * slice has not been implemented yet. Each route provides its own section
 * name through `data.sectionTitle`, bound automatically by Angular's
 * `withComponentInputBinding()`.
 */
@Component({
  selector: 'app-admin-route-placeholder',
  standalone: true,
  imports: [GenericEmptyState, TPipe],
  template: `
    <section class="admin-route-placeholder">
      <generic-empty-state [title]="title()" [description]="'admin.placeholder.description' | t" />
    </section>
  `,
  styleUrl: './admin-route-placeholder.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminRoutePlaceholderComponent {
  private readonly i18n = inject(I18nPort);

  /** Name of the section the route stands for; the screen has its own default when it has none. */
  readonly sectionTitle = input<string>();

  protected readonly title = computed(() => {
    this.i18n.lang();
    return this.sectionTitle() ?? this.i18n.t('admin.placeholder.title');
  });
}
