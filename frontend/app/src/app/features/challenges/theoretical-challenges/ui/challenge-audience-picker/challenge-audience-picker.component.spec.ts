import { Component, WritableSignal, input, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { CohortGroupsService } from '../../../../courses/data-access/cohort-groups.service';
import { CohortGroupsPageComponent } from '../../../../courses/pages/cohort-groups-page/cohort-groups-page.component';
import { CohortParticipant } from '../../../../courses/data-access/cohort-groups.models';
import { ChallengeAudienceSelection } from '../../data-access/challenge-audience.models';

import { ChallengeAudiencePickerComponent } from './challenge-audience-picker.component';

/** A resource-shaped stub: the picker reads value(), hasValue(), isLoading() and error(). */
const resource = <T>(
  value: T | undefined,
  error: unknown = null,
): {
  value: WritableSignal<T | undefined>;
  error: WritableSignal<unknown>;
  hasValue: () => boolean;
  isLoading: WritableSignal<boolean>;
} => ({
  value: signal(value),
  error: signal(error),
  hasValue: () => error === null && value !== undefined,
  isLoading: signal(false),
});

const GROUPS = [
  { id: 'g-1', courseCohortId: 'cohort', name: 'Comisión A' },
  { id: 'g-2', courseCohortId: 'cohort', name: 'Comisión B' },
];

/** Enrollment id (`id`) and user id (`userId`) differ: the audience must carry the user id. */
const PARTICIPANTS: CohortParticipant[] = [
  { id: 'e-1', userId: 'u-1', firstName: 'María', lastName: 'Gómez', role: 'STUDENT', groups: [] },
  { id: 'e-2', userId: 'u-2', firstName: 'Juan', lastName: 'Pérez', role: 'STUDENT', groups: [] },
  { id: 'e-3', userId: 'u-3', firstName: 'Ana', lastName: 'Ruiz', role: 'PROFESSOR', groups: [] },
];

/** The real groups page needs the whole course context; the picker only has to host it. */
@Component({ selector: 'app-cohort-groups-page', template: '<p class="groups-stub">groups</p>' })
class GroupsPageStub {
  readonly cohortId = input<string>();
}

@Component({
  imports: [ChallengeAudiencePickerComponent],
  template: `
    <app-challenge-audience-picker
      [courseCohortId]="cohort"
      [initial]="initial"
      (changed)="last = $event"
      (validChanged)="valid = $event"
    />
  `,
})
class HostComponent {
  cohort = 'cohort';
  initial: ChallengeAudienceSelection = { mode: 'ALL', groups: [], students: [] };
  last: ChallengeAudienceSelection | null = null;
  valid: boolean | null = null;
}

/** Picks as the page starts them: with nobody picked the audience is "all students". */
interface Picks {
  groups: string[];
  students: string[];
}

const withMode = (picks: Picks): ChallengeAudienceSelection => ({
  mode: picks.groups.length > 0 || picks.students.length > 0 ? 'RESTRICTED' : 'ALL',
  ...picks,
});

describe('ChallengeAudiencePickerComponent', () => {
  let fixture: ComponentFixture<HostComponent>;
  let host: HostComponent;
  let groupsError: unknown;
  let rosterError: unknown;
  let rosterLoading: boolean;

  const stubs = {
    listGroups: vi.fn((_cohortId: () => string | undefined, _options?: unknown) =>
      resource(GROUPS, groupsError),
    ),
    listAllStudents: vi.fn((_cohortId: () => string | undefined, _options?: unknown) => ({
      students: signal(PARTICIPANTS),
      loading: signal(rosterLoading),
      error: signal(rosterError),
    })),
  };
  const cohortContext = { loadCohort: vi.fn() };

  const create = (initial?: Picks): void => {
    TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [
        provideSpanishI18n(),
        { provide: CohortGroupsService, useValue: stubs },
        { provide: CohortContextFacade, useValue: cohortContext },
      ],
    });
    TestBed.overrideComponent(ChallengeAudiencePickerComponent, {
      remove: { imports: [CohortGroupsPageComponent] },
      add: { imports: [GroupsPageStub] },
    });
    fixture = TestBed.createComponent(HostComponent);
    host = fixture.componentInstance;
    if (initial) host.initial = withMode(initial);
    fixture.detectChanges();
  };

  const picker = (): HTMLElement =>
    (fixture.nativeElement as HTMLElement).querySelector('app-challenge-audience-picker')!;

  beforeEach(() => {
    groupsError = null;
    rosterError = null;
    rosterLoading = false;
    vi.clearAllMocks();
  });

  it('lists the groups and the students of the cohort it receives', () => {
    create();
    const [groupsCohort, groupsOptions] = stubs.listGroups.mock.calls[0];
    const [rosterCohort, rosterOptions] = stubs.listAllStudents.mock.calls[0];
    expect(groupsCohort()).toBe('cohort');
    expect(rosterCohort()).toBe('cohort');
    expect(groupsOptions).toEqual({ quiet: true });
    expect(rosterOptions).toEqual({ quiet: true });
  });

  it('offers no groups button without a cohort', () => {
    create();
    host.cohort = '';
    fixture.detectChanges();
    fixture.detectChanges();
    expect(picker().querySelector('.manage-groups')).toBeNull();
  });

  it('has no link that leaves the page: the groups open in a side panel under "some"', () => {
    create();
    expect(picker().querySelector('.manage-groups')).toBeNull();
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    pickerInstance.setMode('RESTRICTED');
    fixture.detectChanges();
    expect(picker().querySelector('a')).toBeNull();
    const button = picker().querySelector<HTMLElement>('.manage-groups');
    expect(button?.textContent).toContain('Administrar grupos');
    expect(pickerInstance.groupsOpen()).toBe(false);

    button?.click();
    fixture.detectChanges();
    expect(cohortContext.loadCohort).toHaveBeenCalledWith('cohort');
    expect(pickerInstance.groupsOpen()).toBe(true);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-cohort-groups-page'),
    ).not.toBeNull();
  });

  it('reads the groups again when the panel closes, to show the ones just created', () => {
    create();
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    const reload = vi.fn();
    (pickerInstance.groups as unknown as { reload: () => void }).reload = reload;
    pickerInstance.openGroups();
    pickerInstance.closeGroups();
    expect(pickerInstance.groupsOpen()).toBe(false);
    expect(reload).toHaveBeenCalledOnce();
  });

  it('opens in "all students" when nothing was picked, and emits nothing until changed', () => {
    create();
    expect(picker().querySelector('.grid')).toBeNull();
    expect(host.last).toBeNull();
  });

  it('opens in "some" with the picks of the audience it starts from, ticked in the list', () => {
    create({ groups: ['g-1'], students: ['u-2'] });
    const chosen = [...picker().querySelectorAll('.cell.is-chosen')].map(cell =>
      cell.textContent?.trim(),
    );
    expect(chosen).toEqual(['Comisión A']);
    expect(picker().textContent).toContain('Comisión B');
  });

  it('has no separate list of the chosen: the ticks and the counts of the tabs say it', () => {
    create({ groups: ['g-1'], students: ['u-2'] });
    expect(picker().querySelector('.chosen')).toBeNull();
    expect(picker().querySelector('.chip')).toBeNull();
    expect(picker().textContent).not.toContain('Elegidos');
    const tabs = picker().querySelector('.tabs')?.textContent ?? '';
    expect(tabs).toContain('Grupos · 1');
    expect(tabs).toContain('Alumnos · 1');
  });

  it('lists the items in a grid, not in one long column', () => {
    create({ groups: ['g-1'], students: [] });
    expect(picker().querySelectorAll('.grid .cell').length).toBe(2);
  });

  it('turns the page of a long list and starts over when the tab or the search change', () => {
    create({ groups: ['g-1'], students: [] });
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    expect(picker().querySelector('generic-pagination')).toBeNull();
    pickerInstance.setTab('students');
    pickerInstance.setPageSize(1);
    fixture.detectChanges();
    expect(pickerInstance.pageItems().length).toBe(1);
    pickerInstance.goToPage(1);
    expect(pickerInstance.currentPage()).toBe(1);
    pickerInstance.setSearch('perez');
    expect(pickerInstance.currentPage()).toBe(0);
    pickerInstance.goToPage(5);
    expect(pickerInstance.currentPage()).toBe(0);
  });

  it('shows the pager only when the list does not fit the smallest page', () => {
    create({ groups: ['g-1'], students: [] });
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    expect(pickerInstance.showPager()).toBe(false);
  });

  it('offers to remove a saved student who is no longer in the cohort', () => {
    create({ groups: [], students: ['u-gone'] });
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    expect(pickerInstance.stalePicks()).toBe(1);
    expect(picker().textContent).toContain('1 elegidos ya no están en el curso');
    pickerInstance.removeStalePicks();
    fixture.detectChanges();
    // Removing the last pick keeps "some": the page then refuses to save it, instead of going to "all".
    expect(host.last).toEqual({ mode: 'RESTRICTED', groups: [], students: [] });
    expect(pickerInstance.stalePicks()).toBe(0);
  });

  it('does not call a saved student stale while the roster is still loading', () => {
    rosterLoading = true;
    create({ groups: [], students: ['u-gone'] });
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    expect(pickerInstance.stalePicks()).toBe(0);
    expect(picker().textContent).not.toContain('ya no están en el curso');
  });

  it('does not call a saved student stale when the roster read failed', () => {
    rosterError = new Error('down');
    create({ groups: [], students: ['u-gone'] });
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    expect(pickerInstance.stalePicks()).toBe(0);
  });

  it('counts a saved group that no longer exists as stale and removes only it', () => {
    create({ groups: ['g-gone', 'g-1'], students: [] });
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    expect(pickerInstance.stalePicks()).toBe(1);
    pickerInstance.removeStalePicks();
    expect(host.last).toEqual({ mode: 'RESTRICTED', groups: ['g-1'], students: [] });
  });

  it('emits the user id, not the enrollment id, of a picked student', () => {
    create();
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    pickerInstance.setMode('RESTRICTED');
    pickerInstance.toggleStudent('u-1', true);
    fixture.detectChanges();
    expect(host.last).toEqual({ mode: 'RESTRICTED', groups: [], students: ['u-1'] });
  });

  it('emits the group picked when restricted', () => {
    create();
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    pickerInstance.setMode('RESTRICTED');
    pickerInstance.toggleGroup('g-2', true);
    fixture.detectChanges();
    expect(host.last).toEqual({ mode: 'RESTRICTED', groups: ['g-2'], students: [] });
  });

  it('emits an empty selection when switched back to all students', () => {
    create({ groups: ['g-1'], students: [] });
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    pickerInstance.setMode('ALL');
    fixture.detectChanges();
    expect(host.last).toEqual({ mode: 'ALL', groups: [], students: [] });
  });

  it('keeps only students of role STUDENT and matches the search without accents', () => {
    create({ groups: [], students: [] });
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    pickerInstance.setMode('RESTRICTED');
    pickerInstance.setTab('students');
    fixture.detectChanges();
    expect(pickerInstance.matchingStudents().map(student => student.label)).toEqual(
      ['Gómez, María', 'Pérez, Juan'].map(label => label),
    );
    pickerInstance.search.set('perez');
    expect(pickerInstance.matchingStudents().map(student => student.id)).toEqual(['u-2']);
  });

  it('flags a failed read of the groups or the roster for the callout', () => {
    groupsError = new Error('down');
    create({ groups: [], students: [] });
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    expect(pickerInstance.loadFailed()).toBe(true);
  });

  it('shows no fixed notice and flags as not savable when "some" has nobody picked', () => {
    create();
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    pickerInstance.setMode('RESTRICTED');
    fixture.detectChanges();
    // The page says it when the teacher tries to go on; the picker only reports the state.
    expect(picker().textContent).not.toContain('No marcaste ningún grupo ni alumno');
    expect(host.valid).toBe(false);
  });

  it('stops warning and is savable again once a group or student is picked', () => {
    create();
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    pickerInstance.setMode('RESTRICTED');
    pickerInstance.toggleGroup('g-1', true);
    fixture.detectChanges();
    expect(picker().textContent).not.toContain('Elegí al menos un grupo o alumno');
    expect(host.valid).toBe(true);
  });

  it('is savable as "all students" without picks, and again once picks are removed', () => {
    create({ groups: ['g-1'], students: [] });
    const pickerInstance = fixture.debugElement.children[0]
      .componentInstance as ChallengeAudiencePickerComponent;
    pickerInstance.setMode('ALL');
    fixture.detectChanges();
    expect(host.valid).toBe(true);
    expect(picker().textContent).not.toContain('Elegí al menos un grupo o alumno');

    pickerInstance.setMode('RESTRICTED');
    pickerInstance.toggleGroup('g-1', false);
    fixture.detectChanges();
    expect(host.valid).toBe(false);
  });
});
