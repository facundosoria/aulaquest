import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericDrawer,
  GenericIcon,
  GenericPagination,
  GenericSearchField,
  GenericSegmented,
  GenericSegmentedOption,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../core/a11y/pagination-announcer.directive';
import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS } from '../../../../../core/pagination';
import { FieldHelpComponent } from '../../../ui/field-help/field-help.component';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { CohortGroupsService } from '../../../../courses/data-access/cohort-groups.service';
import { CohortParticipant } from '../../../../courses/data-access/cohort-groups.models';
import { CohortGroupsPageComponent } from '../../../../courses/pages/cohort-groups-page/cohort-groups-page.component';
import {
  ChallengeAudienceMode,
  ChallengeAudienceSelection,
  EVERYONE_AUDIENCE,
  hasPicks,
  isRestricted,
} from '../../data-access/challenge-audience.models';

/** Which list of the restricted audience is on screen. */
type PickerTab = 'groups' | 'students';

/** "Apellido, Nombre" of a student; the email when the name is missing. */
const studentLabel = (participant: CohortParticipant): string => {
  const last = (participant.lastName ?? participant.lastNames ?? '').trim();
  const first = (participant.firstName ?? participant.firstNames ?? '').trim();
  const name = [last, first].filter(Boolean).join(', ');
  return name !== '' ? name : (participant.email?.trim() ?? '');
};

/** Lowercases and drops accents, so "gomez" finds "Gómez". */
const normalize = (text: string): string =>
  text
    .normalize('NFD')
    .replace(/\p{Diacritic}/gu, '')
    .toLowerCase()
    .trim();

/** "Alumnos" or "Alumnos · 3" when some of that tab are picked. */
const withCount = (label: string, count: number): string =>
  count > 0 ? `${label} · ${count}` : label;

/** A group or a student, as the list shows it. */
interface PickerItem {
  id: string;
  label: string;
}

/**
 * Who may start a challenge: every student of the cohort, or only the groups and the students
 * picked. It edits a value and emits it; the page that holds it decides when to save.
 */
