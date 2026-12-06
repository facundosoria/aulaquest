import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { GenericEmptyState } from '@2026-p4-fe/ui';

import { TPipe } from '../i18n';

/** Shows a neutral organization lookup result without revealing whether an account exists. */
@Component({
  selector: 'app-organization-context-error-page',
  standalone: true,
  imports: [GenericEmptyState, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './organization-context-error-page.component.css',
  template: `
    <main class="organization-context-error">
      <generic-empty-state [title]="titleKey | t" [description]="descriptionKey | t" />
    </main>
  `,
})
export class OrganizationContextErrorPageComponent {
  private readonly route = inject(ActivatedRoute);
  readonly titleKey = this.route.snapshot.data['titleKey'] as string;
  readonly descriptionKey = this.route.snapshot.data['descriptionKey'] as string;
}
