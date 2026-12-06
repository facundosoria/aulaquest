import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import { GenericNavTabItem, GenericNavTabLink, GenericNavTabs } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';

/**
 * The seven sections of a course's AI area. Rubrics and test cases live inside Calibration, so
 * they have no section of their own.
 */
export type CourseAiSection =
  'providers' | 'models' | 'notebook' | 'calibration' | 'student-keys' | 'credits' | 'consumption';

/** Translation key of a section: the hyphenated id of "student keys" is camelCase. */
function sectionKey(id: CourseAiSection): string {
  return id === 'student-keys' ? 'studentKeys' : id;
}

/** Navigates between the course AI sections with links that preserve browser history. */
@Component({
  selector: 'app-course-ai-section-nav',
  imports: [GenericNavTabs, GenericNavTabLink, RouterLink],
  template: `
    <generic-nav-tabs [items]="items()" [activeId]="active()" [navLabel]="navLabel()">
      <ng-template genericNavTabLink let-item let-active="active">
        <a
          class="tpi-tab"
          [routerLink]="link(item.id)"
          [attr.aria-current]="active ? 'page' : null"
        >
          {{ item.label }}
        </a>
      </ng-template>
    </generic-nav-tabs>
  `,
  styleUrl: './course-ai-section-nav.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseAiSectionNavComponent {
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  /** Course cohort whose AI area is shown. */
  readonly cohortId = input.required<string>();
  /** Section on display. */
  readonly active = input.required<CourseAiSection>();
  protected readonly navLabel = computed(() => this.i18n.t('courses.aiSections.label'));
  protected readonly items = computed<GenericNavTabItem[]>(() => {
    const sections: CourseAiSection[] = [
      'providers',
      'models',
      'notebook',
      'calibration',
      'student-keys',
      'credits',
      'consumption',
    ];
    return sections.map(id => ({
      id,
      label: this.i18n.t('courses.aiSections.' + sectionKey(id)),
      href: this.router.serializeUrl(this.router.createUrlTree(this.link(id))),
    }));
  });
  /** Absolute route for a section. */
  protected link(id: string): string[] {
    const base = ['/courses', this.cohortId(), 'ai-consumption'];
    return id === 'consumption' ? base : [...base, id];
  }
}
