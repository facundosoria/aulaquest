import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericDrawer,
  GenericFilterChipOption,
  GenericFilterChips,
  GenericRadioGroup,
  GenericRadioOption,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { LoggerService } from '../../../../core/logger/logger.service';

import {
  AssignableProfessorRole,
  MultiInviteProfessorRequest,
  ProfessorCandidate,
} from '../../data-access/professor-assignment.models';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';

const ROLE_VALUES = ['PROFESSOR', 'PROFESSOR_READ_ONLY'] as const;
const MANAGER_ROLE = 'GESTOR' as const;

/**
 * Presentational modal to assign one or multiple users (teachers or students) as professors
 * of a course cohort, either with write or read-only privileges.
 *
 * Candidates already assigned to the cohort are listed first, shown with
 * an "Asignado" estado and cannot be selected again.
 */
@Component({
  selector: 'app-professor-assignment-modal',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericDrawer,
    GenericFilterChips,
    GenericRadioGroup,
    GenericTable,
    GenericTableCell,
    TPipe,
  ],
  template: `
    <generic-drawer
      [closeLabel]="'common.actions.close' | t"
      [open]="true"
      [title]="'courses.professorAssignment.title' | t"
      [subtitle]="'courses.professorAssignment.subtitle' | t"
      size="lg"
      [dismissable]="!submitting()"
      (closed)="cancelled.emit()"
    >
      <form class="form" (submit)="submit($event)" novalidate>
        @if (loadError()) {
          <generic-callout tone="danger" [title]="'courses.professorAssignment.loadErrorTitle' | t">
            <p>{{ loadError() }}</p>
          </generic-callout>
        }
        <!-- The role filter sits over the table (page bar), not as a column filter of the table. -->
        @if (candidateRoleOptions().length > 1) {
          <generic-filter-chips
            [label]="'courses.professorAssignment.columns.rol' | t"
            [multiple]="true"
            [options]="candidateRoleOptions()"
            [value]="roleFilter()"
            (valueChange)="roleFilter.set($event)"
          />
        }
        <generic-table
          [caption]="'courses.professorAssignment.title' | t"
          [columns]="candidateColumns()"
          [rows]="candidateRows()"
          [searchable]="true"
          [searchPlaceholder]="'courses.professorAssignment.searchPlaceholder' | t"
          [pageSize]="10"
          [emptyMessage]="'courses.professorAssignment.empty' | t"
          (rowClick)="onCandidateRowClick($event)"
        >
          <ng-template genericTableCell="select" let-row>
            <generic-checkbox
              [checked]="selectedUserIds().has(row['id'])"
              [disabled]="isAssigned(row['id'])"
              (click)="$event.stopPropagation()"
              (checkedChange)="toggleCandidate(row['id'])"
            />
          </ng-template>

          <ng-template genericTableCell="estado" let-row>
            @if (isAssigned(row['id'])) {
              <generic-badge tone="neutral" size="sm">
                {{ 'courses.professorAssignment.assigned' | t }}
              </generic-badge>
            } @else if (selectedUserIds().has(row['id'])) {
              <generic-badge tone="success" size="sm">
                {{ 'courses.professorAssignment.selectedState' | t }}
              </generic-badge>
            } @else {
              <generic-badge tone="primary" size="sm">
                {{ 'courses.professorAssignment.available' | t }}
              </generic-badge>
            }
          </ng-template>
        </generic-table>

        @if (assignedNotice()) {
          <p role="status" class="selected error">{{ assignedNotice() }}</p>
        } @else if (selectedCount() === 1) {
          <p class="selected">
            {{ 'courses.professorAssignment.selectedUser' | t: { name: selectedUserName() } }}
          </p>
        } @else if (selectedCount() > 1) {
          <p class="selected">
            {{ 'courses.professorAssignment.selectedUsersCount' | t: { count: selectedCount() } }}
            ({{ selectedNamesSummary() }})
          </p>
        } @else if (selectionError()) {
          <p role="alert" class="selected error">{{ selectionError() }}</p>
        }

        <generic-radio-group
          name="professor-rol"
          [label]="'courses.professorAssignment.role' | t"
          [options]="roleOptions()"
          [value]="selectedRol()"
          (valueChange)="onRolChange($event)"
        />

        <!-- Next to the buttons: the list above scrolls, and a failed assignment must stay in view. -->
        @if (requestError()) {
          <generic-callout
            #requestErrorCallout
            tone="danger"
            [title]="'courses.professorAssignment.errorTitle' | t"
          >
            <p>{{ requestError() }}</p>
          </generic-callout>
        }

        <div class="actions">
          <generic-button
            type="button"
            variant="ghost"
            [disabled]="submitting()"
            (click)="cancelled.emit()"
          >
            {{ 'courses.common.cancel' | t }}
          </generic-button>
          <generic-button type="submit" variant="primary" [disabled]="submitting()">
            {{
              (submitting()
                ? 'courses.professorAssignment.assigning'
                : 'courses.professorAssignment.title'
              ) | t
            }}
          </generic-button>
        </div>
      </form>
    </generic-drawer>
  `,
  styles: `
    .form {
      display: grid;
      gap: 1rem;
    }

    .form p {
      margin: 0;
    }

    .selected {
      font-size: 0.9rem;
      color: var(--text-muted);
    }

    .selected.error {
      font-size: 0.9rem;
      color: var(--accent-danger);
    }

    .actions {
      display: flex;
      justify-content: flex-end;
      gap: 0.75rem;
      padding-top: 0.5rem;
    }

    @media (max-width: 32rem) {
      .actions {
        flex-direction: column-reverse;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProfessorAssignmentModalComponent {
  private readonly logger = inject(LoggerService);
  private readonly i18n = inject(I18nPort);

  readonly candidates = input.required<ProfessorCandidate[]>();
  readonly submitting = input(false);
  readonly requestError = input('');
  private readonly requestErrorCallout = viewChild('requestErrorCallout', { read: ElementRef });
  /** Why the list of professors could not be loaded; separate from a failed assignment. */
  readonly loadError = input('');

  /**
   * Ids of users already assigned as professors of the course cohort.
   * These candidates are listed first, marked as assigned and cannot be selected.
   */
  readonly assignedIds = input<readonly string[]>([]);

  /**
   * Optionally set initial selected user IDs (e.g. for retrying failed ones).
   */
  readonly selectedIds = input<readonly string[]>([]);

  readonly submitted = output<MultiInviteProfessorRequest>();
  readonly cancelled = output<void>();

  /** Whether the manager role is offered: only who may grant it, a professor assigns professors. */
  readonly canGrantManager = input(false);

  readonly roleOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    const values = this.canGrantManager() ? [MANAGER_ROLE, ...ROLE_VALUES] : ROLE_VALUES;
    return values.map(value => ({
      value,
      label: this.i18n.t(`courses.professorAssignment.roles.${value}`),
      description: this.i18n.t(`courses.professorAssignment.roles.${value}_DESC`),
    }));
  });
  readonly candidateColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string =>
      this.i18n.t(`courses.professorAssignment.columns.${key}`);
    return [
      { key: 'select', header: '', width: '48px' },
      { key: 'nombre', header: header('nombre'), sortable: true },
      { key: 'rol', header: header('rol'), sortable: true },
      { key: 'estado', header: header('estado'), sortable: true },
    ];
  });
  readonly selectedUserIds = signal<Set<string>>(new Set());
  /** Candidate roles the list is narrowed to; empty lists every candidate. */
  readonly roleFilter = signal<string[]>([]);
  /** The roles present among the candidates, as filter chips over the table. */
  readonly candidateRoleOptions = computed<GenericFilterChipOption[]>(() => {
    this.i18n.lang();
    const roles = [...new Set(this.candidates().map(candidate => candidate.role))];
    return roles.map(role => ({
      value: role,
      label: this.i18n.t(`courses.professorAssignment.candidateRoles.${role}`),
    }));
  });

  constructor() {
    // The drawer may not fit the table and the buttons: bring a failed assignment into view.
    effect(() => {
      const callout = this.requestErrorCallout()?.nativeElement as HTMLElement | undefined;
      callout?.scrollIntoView?.({ block: 'nearest' });
    });

    effect(() => {
      const initial = this.selectedIds();
      if (initial && initial.length > 0) {
        this.selectedUserIds.set(new Set(initial));
      }
    });
  }
  readonly selectedRol = signal<AssignableProfessorRole>('PROFESSOR');
  readonly hasSubmitted = signal(false);
  readonly assignedNotice = signal('');

  readonly candidateRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const assigned = new Set(this.assignedIds());
    const roles = this.roleFilter();
    return this.candidates()
      .filter(candidate => !roles.length || roles.includes(candidate.role))
      .map(candidate => ({
        id: candidate.id,
        nombre: candidate.fullName,
        rol: this.i18n.t(`courses.professorAssignment.candidateRoles.${candidate.role}`),
        estado: assigned.has(candidate.id)
          ? this.i18n.t('courses.professorAssignment.assigned')
          : this.selectedUserIds().has(candidate.id)
            ? this.i18n.t('courses.professorAssignment.selectedState')
            : this.i18n.t('courses.professorAssignment.available'),
      }))
      .sort((a, b) => {
        const aAssigned = assigned.has(a.id);
        const bAssigned = assigned.has(b.id);
        if (aAssigned !== bAssigned) {
          return aAssigned ? -1 : 1;
        }
        return a.nombre.localeCompare(b.nombre, this.i18n.locale());
      });
  });

  isAssigned(id: string | number | boolean | null): boolean {
    return this.assignedIds().includes(String(id ?? ''));
  }

  readonly selectedCount = computed(() => this.selectedUserIds().size);

  readonly selectedUserId = computed(() => {
    const ids = Array.from(this.selectedUserIds());
    return ids[0] ?? '';
  });

  readonly selectedUserName = computed(() => {
    const id = this.selectedUserId();
    const candidate = this.candidates().find(c => c.id === id);
    return candidate ? candidate.fullName : '';
  });

  readonly selectedNamesSummary = computed(() => {
    const ids = this.selectedUserIds();
    return this.candidates()
      .filter(c => ids.has(c.id))
      .map(c => c.fullName)
      .join(', ');
  });

  readonly selectionError = computed(() => {
    if (!this.hasSubmitted() || this.selectedCount() > 0) {
      return '';
    }
    return this.i18n.t('courses.professorAssignment.selectUser');
  });

  toggleCandidate(id: string): void {
    if (this.assignedIds().includes(id)) {
      const candidate = this.candidates().find(c => c.id === id);
      this.assignedNotice.set(
        candidate
          ? this.i18n.t('courses.professorAssignment.alreadyAssignedNamed', {
              name: candidate.fullName,
            })
          : this.i18n.t('courses.professorAssignment.alreadyAssigned'),
      );
      return;
    }
    this.assignedNotice.set('');
    this.selectedUserIds.update(current => {
      const next = new Set(current);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
  }

  onCandidateRowClick(row: GenericTableRow): void {
    const id = String(row['id'] ?? '');
    this.toggleCandidate(id);
  }

  onRolChange(value: string | undefined): void {
    if (
      value === 'PROFESSOR' ||
      value === 'PROFESSOR_READ_ONLY' ||
      (value === MANAGER_ROLE && this.canGrantManager())
    ) {
      this.selectedRol.set(value);
    }
  }

  submit(event: SubmitEvent): void {
    event.preventDefault();
    this.hasSubmitted.set(true);
    if (this.selectedCount() === 0) {
      return;
    }

    this.submitted.emit({
      professorIds: Array.from(this.selectedUserIds()),
      rol: this.selectedRol(),
    });
    this.logger.info('Professor assignment submitted for cohort');
  }
}
