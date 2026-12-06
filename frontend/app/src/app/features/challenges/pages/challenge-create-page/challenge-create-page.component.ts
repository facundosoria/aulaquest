import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';

import { EMPTY } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import { I18nPort } from '../../../../core/i18n';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { CourseCohortDetail } from '../../../courses/data-access/cohort-detail.models';
import { cohortDisplayName } from '../../../courses/data-access/cohort-settings.models';
import { ChallengeNodeCreatePageComponent } from '../../../roadmap/pages/challenge-node-create-page/challenge-node-create-page.component';
import {
  authoringParentCrumbs,
  readChallengeAuthoringContext,
  returnsToNode,
} from '../../utils/challenge-authoring-context.util';

/** Plain roadmap id pattern matching {@link readChallengeAuthoringContext}. */
const ROADMAP_ID_PATTERN = /^[\w-]{1,64}$/;

/**
 * Read-only challenge detail route host (`/challenges/:challengeId/view`).
 *
 * Delegates the entire visual presentation and five-step navigation directly to
 * {@link ChallengeNodeCreatePageComponent} in `readOnly` mode so detail matches the edit wizard
 * identically with zero write permissions or duplicate markup.
 */
@Component({
  selector: 'app-challenge-create-page',
  standalone: true,
  imports: [ChallengeNodeCreatePageComponent],
  templateUrl: './challenge-create-page.component.html',
  styles: ':host { display: block; }',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChallengeCreatePageComponent {
  private readonly activatedRoute = inject(ActivatedRoute, { optional: true });
  /** Query params, kept live so a reused page follows the entry context. */
  private readonly queryParamMap = toSignal(this.activatedRoute?.queryParamMap ?? EMPTY);
  private readonly i18n = inject(I18nPort);

  readonly challengeId = input<string>();
  /** Route snapshot fallback keeps the view loading even if input binding is unavailable. */
  private readonly routeChallengeId =
    this.activatedRoute?.snapshot.paramMap.get('challengeId') ?? null;
  readonly activeChallengeId = computed(
    () => this.challengeId() ?? this.routeChallengeId ?? undefined,
  );

  /** Course-section and node context carried by the entry URL. */
  readonly authoringContext = computed(() =>
    readChallengeAuthoringContext(this.queryParamMap() ?? null),
  );
  readonly roadmapId = computed(() => {
    const raw = this.queryParamMap()?.get('roadmapId')?.trim() ?? '';
    return ROADMAP_ID_PATTERN.test(raw) ? raw : undefined;
  });
  /** Opened from a roadmap node (not the course general list): name the node it goes back to. */
  readonly fromNode = computed(() => returnsToNode(this.authoringContext()));
  readonly backButtonKey = computed(() =>
    this.fromNode() && this.authoringContext().origin !== 'course'
      ? 'challengeForm.backToNode'
      : 'challengeForm.backToCourse',
  );
  readonly courseCohortId = computed(() => this.authoringContext().courseCohortId ?? '');
  readonly resolvedReturnUrl = computed(() => {
    const { returnUrl, courseCohortId } = this.authoringContext();
    return (
      returnUrl ??
      (courseCohortId ? `/courses/${encodeURIComponent(courseCohortId)}/general` : '/courses')
    );
  });

  /** Fresh read of the origin cohort for the course parent breadcrumb. */
  readonly cohortResource = inject(HttpGenericService).resource<CourseCohortDetail>(() => {
    const id = this.courseCohortId();
    if (!id) return undefined;
    return {
      url: `/course/course-cohorts/${encodeURIComponent(id)}`,
      context: skipErrorToast(),
    };
  });

  constructor() {
    inject(BreadcrumbService).bindParentCrumb(() => {
      const context = this.authoringContext();
      if (context.origin !== 'course') return null;
      const courseId = this.courseCohortId();
      if (!courseId) return null;
      const course = this.cohortResource.hasValue() ? this.cohortResource.value() : undefined;
      if (course?.id === courseId) {
        return authoringParentCrumbs(
          courseId,
          cohortDisplayName(course),
          context.returnUrl,
          this.i18n,
        );
      }
      if (this.cohortResource.error()) {
        return authoringParentCrumbs(
          courseId,
          this.i18n.t('challengeForm.courseCrumb'),
          context.returnUrl,
          this.i18n,
        );
      }
      return null;
    });
  }
}
