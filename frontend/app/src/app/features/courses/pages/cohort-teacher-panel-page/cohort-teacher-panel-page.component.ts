import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { map } from 'rxjs';

import { TeacherPanelPageComponent } from '../../../admin/slices/16-teacher-panel/pages/teacher-panel-page/teacher-panel-page.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { COHORT_ID_PARAM } from '../../data-access/cohort-membership.guard';

/**
 * The teacher panel as a tab of the course of a professor (`courses/:cohortId/teacher-panel`). It
 * is the panel of the Backoffice with the course fixed to the one of the tab: who may open it is
 * decided by the route (a teaching membership of the cohort and `viewCourseTeacherPanel`), and the
 * Backoffice still checks the T02 teaching membership on every read, answering 403 to anyone else.
 * The panel is drawn only once the cohort of the layout is the one of the URL, so it never reads the
 * course left behind.
 */
@Component({
  selector: 'app-cohort-teacher-panel-page',
  imports: [TeacherPanelPageComponent],
  template: `
    @if (cohortId(); as id) {
      <app-teacher-panel-page [courseId]="id" [inCourse]="true" [risk]="risk()" />
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortTeacherPanelPageComponent {
  /**
   * Risk level the panel opens filtered by (`?risk=RED`). The router binds the query to this
   * routed component, not to the panel inside it, so it is handed on.
   */
  readonly risk = input<string | undefined>(undefined);

  private readonly route = inject(ActivatedRoute);
  private readonly facade = inject(CohortContextFacade);

  private readonly routeCohortId = toSignal(
    (this.route.parent ?? this.route).paramMap.pipe(map(params => params.get(COHORT_ID_PARAM))),
    { initialValue: null },
  );

  /** The cohort of the tab, once the layout loaded that same cohort. */
  protected readonly cohortId = computed<string | undefined>(() => {
    const id = this.routeCohortId();
    return id && this.facade.cohort()?.id === id ? id : undefined;
  });
}
