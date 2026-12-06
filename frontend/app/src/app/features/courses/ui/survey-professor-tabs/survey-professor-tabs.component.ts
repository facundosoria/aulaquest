import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';

import { GenericBadge, GenericTabs } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { AnswerSubmission, FormQuestion, ProfessorSummary } from '../../data-access/survey.models';
import { SurveyMatrixComponent } from '../survey-matrix/survey-matrix.component';

export interface ProfessorTabItem {
  id: string;
  label: string;
  count?: number;
}

/**
 * Manages per-professor evaluations with tabs and progress badges for each assigned professor.
 */
@Component({
  selector: 'app-survey-professor-tabs',
  standalone: true,
  imports: [GenericTabs, GenericBadge, SurveyMatrixComponent, TPipe],
  template: `
    <div class="professor-eval-container">
      @if (professors().length > 1) {
        <div class="tabs-wrapper">
          <generic-tabs
            [tabs]="tabItems()"
            [activeId]="activeProfessorId()"
            (tabChange)="onTabChange($event.id)"
          />
        </div>
      }

      @if (currentProfessor(); as prof) {
        <div class="active-professor-card">
          <div class="professor-info-bar">
            <div class="prof-identity">
              <span class="prof-name">
                {{ prof.institutionalEmail || ('surveys.professor.anonymous' | t) }}
              </span>
              @if (prof.role) {
                <span class="prof-role">{{ prof.role }}</span>
              }
            </div>
            <generic-badge [tone]="isCurrentProfessorComplete() ? 'success' : 'secondary'">
              {{ answeredCount() }} / {{ questions().length }}
              {{ 'surveys.professor.criteriaAnswered' | t }}
            </generic-badge>
          </div>

          <app-survey-matrix
            [questions]="questions()"
            [targetProfessorId]="prof.professorId"
            [answers]="answers()"
            (answerSelected)="answerSelected.emit($event)"
          />
        </div>
      }
    </div>
  `,
  styleUrl: './survey-professor-tabs.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SurveyProfessorTabsComponent {
  readonly professors = input<ProfessorSummary[]>([]);
  readonly questions = input<FormQuestion[]>([]);
  readonly answers = input<Record<string, AnswerSubmission>>({});

  readonly answerSelected = output<AnswerSubmission>();

  readonly internalActiveId = signal<string>('');

  readonly activeProfessorId = computed(() => {
    const internal = this.internalActiveId();
    if (internal) return internal;
    const profs = this.professors();
    return profs.length > 0 ? profs[0].professorId : '';
  });

  readonly tabItems = computed<ProfessorTabItem[]>(() => {
    const questions = this.questions();
    const answers = this.answers();
    return this.professors().map(prof => {
      let count = 0;
      for (const q of questions) {
        const key = `${q.questionId}_${prof.professorId}`;
        if (answers[key]?.selectedOption) {
          count++;
        }
      }
      const label = prof.role
        ? `${prof.role} - ${prof.institutionalEmail}`
        : prof.institutionalEmail;
      return {
        id: prof.professorId,
        label,
        count,
      };
    });
  });

  readonly currentProfessor = computed<ProfessorSummary | null>(() => {
    const id = this.activeProfessorId();
    return this.professors().find(p => p.professorId === id) ?? this.professors()[0] ?? null;
  });

  readonly answeredCount = computed<number>(() => {
    const prof = this.currentProfessor();
    if (!prof) return 0;
    const questions = this.questions();
    const answers = this.answers();
    let count = 0;
    for (const q of questions) {
      const key = `${q.questionId}_${prof.professorId}`;
      if (answers[key]?.selectedOption) {
        count++;
      }
    }
    return count;
  });

  readonly isCurrentProfessorComplete = computed<boolean>(() => {
    return this.answeredCount() === this.questions().length;
  });

  onTabChange(profId: string): void {
    this.internalActiveId.set(profId);
  }
}
