import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import {
  GenericButton,
  GenericInput,
  GenericRadioGroup,
  GenericSegmented,
  GenericSelect,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

import { REPORT_EXPORT_FORMATS } from '../../../admin/slices/07-admin-dashboard-shell/services/report-export.models';
import { GradebookRow } from '../../../courses/data-access/cohort-grades.models';
import { CohortRole, CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import { CohortCardComponent } from '../../../courses/ui/cohort-card/cohort-card.component';
import { CohortGradesCardsComponent } from '../../../courses/ui/cohort-grades-cards/cohort-grades-cards.component';
import { InvitationCodeChipComponent } from '../../../courses/ui/invitation-code-chip/invitation-code-chip.component';
import { HelpGuide } from '../../data-access/help-guides';

/** Only presentational components: previews never mount page containers or fetch account data. */
@Component({
  selector: 'app-help-preview',
  imports: [
    GenericButton,
    GenericInput,
    GenericRadioGroup,
    GenericSegmented,
    GenericSelect,
    TPipe,
    CohortCardComponent,
    CohortGradesCardsComponent,
    InvitationCodeChipComponent,
  ],
  templateUrl: './help-preview.component.html',
  styleUrl: './help-preview.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HelpPreviewComponent {
  private readonly i18n = inject(I18nPort);
  readonly kind = input.required<HelpGuide['preview']>();
  readonly roles = computed(() =>
    ['PROFESSOR', 'GESTOR'].map(value => ({
      value,
      label: this.i18n.t(`admin.userCreate.roles.${value}`),
    })),
  );
  readonly challengeTypes = computed(() =>
    ['PRACTICAL', 'THEORETICAL'].map(value => ({
      value,
      label: this.i18n.t(
        value === 'PRACTICAL'
          ? 'challengeCreate.ui.definition.practical'
          : 'challengeCreate.ui.definition.theoretical',
      ),
    })),
  );
  readonly formats = REPORT_EXPORT_FORMATS.filter(option => option.available).map(option => ({
    value: option.format,
    label: option.label,
  }));
  readonly cohort = computed<CourseCohortItem>(() => ({
    id: 'help-example-cohort',
    courseBaseName: this.i18n.t('helpCenter.preview.courseName'),
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-11-30',
    professorRole: CohortRole.Professor,
    shortDescription: this.i18n.t('helpCenter.preview.courseDescription'),
  }));
  readonly grades = computed<GradebookRow[]>(() => [
    {
      student: {
        userId: 'help-example-student',
        fullName: this.i18n.t('helpCenter.preview.studentName'),
        studentNumber: null,
        groupIds: [],
      },
      finalScore: 80,
      status: 'APPROVED',
      cells: [],
      passedChallenges: 3,
      pendingCorrections: 0,
    },
  ]);
}
