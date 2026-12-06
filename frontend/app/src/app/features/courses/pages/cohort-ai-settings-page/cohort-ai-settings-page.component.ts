import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';

import { GenericButton, GenericCallout, GenericSkeleton } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import {
  LlmScope,
  MINE_SCOPE,
} from '../../../admin/slices/09-llm-providers/data-access/llm-provider.models';
import { LlmProvidersPanelComponent } from '../../../admin/slices/09-llm-providers/pages/llm-providers-panel/llm-providers-panel.component';
import { AiConsumptionService } from '../../../admin/slices/17-ai-consumption/data-access/ai-consumption.service';
import { formatUsd } from '../../../admin/slices/17-ai-consumption/data-access/decimal-usd';
import { LlmFunctionsPanelComponent } from '../../../admin/slices/10-llm-models/pages/llm-functions-panel/llm-functions-panel.component';
import { EvaluatorChangeNoticeHostComponent } from '../../../course-calibration/pages/evaluator-change-notice-host/evaluator-change-notice-host.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseAiHeaderComponent } from '../../ui/course-ai-header/course-ai-header.component';
import { CourseAiSectionNavComponent } from '../../ui/course-ai-section-nav/course-ai-section-nav.component';
import { CourseAiPanelComponent } from '../course-ai-panel/course-ai-panel.component';

/** Course models and personal providers for the teacher; administrators manage platform models. */
@Component({
  selector: 'app-cohort-ai-settings-page',
  imports: [
    CourseAiPanelComponent,
    GenericButton,
    GenericCallout,
    GenericSkeleton,
    CourseAiHeaderComponent,
    CourseAiSectionNavComponent,
    EvaluatorChangeNoticeHostComponent,
    LlmFunctionsPanelComponent,
    LlmProvidersPanelComponent,
    TPipe,
  ],
  templateUrl: './cohort-ai-settings-page.component.html',
  styleUrl: './cohort-ai-settings-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  // The course layout asks for a whole window of height under the top bar: short tabs would scroll.
  host: { 'data-fit-viewport': '' },
})
export class CohortAiSettingsPageComponent {
  private readonly facade = inject(CohortContextFacade);
  private readonly router = inject(Router);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly route = inject(ActivatedRoute);
  private readonly i18n = inject(I18nPort);
  readonly section: 'models' | 'providers' =
    this.route.snapshot.data['section'] === 'models' ? 'models' : 'providers';

  /** The keys a teacher manages here are their own, the same ones as in the account. */
  readonly mine = MINE_SCOPE;

  /**
   * What each of the teacher's keys spent this month: the cards show it, so it is only loaded
   * where the keys are. A teacher without keys gets a 404, which is not an error.
   */
  readonly myKeys =
    this.section === 'providers' ? inject(AiConsumptionService).myCredentialsResource() : null;

  /** The spending could not be read (a 404 only means there is nothing to show). */
  readonly consumptionFailed = computed(() => {
    const error = this.myKeys?.error();
    return !!error && httpStatusOf(error) !== 404;
  });

  /** The month's spending by key id, formatted, for the cards and their detail. */
  readonly spentByKey = computed<Record<string, string>>(() => {
    const funds = this.myKeys;
    if (!funds || funds.error()) {
      return {};
    }
    const locale = this.i18n.locale();
    return Object.fromEntries(
      (funds.value()?.items ?? []).map(item => [
        item.credentialId,
        formatUsd(item.periodSpentUsd ?? '0', locale),
      ]),
    );
  });

  /**
   * An ADMIN changes the platform models of the course; a teacher only reads them. Read from the
   * token roles: the user of AuthService keeps the legacy lowercase role ('admin').
   */
  readonly isAdmin = computed(() => this.tokenStore.roles().includes('ADMIN'));

  private readonly cohortId = computed(() => this.facade.cohort()?.id);

  readonly scope = computed<LlmScope | null>(() => {
    const id = this.cohortId();
    return id ? { kind: 'course', courseId: id } : null;
  });

  /** "Ir a Funciones" from the removal of a key in use: the models page of the course. */
  goToModels(): void {
    const id = this.cohortId();
    if (id) {
      void this.router.navigate(['/courses', id, 'ai-consumption', 'models']);
    }
  }

  /** The course evaluator waits for the course calibration: open that page. */
  goToCalibration(): void {
    const id = this.cohortId();
    if (id) {
      void this.router.navigate(['/courses', id, 'ai-consumption', 'calibration']);
    }
  }
}
