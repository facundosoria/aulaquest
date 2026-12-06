import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericInput,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { TeacherStudent } from '../../data-access/teacher-direct.facade';

/** One cohort option of the teacher, as the picker shows it. */
export interface TeacherCohortOption {
  readonly id: string;
  readonly name: string;
  readonly status: string;
}

/**
 * Presentational picker of historical students for the teacher (HU3/4 T07).
 * It owns no domain logic; the page feeds it and reacts to its outputs.
 */
@Component({
  selector: 'app-teacher-student-picker',
  standalone: true,
  imports: [GenericButton, GenericCallout, GenericEmptyState, GenericInput, GenericSpinner, TPipe],
  template: `
    <section class="picker">
      <header class="picker__header">
        <h2 class="picker__title">{{ 'chat.teacherDirect.title' | t }}</h2>
        <p class="picker__lead">{{ 'chat.teacherDirect.lead' | t }}</p>
      </header>

      @if (cohorts().length === 0) {
        <generic-empty-state
          [title]="'chat.teacherDirect.noCohortsTitle' | t"
          [description]="'chat.teacherDirect.noCohortsDescription' | t"
        />
      } @else {
        <div
          class="picker__cohorts"
          role="group"
          [attr.aria-label]="'chat.teacherDirect.cohortsLabel' | t"
        >
          @for (cohort of cohorts(); track cohort.id) {
            <generic-button
              [variant]="cohort.id === selectedCohortId() ? 'primary' : 'ghost'"
              size="sm"
              type="button"
              [attr.aria-pressed]="cohort.id === selectedCohortId()"
              (click)="cohortSelected.emit(cohort.id)"
            >
              {{ cohort.name }} · {{ statusKey(cohort.status) | t }}
            </generic-button>
          }
        </div>

        @if (selectedCohortId()) {
          <generic-input
            [label]="'chat.teacherDirect.searchLabel' | t"
            [placeholder]="'chat.teacherDirect.searchPlaceholder' | t"
            [value]="search()"
            (valueChange)="searchChanged.emit($event)"
          />

          @if (isLoading()) {
            <generic-spinner [label]="'chat.teacherDirect.loadingStudents' | t" />
          } @else if (loadError(); as message) {
            <generic-callout tone="danger" [title]="'chat.teacherDirect.errorTitle' | t">
              <p>{{ message }}</p>
            </generic-callout>
          } @else if (students().length === 0) {
            <generic-empty-state
              [title]="'chat.teacherDirect.noStudentsTitle' | t"
              [description]="'chat.teacherDirect.noStudentsDescription' | t"
            />
          } @else {
            <ul class="picker__students">
              @for (student of students(); track student.userId) {
                <li class="picker__student">
                  <span class="picker__student-name">{{ student.name }}</span>
                  <generic-button size="sm" type="button" (click)="openChat.emit(student)">
                    {{ 'chat.teacherDirect.openChat' | t }}
                  </generic-button>
                </li>
              }
            </ul>
          }
        }
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
      padding: 1.5rem;
    }

    .picker {
      display: grid;
      gap: 1rem;
      max-width: 48rem;
    }

    .picker__title,
    .picker__lead {
      margin: 0;
    }

    .picker__lead {
      color: var(--tpi-text-secondary, #4b5563);
    }

    .picker__cohorts {
      display: flex;
      flex-wrap: wrap;
      gap: 0.5rem;
    }

    .picker__students {
      display: grid;
      gap: 0.5rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .picker__student {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 0.75rem;
      padding: 0.75rem 1rem;
      border: 1px solid var(--tpi-border, #e5e7eb);
      border-radius: var(--radius-control, 0.375rem);
      background: var(--tpi-surface, #fff);
    }

    .picker__student-name {
      overflow-wrap: anywhere;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherStudentPickerComponent {
  readonly cohorts = input.required<readonly TeacherCohortOption[]>();
  readonly selectedCohortId = input<string | null>(null);
  readonly students = input.required<readonly TeacherStudent[]>();
  readonly search = input('');
  readonly isLoading = input(false);
  readonly loadError = input<string | null>(null);

  readonly cohortSelected = output<string>();
  readonly searchChanged = output<string>();
  readonly openChat = output<TeacherStudent>();

  statusKey(status: string): string {
    switch (status) {
      case 'ARCHIVED':
        return 'chat.teacherDirect.statusArchived';
      case 'DRAFT':
        return 'chat.teacherDirect.statusDraft';
      default:
        return 'chat.teacherDirect.statusActive';
    }
  }
}
