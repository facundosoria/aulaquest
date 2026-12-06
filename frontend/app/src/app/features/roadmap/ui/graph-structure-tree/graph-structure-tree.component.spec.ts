import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { Section } from '../../data-access/roadmap/roadmap.models';
import { GraphStructureTreeComponent } from './graph-structure-tree.component';

describe('GraphStructureTreeComponent', () => {
  let fixture: ComponentFixture<GraphStructureTreeComponent>;
  const sections: Section[] = [
    {
      id: 'unit',
      name: 'Unit',
      xpThreshold: 0,
      order: 1,
      activities: [],
      subsections: [
        {
          id: 'zone',
          name: 'Zone',
          xpThreshold: 0,
          order: 1,
          activities: [{ id: 'node', name: 'Node', isMandatory: true, positionX: 0, positionY: 0 }],
        },
      ],
    },
  ];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GraphStructureTreeComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(GraphStructureTreeComponent);
    fixture.componentRef.setInput('sections', sections);
    fixture.componentRef.setInput('collapsedIds', ['unit', 'zone']);
    fixture.detectChanges();
  });

  it('reveals selected ancestors without changing collapsed input', () => {
    fixture.componentRef.setInput('selectedId', 'node');
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('[role="treeitem"]').length,
    ).toBe(3);
    expect(fixture.componentInstance.collapsedIds()).toEqual(['unit', 'zone']);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[aria-level="3"]')!.textContent,
    ).toContain('Node');
  });

  it('emits toggle only for non-forced expandable items', () => {
    const toggle = vi.spyOn(fixture.componentInstance.toggle, 'emit');
    (fixture.nativeElement as HTMLElement)
      .querySelector('[role="treeitem"]')!
      .dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    expect(toggle).toHaveBeenCalledWith('unit');
    fixture.componentRef.setInput('selectedId', 'node');
    fixture.detectChanges();
    (fixture.nativeElement as HTMLElement)
      .querySelector('[role="treeitem"]')!
      .dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
    expect(toggle).toHaveBeenCalledTimes(1);
  });

  it('selects with Enter and navigates with End', () => {
    fixture.componentRef.setInput('selectedId', 'node');
    fixture.detectChanges();
    const select = vi.spyOn(fixture.componentInstance.select, 'emit');
    const first = (fixture.nativeElement as HTMLElement).querySelector('[role="treeitem"]')!;
    first.dispatchEvent(new KeyboardEvent('keydown', { key: 'End', bubbles: true }));
    expect(document.activeElement?.getAttribute('aria-level')).toBe('3');
    first.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    expect(select).toHaveBeenCalledWith({ id: 'unit', kind: 'section' });
  });
});
