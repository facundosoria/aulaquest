import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCheckbox,
  GenericConfirmModal,
  GenericEmptyState,
  GenericPagination,
  GenericSearchField,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS } from '../../../../core/pagination';
import {
  CohortGroup,
  CohortParticipant,
  cohortParticipantEmail,
  cohortParticipantName,
  isParticipantActive,
  participantBelongsToGroup,
} from '../../data-access/cohort-groups.models';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';

interface ParticipantOption {
  value: string;
  label: string;
  description: string;
  disabled?: boolean;
}

/**
 * Workspace of the selected cohort group: its header (name, member count and the projected
 * `[groupActions]`), one search over the cohort students and a transfer-style shuttle between
 * the group members and the available students (Moodle style).
 */
@Component({
  selector: 'app-cohort-group-members-manager',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    GenericBadge,
    GenericButton,
    GenericCheckbox,
    GenericConfirmModal,
    GenericEmptyState,
    GenericPagination,
    GenericSearchField,
    TPipe,
  ],
  template: `
    <section class="manager" [attr.aria-labelledby]="'group-title-' + group().id">
      <header class="manager-header">
        <div class="manager-heading">
          <h3 class="manager-title" [id]="'group-title-' + group().id">{{ group().name }}</h3>
          <p class="manager-count">
            {{
              (headerCount() === 1
                ? 'courses.groupMembers.memberCountOne'
                : 'courses.groupMembers.memberCount'
              ) | t: { count: headerCount() }
            }}
          </p>
        </div>
        <ng-content select="[groupActions]" />
      </header>

      <generic-search-field
        class="search-field"
        [label]="'courses.groupMembers.search' | t"
        [placeholder]="'courses.groupMembers.searchPlaceholder' | t"
        [clearLabel]="'courses.groupMembers.searchClear' | t"
        [value]="searchDraft()"
        (valueChange)="onSearchInput($event)"
      />

      <div class="transfer-grid">
        <section class="participant-panel" aria-labelledby="current-members-title">
          <div class="panel-heading">
            <div class="panel-heading-title">
              <h4 id="current-members-title">{{ 'courses.groupMembers.members' | t }}</h4>
              <generic-badge tone="neutral" size="sm">{{ memberOptions().length }}</generic-badge>
            </div>
            @if (memberOptions().length > 0) {
              <div class="panel-selection-toggle">
                <generic-checkbox
                  [label]="'courses.groupMembers.selectAll' | t"
                  [checked]="allMembersSelected()"
                  [disabled]="busy()"
                  (checkedChange)="toggleAllMembers($event)"
                />
              </div>
            }
          </div>
          @if (memberOptions().length > 0) {
            <div class="participant-options">
              @for (option of memberOptions(); track option.value) {
                <generic-checkbox
                  [label]="option.label"
                  [description]="option.description"
                  [checked]="selectedMemberIds().has(option.value)"
                  [disabled]="busy()"
                  (checkedChange)="toggleMember(option.value, $event)"
                />
              }
            </div>
          } @else {
            <generic-empty-state
              [title]="'courses.groupMembers.emptyMembersTitle' | t"
              [description]="'courses.groupMembers.emptyMembersBody' | t"
            />
          }
        </section>

        <div
          class="transfer-actions"
          role="group"
          [attr.aria-label]="'courses.groupMembers.actionsAria' | t"
        >
          <generic-button
            class="add-action"
            variant="primary"
            size="sm"
            block
            [disabled]="!canWrite() || busy() || selectedCandidateIds().size === 0"
            (click)="addSelected()"
          >
            @if (selectedCandidateIds().size > 0) {
              {{ 'courses.groupMembers.add' | t: { count: selectedCandidateIds().size } }}
            } @else {
              {{ 'courses.groupMembers.addNoCount' | t }}
            }
          </generic-button>
          <generic-button
            class="remove-action"
            variant="ghost"
            destructive
            size="sm"
            block
            [disabled]="!canWrite() || busy() || selectedMemberIds().size === 0"
            (click)="askRemove()"
          >
            @if (selectedMemberIds().size > 0) {
              {{ 'courses.groupMembers.remove' | t: { count: selectedMemberIds().size } }}
            } @else {
              {{ 'courses.groupMembers.removeNoCount' | t }}
            }
          </generic-button>
        </div>

        <section class="participant-panel" aria-labelledby="available-students-title">
          <div class="panel-heading">
            <div class="panel-heading-title">
              <h4 id="available-students-title">{{ 'courses.groupMembers.available' | t }}</h4>
              <generic-badge tone="neutral" size="sm">
                {{ candidateOptions().length }}
              </generic-badge>
            </div>
            @if (candidateOptions().length > 0) {
              <div class="panel-selection-toggle">
                <generic-checkbox
                  [label]="'courses.groupMembers.selectAll' | t"
                  [checked]="allCandidatesSelected()"
                  [disabled]="busy()"
                  (checkedChange)="toggleAllCandidates($event)"
                />
              </div>
            }
          </div>
          @if (candidateOptions().length > 0) {
            <div class="participant-options">
              @for (option of candidateOptions(); track option.value) {
                <generic-checkbox
                  [label]="option.label"
                  [description]="option.description"
                  [checked]="selectedCandidateIds().has(option.value)"
                  [disabled]="busy() || (option.disabled ?? false)"
                  (checkedChange)="toggleCandidate(option.value, $event)"
                />
              }
            </div>
          } @else {
            <generic-empty-state
              [title]="
                (search().trim().length > 0
                  ? 'common.states.filtered.title'
                  : 'courses.groupMembers.emptyAvailableTitle'
                ) | t
              "
              [description]="
                (search().trim().length > 0
                  ? 'common.states.filtered.description'
                  : 'courses.groupMembers.emptyAvailableBody'
                ) | t
              "
            />
          }
        </section>
      </div>

      @if (totalElements() > pageSizeOptions[0]) {
        <!-- A disabled fieldset disables the pager buttons while a membership change is in flight. -->
        <fieldset class="pagination" [disabled]="busy()">
          <generic-pagination
            appAnnouncePagination
            [page]="page()"
            (pageChange)="pageChange.emit($event)"
            [pageSize]="pageSize()"
            (pageSizeChange)="pageSizeChange.emit($event)"
            [pageSizeOptions]="pageSizeOptions"
            allowCustomPageSize
            [total]="totalElements()"
            [noun]="'courses.groupMembers.paginationNoun' | t"
            [showingLabel]="'common.pagination.showing' | t"
            [ofLabel]="'common.pagination.of' | t"
            [pageSizeLabel]="'common.pagination.pageSize' | t"
            [navLabel]="'common.pagination.nav' | t"
            [previousLabel]="'common.pagination.previous' | t"
            [nextLabel]="'common.pagination.next' | t"
            [pageLabel]="'common.pagination.page' | t"
          />
        </fieldset>
      }
    </section>

    <generic-confirm-modal
      [(open)]="removeConfirmOpen"
      [title]="'courses.groupMembers.removeConfirmTitle' | t"
      [message]="'courses.groupMembers.removeConfirmBody' | t"
      [confirmLabel]="'courses.groupMembers.removeConfirmAction' | t"
      [cancelLabel]="'common.actions.cancel' | t"
      [destructive]="true"
      (confirmed)="removeSelected()"
    />
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    .manager {
      display: grid;
      gap: var(--space-4);
      padding: var(--space-5);
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-card);
      background: var(--tpi-surface);
      container-type: inline-size;
    }

    .manager-header,
    .panel-heading {
      display: flex;
      align-items: center;
      gap: var(--space-4);
    }

    .manager-header {
      justify-content: space-between;
    }

    .manager-heading {
      display: grid;
      gap: var(--space-1);
      min-width: 0;
    }

    .manager-title,
    .panel-heading h4 {
      margin: 0;
      color: var(--tpi-text);
      overflow-wrap: anywhere;
    }

    .manager-title {
      font-size: var(--fs-h2);
    }

    .manager-count {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }

    .search-field {
      width: 100%;
    }

    .transfer-grid {
      display: grid;
      /* The middle column has a fixed width: its buttons change text («Añadir (9)») and must not resize the panels. */
      grid-template-columns: minmax(0, 38fr) 8.5rem minmax(0, 62fr);
      gap: var(--space-4);
      align-items: stretch;
    }

    .participant-panel {
      /* Enough for a full page of students in three columns, so the panel does not jump with its content. */
      min-height: 26rem;
      padding: var(--space-4);
      overflow: auto;
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-control);
      background: var(--tpi-bg);
    }

    .participant-options {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(13rem, 1fr));
      gap: var(--space-2);
    }

    .panel-heading {
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      align-items: center;
      gap: var(--space-2);
      margin-bottom: var(--space-4);
      padding-bottom: var(--space-3);
      border-bottom: 1px solid var(--tpi-border);
    }

    .panel-heading-title {
      display: flex;
      align-items: center;
      gap: var(--space-2);
    }

    .panel-selection-toggle {
      display: flex;
      align-items: center;
      gap: var(--space-1);
    }

    .panel-heading h4 {
      font-size: var(--fs-ui);
    }

    .transfer-actions {
      display: flex;
      flex-direction: column;
      justify-content: center;
      gap: var(--space-2);
    }

    .pagination {
      min-width: 0;
      margin: 0;
      padding: var(--space-4) 0 0;
      border: 0;
      border-top: 1px solid var(--tpi-border);
    }

    /* The workspace shares the row with the groups navigator, so it stacks by its own width. */
    @container (max-width: 40rem) {
      .manager-header {
        align-items: stretch;
        flex-direction: column;
      }

      .transfer-grid {
        grid-template-columns: 1fr;
      }

      .transfer-actions {
        flex-flow: row wrap;
        justify-content: center;
      }

      .participant-panel {
        min-height: 12rem;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortGroupMembersManagerComponent {
  readonly group = input.required<CohortGroup>();
  readonly participants = input.required<CohortParticipant[]>();
  readonly search = input('');
  readonly page = input(0);
  readonly pageSize = input<number>(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  readonly totalPages = input(0);
  readonly totalElements = input(0);
  readonly canWrite = input(false);
  readonly busy = input(false);
  readonly availableGroups = input<readonly CohortGroup[]>([]);
  /** Members of the whole group when the page knows it; otherwise the members on this page. */
  readonly memberCount = input<number | null>(null);

  readonly searchChange = output<string>();
  readonly addParticipants = output<readonly string[]>();
  readonly removeParticipants = output<readonly string[]>();
  /** Emits the zero-based index of the page the user picked. */
  readonly pageChange = output<number>();
  readonly pageSizeChange = output<number>();

  private readonly i18n = inject(I18nPort);

  readonly searchDraft = signal('');
  readonly selectedMemberIds = signal<ReadonlySet<string>>(new Set());
  readonly selectedCandidateIds = signal<ReadonlySet<string>>(new Set());
  /** The removal waits for its confirmation: it takes people out of the group. */
  readonly removeConfirmOpen = signal(false);

  readonly memberOptions = computed<ParticipantOption[]>(() =>
    this.participants()
      .filter(participant => participantBelongsToGroup(participant, this.group().id))
      .flatMap(participant => this.toOption(participant)),
  );
  readonly candidateOptions = computed<ParticipantOption[]>(() =>
    this.participants()
      .filter(
        participant =>
          !participantBelongsToGroup(participant, this.group().id) &&
          isParticipantActive(participant),
      )
      .flatMap(participant => this.toOption(participant, false)),
  );

  readonly headerCount = computed(() => this.memberCount() ?? this.memberOptions().length);
  constructor() {
    effect(() => this.searchDraft.set(this.search()));
    effect(() => {
      const selectionContext = `${this.group().id}:${this.page()}`;
      if (selectionContext) {
        this.selectedMemberIds.set(new Set());
        this.selectedCandidateIds.set(new Set());
      }
    });
    effect(() => {
      const selectedIds = this.selectedMemberIds();
      if ([...selectedIds].some(id => !this.memberOptions().some(option => option.value === id))) {
        this.selectedMemberIds.set(new Set());
      }
    });
    effect(() => {
      const selectedIds = this.selectedCandidateIds();
      if (
        [...selectedIds].some(id => !this.candidateOptions().some(option => option.value === id))
      ) {
        this.selectedCandidateIds.set(new Set());
      }
    });
  }

  onSearchInput(value: string): void {
    this.searchDraft.set(value);
    this.searchChange.emit(value.trim());
  }

  clearSearch(): void {
    this.searchDraft.set('');
    this.searchChange.emit('');
  }

  toggleMember(participantId: string, checked: boolean): void {
    this.selectedMemberIds.update(selectedIds =>
      this.toggleSelection(selectedIds, participantId, checked),
    );
  }

  toggleCandidate(participantId: string, checked: boolean): void {
    this.selectedCandidateIds.update(selectedIds =>
      this.toggleSelection(selectedIds, participantId, checked),
    );
  }

  readonly allMembersSelected = computed(() => {
    const options = this.memberOptions();
    if (options.length === 0) return false;
    const selected = this.selectedMemberIds();
    return options.every(o => selected.has(o.value));
  });

  readonly allCandidatesSelected = computed(() => {
    const options = this.candidateOptions().filter(o => !o.disabled);
    if (options.length === 0) return false;
    const selected = this.selectedCandidateIds();
    return options.every(o => selected.has(o.value));
  });

  toggleAllMembers(checked: boolean): void {
    if (checked) {
      const all = new Set(this.memberOptions().map(o => o.value));
      this.selectedMemberIds.set(all);
    } else {
      this.selectedMemberIds.set(new Set());
    }
  }

  toggleAllCandidates(checked: boolean): void {
    if (checked) {
      const all = new Set(
        this.candidateOptions()
          .filter(o => !o.disabled)
          .map(o => o.value),
      );
      this.selectedCandidateIds.set(all);
    } else {
      this.selectedCandidateIds.set(new Set());
    }
  }

  addSelected(): void {
    const participantIds = [...this.selectedCandidateIds()];
    if (participantIds.length > 0 && !this.busy()) this.addParticipants.emit(participantIds);
  }

  askRemove(): void {
    if (this.selectedMemberIds().size > 0 && !this.busy()) this.removeConfirmOpen.set(true);
  }

  removeSelected(): void {
    const participantIds = [...this.selectedMemberIds()];
    if (participantIds.length > 0 && !this.busy()) this.removeParticipants.emit(participantIds);
  }

  private toggleSelection(
    selectedIds: ReadonlySet<string>,
    participantId: string,
    checked: boolean,
  ): ReadonlySet<string> {
    const updatedIds = new Set(selectedIds);
    if (checked) updatedIds.add(participantId);
    else updatedIds.delete(participantId);
    return updatedIds;
  }

  private toOption(participant: CohortParticipant, disabled = false): ParticipantOption[] {
    if (!participant.id) return [];
    const email =
      cohortParticipantEmail(participant) ?? this.i18n.t('courses.groupMembers.noEmail');
    const currentGroupId = this.group().id;
    const otherGroups = (participant.groups ?? [])
      .filter(g => g.id !== currentGroupId && g.name)
      .map(g => g.name);
    const otherGroupText =
      otherGroups.length > 0
        ? ` • ${this.i18n.t('courses.groupMembers.inOtherGroup', { groups: otherGroups.join(', ') })}`
        : '';

    return [
      {
        value: participant.id,
        label: cohortParticipantName(participant),
        description: `${email}${otherGroupText}`,
        disabled,
      },
    ];
  }
}