@Component({
  selector: 'app-challenge-audience-picker',
  imports: [
    AnnouncePaginationDirective,
    GenericButton,
    GenericCallout,
    CohortGroupsPageComponent,
    FieldHelpComponent,
    GenericCheckbox,
    GenericDrawer,
    GenericIcon,
    GenericPagination,
    GenericSearchField,
    GenericSegmented,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './challenge-audience-picker.component.html',
  styleUrl: './challenge-audience-picker.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChallengeAudiencePickerComponent implements OnInit {
  /** The cohort whose groups and students are offered. */
  readonly courseCohortId = input.required<string>();
  /** The audience to start from: empty groups and students mean every student. */
  readonly initial = input<ChallengeAudienceSelection>(EVERYONE_AUDIENCE);
  /** Emits every change of the audience, as the backend will store it. */
  readonly changed = output<ChallengeAudienceSelection>();
  /** Emits false while "some" has nobody picked: that audience cannot be saved. */
  readonly validChanged = output<boolean>();

  private readonly groupsService = inject(CohortGroupsService);
  private readonly i18n = inject(I18nPort);
  private readonly cohortContext = inject(CohortContextFacade);

  readonly mode = signal<ChallengeAudienceMode>('ALL');
  readonly tab = signal<PickerTab>('groups');
  readonly groupIds = signal<readonly string[]>([]);
  readonly studentIds = signal<readonly string[]>([]);
  readonly search = signal('');
  /** The groups of the course open in a side panel, so the picks are not lost by leaving the page. */
  readonly groupsOpen = signal(false);
  /** Zero-based page of the open list; it starts over when the tab, the search or the size change. */
  readonly page = signal(0);
  readonly pageSize = signal<number>(PAGE_SIZE.cards);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.cards;

  readonly modeOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'ALL', label: this.i18n.t('challengeAudience.everyone') },
    { value: 'RESTRICTED', label: this.i18n.t('challengeAudience.some') },
  ]);
  /** Each tab carries how many of its kind are picked, so no separate list of picks is needed. */
  readonly tabOptions = computed<GenericSegmentedOption[]>(() => [
    {
      value: 'groups',
      label: withCount(this.i18n.t('challengeAudience.tabGroups'), this.groupIds().length),
    },
    {
      value: 'students',
      label: withCount(this.i18n.t('challengeAudience.tabStudents'), this.studentIds().length),
    },
  ]);

  /** Groups of the cohort; a failed read is shown inside the picker, not as a toast. */
  readonly groups = this.groupsService.listGroups(() => this.courseCohortId(), { quiet: true });
  /** Students of the cohort, every page of the roster, to name the picks and to search. */
  readonly roster = this.groupsService.listAllStudents(() => this.courseCohortId(), {
    quiet: true,
  });

  readonly loadFailed = computed(() => !!this.groups.error() || !!this.roster.error());
  readonly students = computed(() =>
    this.roster.students().filter(participant => participant.role === 'STUDENT'),
  );
  /**
   * Students whose name contains the search, by surname then name. The id is the user id: it is
   * what the token carries and what the backend compares when a student starts the challenge.
   */
  readonly matchingStudents = computed<PickerItem[]>(() => {
    const term = normalize(this.search());
    return this.students()
      .map(participant => ({
        id: participant.userId ?? '',
        label: studentLabel(participant),
      }))
      .filter(student => student.id && normalize(student.label).includes(term))
      .sort((left, right) => left.label.localeCompare(right.label, 'es'));
  });
  /** The groups of the cohort, as the list shows them. */
  readonly groupItems = computed<PickerItem[]>(() =>
    (this.groups.hasValue() ? (this.groups.value() ?? []) : []).map(group => ({
      id: group.id,
      label: group.name,
    })),
  );
  /** What the open tab lists, narrowed by the search. */
  readonly items = computed<PickerItem[]>(() =>
    this.tab() === 'groups' ? this.groupItems() : this.matchingStudents(),
  );
  readonly totalItems = computed(() => this.items().length);
  private readonly lastPage = computed(() =>
    Math.max(0, Math.ceil(this.totalItems() / this.pageSize()) - 1),
  );
  /** The page on screen, kept inside the pages that exist when the list shrinks. */
  readonly currentPage = computed(() => Math.min(this.page(), this.lastPage()));
  readonly pageItems = computed(() => {
    const start = this.currentPage() * this.pageSize();
    return this.items().slice(start, start + this.pageSize());
  });
  /** The pager appears only when the list does not fit the smallest page. */
  readonly showPager = computed(() => this.totalItems() > this.pageSizeOptions[0]);
  readonly pagerNoun = computed(() =>
    this.i18n.t(
      this.tab() === 'groups' ? 'challengeAudience.nounGroups' : 'challengeAudience.nounStudents',
    ),
  );

  /**
   * Picks that no longer exist in the cohort (a deleted group, a student who left). They are not in
   * the lists, so without this they would stay in the audience with no way to take them out. Only
   * counted once both reads finished well, so a slow or failed read never calls a valid pick stale.
   */
  readonly stalePicks = computed(() => {
    if (this.groups.isLoading() || this.roster.loading() || this.loadFailed()) return 0;
    const groupIds = new Set(this.groupItems().map(group => group.id));
    const studentIds = new Set(this.students().map(participant => participant.userId));
    return (
      this.groupIds().filter(id => !groupIds.has(id)).length +
      this.studentIds().filter(id => !studentIds.has(id)).length
    );
  });

  /** The value the picker emits: everyone when the mode is "all", the picks otherwise. */
  readonly selection = computed<ChallengeAudienceSelection>(() =>
    this.mode() === 'RESTRICTED'
      ? { mode: 'RESTRICTED', groups: [...this.groupIds()], students: [...this.studentIds()] }
      : EVERYONE_AUDIENCE,
  );

  /** "Some" with no group and no student picked: the page cannot save it, the service refuses it. */
  readonly nobodyPicked = computed(
    () => isRestricted(this.selection()) && !hasPicks(this.selection()),
  );

  /** Starts from the audience the page holds, once its inputs are set: picks open in "some". */
  ngOnInit(): void {
    const initial = this.initial();
    this.groupIds.set([...initial.groups]);
    this.studentIds.set([...initial.students]);
    this.mode.set(isRestricted(initial) ? 'RESTRICTED' : 'ALL');
  }

  setMode(value: string): void {
    this.mode.set(value === 'RESTRICTED' ? 'RESTRICTED' : 'ALL');
    this.emit();
  }

  /** Opens the groups of the course in a side panel, the same screen the course has. */
  openGroups(): void {
    this.cohortContext.loadCohort(this.courseCohortId());
    this.groupsOpen.set(true);
  }

  /** Closes the panel and reads the groups again: the professor may have created or renamed some. */
  closeGroups(): void {
    this.groupsOpen.set(false);
    this.groups.reload();
  }

  setTab(value: string): void {
    this.tab.set(value === 'students' ? 'students' : 'groups');
    this.page.set(0);
  }

  setSearch(value: string): void {
    this.search.set(value);
    this.page.set(0);
  }

  goToPage(index: number): void {
    if (index >= 0 && index <= this.lastPage()) this.page.set(index);
  }

  setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }

  toggleGroup(id: string, checked: boolean): void {
    this.groupIds.update(ids => (checked ? [...ids, id] : ids.filter(item => item !== id)));
    this.emit();
  }

  toggleStudent(id: string, checked: boolean): void {
    this.studentIds.update(ids => (checked ? [...ids, id] : ids.filter(item => item !== id)));
    this.emit();
  }

  /** Whether an item of the open tab is picked. */
  isChosen(id: string): boolean {
    return this.tab() === 'groups' ? this.groupIds().includes(id) : this.studentIds().includes(id);
  }

  /** Picks or drops an item of the open tab. */
  toggleItem(id: string, checked: boolean): void {
    if (this.tab() === 'groups') this.toggleGroup(id, checked);
    else this.toggleStudent(id, checked);
  }

  /** Takes out the picks that no longer exist in the cohort. */
  removeStalePicks(): void {
    const groupIds = new Set(this.groupItems().map(group => group.id));
    const studentIds = new Set(this.students().map(participant => participant.userId));
    this.groupIds.update(ids => ids.filter(id => groupIds.has(id)));
    this.studentIds.update(ids => ids.filter(id => studentIds.has(id)));
    this.emit();
  }

  private emit(): void {
    this.changed.emit(this.selection());
    this.validChanged.emit(!this.nobodyPicked());
  }
}
