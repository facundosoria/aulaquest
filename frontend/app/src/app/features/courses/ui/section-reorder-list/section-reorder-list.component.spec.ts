import { CdkDragDrop } from '@angular/cdk/drag-drop';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import {
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  SectionResponse,
} from '../../data-access/section.models';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SectionReorderEvent, SectionReorderListComponent } from './section-reorder-list.component';

function makeSection(id: string, orderIndex: number): SectionResponse {
  return {
    id,
    courseCohortId: 'c1',
    title: `Sección ${id}`,
    description: '',
    orderIndex,
    isVisible: true,
    isActive: true,
    activeActivityCount: 0,
    settings: DEFAULT_SECTION_SETTINGS_RESPONSE,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  };
}

describe('SectionReorderListComponent', () => {
  let fixture: ComponentFixture<SectionReorderListComponent>;
  let component: SectionReorderListComponent;
  let last: SectionReorderEvent | undefined;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [SectionReorderListComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(SectionReorderListComponent);
    component = fixture.componentInstance;
    last = undefined;

    fixture.componentRef.setInput('sections', [
      makeSection('a', 0),
      makeSection('b', 1),
      makeSection('c', 2),
    ]);
    fixture.componentRef.setInput('busy', false);
    fixture.detectChanges();
    component.reorder.subscribe(e => (last = e));
  });

  it('does not move the first item up nor the last item down', () => {
    component.moveUp(0);
    component.moveDown(2);
    expect(last).toBeUndefined();
  });

  it('moves an item up and emits the full ordered id set with an announcement', () => {
    component.moveUp(1);
    expect(last?.orderedIds).toEqual(['b', 'a', 'c']);
    expect(last?.movedId).toBe('b');
    expect(last?.message).toContain('posición 1 de 3');
    expect(component.announcement()).toContain('posición 1 de 3');
  });

  it('moves an item down and emits the reordered set', () => {
    component.moveDown(0);
    expect(last?.orderedIds).toEqual(['b', 'a', 'c']);
    expect(last?.movedId).toBe('a');
    expect(last?.message).toContain('posición 2 de 3');
  });

  it('reorders on drag-and-drop using the drop indices', () => {
    component.onDrop({ previousIndex: 0, currentIndex: 2 } as CdkDragDrop<SectionResponse[]>);
    expect(last?.orderedIds).toEqual(['b', 'c', 'a']);
    expect(last?.movedId).toBe('a');
    expect(last?.message).toContain('posición 3 de 3');
  });

  it('ignores a no-op drop (same index)', () => {
    component.onDrop({ previousIndex: 1, currentIndex: 1 } as CdkDragDrop<SectionResponse[]>);
    expect(last).toBeUndefined();
  });

  it('blocks moves while busy', () => {
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();

    component.moveUp(1);
    component.moveDown(0);
    component.onDrop({ previousIndex: 0, currentIndex: 2 } as CdkDragDrop<SectionResponse[]>);

    expect(last).toBeUndefined();
  });
});
