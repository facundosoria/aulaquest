import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

import { I18nPort } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { TeacherDirectFacade, TeacherStudent } from '../../data-access/teacher-direct.facade';
import {
  TeacherCohortOption,
  TeacherStudentPickerComponent,
} from '../../ui/teacher-student-picker/teacher-student-picker.component';

/**
 * Teacher panel to reach students of current and past courses (HU3/4 T07).
 * Picking a student opens (get-or-create) the direct student-teacher chat and
 * navigates to it.
 */
@Component({
  selector: 'app-teacher-direct-page',
  standalone: true,
  imports: [TeacherStudentPickerComponent],
  template: `
    <app-teacher-student-picker
      [cohorts]="cohortOptions()"
      [selectedCohortId]="selectedCohort()"
      [students]="facade.studentOptions()"
      [search]="facade.search()"
      [isLoading]="isLoading()"
      [loadError]="loadError()"
      (cohortSelected)="selectCohort($event)"
      (searchChanged)="facade.search.set($event)"
      (openChat)="openChat($event)"
    />
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherDirectPageComponent {
  readonly facade = inject(TeacherDirectFacade);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);

  readonly selectedCohort = signal<string | null>(null);

  readonly cohortOptions = computed<TeacherCohortOption[]>(() =>
    (this.facade.cohorts.value()?.content ?? []).map(cohort => ({
      id: cohort.id,
      name: cohort.courseBaseName,
      status: cohort.status,
    })),
  );

  readonly isLoading = computed(() => this.facade.students.isLoading());

  readonly loadError = computed<string | null>(() =>
    this.facade.students.error() ? this.i18n.t('chat.teacherDirect.loadError') : null,
  );

  selectCohort(cohortId: string): void {
    this.selectedCohort.set(cohortId);
    this.facade.selectCohort(cohortId);
  }

  openChat(student: TeacherStudent): void {
    const cohortId = this.selectedCohort();
    if (!cohortId) {
      return;
    }
    this.facade.openDirectConversation(cohortId, student.userId).subscribe({
      next: conversation => void this.router.navigate(['/chat/direct', conversation.id]),
      error: () => this.toast.error(this.i18n.t('chat.teacherDirect.openError')),
    });
  }
}
