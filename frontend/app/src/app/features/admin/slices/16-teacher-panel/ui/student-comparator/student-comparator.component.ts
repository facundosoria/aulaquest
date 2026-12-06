import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
  inject,
} from '@angular/core';

import {
  GenericAvatar,
  GenericBadge,
  GenericButton,
  GenericCoinCounter,
  GenericDrawer,
  GenericIcon,
  GenericLevelBadge,
  GenericProgress,
  GenericSelect,
  GenericSelectOption,
  GenericXpBar,
} from '@2026-p4-fe/ui';

import {
  NO_LEGAJO_LABEL,
  StudentRowView,
  UNKNOWN_STUDENT_NAME,
} from '../../data-access/teacher-panel.view';
import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { TeacherPanelLivesHeartsComponent } from '../lives-hearts/lives-hearts.component';

/**
 * Cross-student comparator (HU16 / Taiga #11598):
 * Compares two students side-by-side on gamification, challenge metrics,
 * risk evolution, and action timeline.
 */
@Component({
  selector: 'app-teacher-panel-student-comparator',
  imports: [
    OverlayFocusDirective,
    GenericAvatar,
    GenericBadge,
    GenericButton,
    GenericCoinCounter,
    GenericDrawer,
    GenericIcon,
    GenericLevelBadge,
    GenericProgress,
    GenericSelect,
    GenericXpBar,
    TeacherPanelLivesHeartsComponent,
    TPipe,
  ],
  templateUrl: './student-comparator.component.html',
  styleUrl: './student-comparator.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherPanelStudentComparatorComponent {
  private readonly i18n = inject(I18nPort);

  /** Whether the comparator drawer is open. */
  readonly open = input<boolean>(false);

  /** All students in the active course. */
  readonly students = input<readonly StudentRowView[]>([]);

  /** Optional student id to initialize as the first student. */
  readonly initialStudentId = input<string | null>(null);

  /** Emitted when the drawer is closed. */
  readonly closed = output<void>();

  /** ID of the first student selected. */
  readonly selectedStudentAId = signal<string>('');

  /** ID of the second student selected. */
  readonly selectedStudentBId = signal<string>('');

  constructor() {
    effect(() => {
      const initial = this.initialStudentId();
      const list = this.students();
      if (initial && list.some(s => s.studentId === initial)) {
        this.selectedStudentAId.set(initial);
        const other = list.find(s => s.studentId !== initial);
        if (other && !this.selectedStudentBId()) {
          this.selectedStudentBId.set(other.studentId);
        }
      } else if (list.length >= 2 && !this.selectedStudentAId()) {
        this.selectedStudentAId.set(list[0].studentId);
        this.selectedStudentBId.set(list[1].studentId);
      }
    });
  }

  /**
   * Label of each student in the selects: name and legajo, or the name alone when the directory
   * keeps the legajo from the session (a PROFESSOR). Students without account data are numbered
   * in the order listed, so they can be told apart without showing their id.
   */
  private readonly labels = computed(() => {
    let unknown = 0;
    const unknownName = this.unknownName();
    return new Map(
      this.students().map(s => [
        s.studentId,
        s.name !== unknownName && s.name !== UNKNOWN_STUDENT_NAME
          ? this.hasLegajo(s)
            ? `${s.name} (${s.legajo})`
            : s.name
          : `${unknownName} (${++unknown})`,
      ]),
    );
  });

  /** Whether the directory gave the student's legajo to this session. */
  protected hasLegajo(student: StudentRowView): boolean {
    return student.legajo !== NO_LEGAJO_LABEL;
  }

  /** Name of a student without an account, in the active language. */
  private readonly unknownName = computed(() => {
    this.i18n.lang();
    return this.i18n.t('admin.teacherPanel.unknownStudent');
  });

  /** Options for student A select dropdown. */
  readonly optionsForA = computed<GenericSelectOption[]>(() =>
    this.students().map(s => ({
      value: s.studentId,
      label: this.labels().get(s.studentId) ?? this.unknownName(),
      disabled: s.studentId === this.selectedStudentBId(),
    })),
  );

  /** Options for student B select dropdown. */
  readonly optionsForB = computed<GenericSelectOption[]>(() =>
    this.students().map(s => ({
      value: s.studentId,
      label: this.labels().get(s.studentId) ?? this.unknownName(),
      disabled: s.studentId === this.selectedStudentAId(),
    })),
  );

  /** Active student A view model. */
  readonly studentA = computed(
    () => this.students().find(s => s.studentId === this.selectedStudentAId()) ?? null,
  );

  /** Active student B view model. */
  readonly studentB = computed(
    () => this.students().find(s => s.studentId === this.selectedStudentBId()) ?? null,
  );

  /** Changes the selected student A. */
  onStudentAChange(id: string): void {
    this.selectedStudentAId.set(id);
  }

  /** Changes the selected student B. */
  onStudentBChange(id: string): void {
    this.selectedStudentBId.set(id);
  }

  /** Swaps student A and B. */
  swapStudents(): void {
    const a = this.selectedStudentAId();
    const b = this.selectedStudentBId();
    this.selectedStudentAId.set(b);
    this.selectedStudentBId.set(a);
  }
}
