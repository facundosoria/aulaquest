import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  untracked,
} from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { GenericSkeleton } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { StudentKeysPanelComponent } from '../../../../shared/student-keys/ui/student-keys-panel/student-keys-panel.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { StudentKeyPolicyFacade } from '../../data-access/student-key-policy.facade';
import {
  CourseAiSection,
  CourseAiSectionNavComponent,
} from '../../ui/course-ai-section-nav/course-ai-section-nav.component';
import { CourseAiHeaderComponent } from '../../ui/course-ai-header/course-ai-header.component';

/**
 * Course AI → Keys de alumnos: the teacher chooses which of the models the organization enabled
 * their course offers with a student's own key, and in which order. The shared panel draws it and
 * the facade translates the policy; this page only mounts both inside the course AI shell.
 */
@Component({
  selector: 'app-cohort-ai-student-keys-page',
  imports: [
    CourseAiHeaderComponent,
    CourseAiSectionNavComponent,
    ErrorStateComponent,
    GenericSkeleton,
    StudentKeysPanelComponent,
    TPipe,
  ],
  providers: [StudentKeyPolicyFacade],
  templateUrl: './cohort-ai-student-keys-page.component.html',
  styleUrl: './cohort-ai-student-keys-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'data-fit-viewport': '' },
})
export class CohortAiStudentKeysPageComponent {
  private readonly cohort = inject(CohortContextFacade);
  private readonly route = inject(ActivatedRoute);
  private readonly i18n = inject(I18nPort);
  protected readonly facade = inject(StudentKeyPolicyFacade);

  /** The route declares the section; the nav uses the same id. */
  protected readonly section = this.route.snapshot.data['section'] as CourseAiSection;
  protected readonly cohortId = computed(() => this.cohort.cohort()?.id);

  /** Text of a load failure, already translated by the error contract. */
  protected errorText(): string {
    return this.facade.error() ?? this.i18n.t('errors.unexpected');
  }

  constructor() {
    effect(() => {
      const id = this.cohortId();
      if (id) untracked(() => this.facade.load(id));
    });
  }
}
