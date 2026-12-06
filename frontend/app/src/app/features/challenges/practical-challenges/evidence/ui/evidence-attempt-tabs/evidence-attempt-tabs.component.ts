import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { Params, Router, RouterLink } from '@angular/router';

import { GenericNavTabItem, GenericNavTabLink, GenericNavTabs } from '@2026-p4-fe/ui';

/** One attempt of the same student in the same challenge, already in words. */
export interface EvidenceAttemptTab {
  id: string;
  label: string;
}

/**
 * Switches the evidence panel between the attempts a student made in one challenge. Each attempt is
 * its own page, so the tabs are real links that keep the course context and replace the history
 * entry: the browser back button still returns to the grades.
 */
@Component({
  selector: 'app-evidence-attempt-tabs',
  imports: [GenericNavTabs, GenericNavTabLink, RouterLink],
  template: `
    <generic-nav-tabs [items]="items()" [activeId]="activeId()" [navLabel]="navLabel()">
      <!-- The kit asks the link template for its own tab class and aria-current. -->
      <ng-template genericNavTabLink let-item let-active="active">
        <a
          class="tpi-tab"
          [routerLink]="['/challenges/practical/attempts', item.id, 'evidence']"
          [queryParams]="queryParams()"
          [replaceUrl]="true"
          [attr.aria-current]="active ? 'page' : null"
        >
          {{ item.label }}
        </a>
      </ng-template>
    </generic-nav-tabs>
  `,
  styleUrl: './evidence-attempt-tabs.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceAttemptTabsComponent {
  private readonly router = inject(Router);

  readonly attempts = input.required<EvidenceAttemptTab[]>();
  /** The attempt on display. */
  readonly activeId = input.required<string>();
  /** Accessible name of the navigation landmark. */
  readonly navLabel = input.required<string>();
  /** Course context every attempt link keeps. */
  readonly queryParams = input<Params>({});

  protected readonly items = computed<GenericNavTabItem[]>(() =>
    this.attempts().map(attempt => ({
      id: attempt.id,
      label: attempt.label,
      href: this.router.serializeUrl(
        this.router.createUrlTree(['/challenges/practical/attempts', attempt.id, 'evidence'], {
          queryParams: this.queryParams(),
        }),
      ),
    })),
  );
}
