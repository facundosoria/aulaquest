import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortGroup } from '../../data-access/cohort-groups.models';
import { CohortGroupsNavigatorComponent } from './cohort-groups-navigator.component';

describe('CohortGroupsNavigatorComponent', () => {
  let fixture: ComponentFixture<CohortGroupsNavigatorComponent>;
  let component: CohortGroupsNavigatorComponent;

  const groups: CohortGroup[] = [
    { id: 'group-1', courseCohortId: 'cohort-1', name: 'Pimpón' },
    { id: 'group-2', courseCohortId: 'cohort-1', name: 'Backend' },
    { id: 'group-3', courseCohortId: 'cohort-1', name: 'Frontend' },
  ];
  const compiled = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const items = (): HTMLButtonElement[] => [
    ...compiled().querySelectorAll<HTMLButtonElement>('li button'),
  ];
  const names = (): (string | undefined)[] =>
    items().map(item => item.querySelector('.group-name')?.textContent?.trim());

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [CohortGroupsNavigatorComponent],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortGroupsNavigatorComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('groups', groups);
    fixture.componentRef.setInput('selectedGroupId', 'group-1');
    fixture.componentRef.setInput(
      'memberCounts',
      new Map([
        ['group-1', 2],
        ['group-2', 8],
      ]),
    );
    fixture.detectChanges();
  });

  it('lists every group with its member count and marks the selected one', () => {
    expect(names()).toEqual(['Pimpón', 'Backend', 'Frontend']);
    expect(items().map(item => item.getAttribute('aria-current'))).toEqual(['true', null, null]);
    expect(items()[0].classList).toContain('is-selected');
    expect(items()[0].querySelector('.group-count [aria-hidden="true"]')?.textContent).toBe('2');
    expect(items()[1].querySelector('.group-count .tpi-sr-only')?.textContent?.trim()).toBe(
      '8 integrantes',
    );
    // A group without a known count shows none rather than a wrong number.
    expect(items()[2].querySelector('.group-count')).toBeNull();
  });

  it('emits the picked group id', () => {
    const picked: string[] = [];
    component.groupSelect.subscribe(id => picked.push(id));

    items()[1].click();

    expect(picked).toEqual(['group-2']);
  });

  it('filters the list by name ignoring case and accents', () => {
    component.filter.set('pimpon');
    fixture.detectChanges();
    expect(names()).toEqual(['Pimpón']);

    component.filter.set('END');
    fixture.detectChanges();
    expect(names()).toEqual(['Backend', 'Frontend']);
  });

  it('says so when no group matches the filter', () => {
    component.filter.set('QA');
    fixture.detectChanges();

    expect(items().length).toBe(0);
    expect(compiled().querySelector('.no-match')?.textContent?.trim()).toBe(
      'Ningún grupo coincide con la búsqueda.',
    );
  });
});
