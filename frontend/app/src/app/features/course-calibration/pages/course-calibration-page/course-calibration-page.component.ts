import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { map } from 'rxjs';

import { GenericButtonStyle, GenericSkeleton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { CourseAiSectionNavComponent } from '../../../courses/ui/course-ai-section-nav/course-ai-section-nav.component';
import { CourseAiSettingsComponent } from '../../../courses/pages/course-ai-settings/course-ai-settings.component';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { CalibrationRunsTabComponent } from './calibration-runs-tab/calibration-runs-tab.component';
import { GoldenSetVersionsTabComponent } from './golden-set-versions-tab/golden-set-versions-tab.component';
import { RubricVersionsTabComponent } from './rubric-versions-tab/rubric-versions-tab.component';

/** The three parallel sections of the page; the active one lives in the `tab` query param. */
export type CalibrationTab = 'calibration' | 'rubric' | 'golden-set';

const TABS: readonly CalibrationTab[] = ['calibration', 'rubric', 'golden-set'];

/**
 * Curso → IA → Calibración / Course → AI → Calibration (teacher of the course). The course
 * calibrates its evaluator against a published rubric and a published Golden Set; the active
 * calibration is what lets the cohort use AI. The editors link back with `?tab=`.
 */
@Component({
  selector: 'app-course-calibration-page',
  imports: [
    CalibrationRunsTabComponent,
    GenericButtonStyle,
    GenericSkeleton,
    CourseAiSectionNavComponent,
    CourseAiSettingsComponent,
    GoldenSetVersionsTabComponent,
    RubricVersionsTabComponent,
    RouterLink,
    TPipe,
  ],
  templateUrl: './course-calibration-page.component.html',
  styleUrl: './course-calibration-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseCalibrationPageComponent {
  private readonly facade = inject(CohortContextFacade);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly permissions = inject(PermissionsService);

  readonly courseId = computed<string | null>(() => this.facade.cohort()?.id ?? null);
  /**
   * The AI governance console (alerts and the calibration state of this course) is for the same
   * roles that open it; this is the way to it from the interface, besides an alert's own link.
   */
  readonly canSeeAiGovernance = computed(() => this.permissions.can('viewIaGovernanceAlerts'));
  /** The alerts screen is admin-only: a teacher who can open the console must not be sent to it. */
  readonly canSeeAlerts = computed(() => this.permissions.can('manageAlertThresholds'));
  /** Read-only teachers and archived cohorts see everything and change nothing. */
  readonly canWrite = this.facade.canWrite;

  private readonly tabParam = toSignal(
    this.route.queryParamMap.pipe(map(params => params.get('tab'))),
    { initialValue: null },
  );

  readonly activeTab = computed<CalibrationTab>(() => {
    const tab = this.tabParam();
    return TABS.includes(tab as CalibrationTab) ? (tab as CalibrationTab) : 'calibration';
  });

  /** @param tab tab picked by the teacher (or a readiness link) */
  selectTab(tab: string): void {
    if (!TABS.includes(tab as CalibrationTab) || tab === this.activeTab()) {
      return;
    }
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { tab },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }
}
