import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericCheckbox, GenericPopover } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortGroup } from '../../data-access/cohort-groups.models';
import { ParticipantGroupsMenuComponent } from './participant-groups-menu.component';

describe('ParticipantGroupsMenuComponent', () => {
  let fixture: ComponentFixture<ParticipantGroupsMenuComponent>;
  let component: ParticipantGroupsMenuComponent;
  let host: HTMLElement;

  const mockGroups: CohortGroup[] = [
    { id: 'g-1', name: 'Comisión A', courseCohortId: 'c-1' },
    { id: 'g-2', name: 'Comisión B', courseCohortId: 'c-1' },
    { id: 'g-3', name: 'Comisión C', courseCohortId: 'c-1' },
  ];

  function render(groups: readonly CohortGroup[], memberOf: readonly CohortGroup[]): void {
    fixture.componentRef.setInput('groups', groups);
    fixture.componentRef.setInput('memberOf', memberOf);
    fixture.componentRef.setInput('participantName', 'Ana Torres');
    fixture.detectChanges();
  }

  /** Opens the popover; its panel renders in an overlay outside the host. */
  function openPanel(): void {
    component.open.set(true);
    fixture.detectChanges();
  }

  /** Checkboxes of the open panel, in group order. */
  function checkboxes(): GenericCheckbox[] {
    return fixture.debugElement
      .queryAll(By.directive(GenericCheckbox))
      .map(debug => debug.componentInstance as GenericCheckbox);
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ParticipantGroupsMenuComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ParticipantGroupsMenuComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    component.open.set(false);
    fixture.detectChanges();
  });

  it('names the popover trigger after the student and sums up the groups', () => {
    render(mockGroups, [mockGroups[1]]);

    const popover = fixture.debugElement.query(By.directive(GenericPopover))
      .componentInstance as GenericPopover;
    expect(popover.triggerLabel()).toBe('Administrar grupos de Ana Torres');
    expect(host.querySelector('.groups-summary')?.textContent?.trim()).toBe('Comisión B');

    render(mockGroups, [mockGroups[0], mockGroups[1]]);
    expect(host.querySelector('.groups-summary')?.textContent?.trim()).toBe('2 grupos');

    render(mockGroups, []);
    expect(host.querySelector('.groups-summary')?.textContent?.trim()).toBe('Sin grupo');
  });

  it('renders the empty hint when no groups exist in the cohort', () => {
    render([], []);
    openPanel();

    const emptyHint = document.body.querySelector('.groups-empty');
    expect(emptyHint?.textContent?.trim()).toBe('No hay grupos creados en este curso.');
    expect(checkboxes().length).toBe(0);
  });

  it('lists every group as a checkbox, checked when the student is a member', () => {
    render(mockGroups, [mockGroups[1]]); // Student is member of Comisión B only
    openPanel();

    expect(document.body.querySelector('.groups-legend')?.textContent?.trim()).toBe(
      'Grupos del curso',
    );
    const boxes = checkboxes();
    expect(boxes.map(box => box.label())).toEqual(['Comisión A', 'Comisión B', 'Comisión C']);
    expect(boxes.map(box => box.checked())).toEqual([false, true, false]);
  });

  it('emits groupToggle when a checkbox changes', () => {
    render(mockGroups, [mockGroups[0]]);
    openPanel();

    let toggled: CohortGroup | undefined;
    component.groupToggle.subscribe(g => (toggled = g));

    fixture.debugElement
      .queryAll(By.directive(GenericCheckbox))[1]
      .triggerEventHandler('checkedChange', true);

    expect(toggled).toEqual(mockGroups[1]);
  });

  it('matches membership by name if legacy row contains name instead of id', () => {
    const legacyMember: CohortGroup = {
      id: 'Comisión C',
      name: 'Comisión C',
      courseCohortId: 'c-1',
    };
    render(mockGroups, [legacyMember]);
    openPanel();

    expect(checkboxes().map(box => box.checked())).toEqual([false, false, true]);
  });
});
