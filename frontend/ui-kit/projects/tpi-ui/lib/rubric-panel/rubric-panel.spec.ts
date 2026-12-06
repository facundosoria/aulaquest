import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericRubricPanel } from './rubric-panel';

describe('GenericRubricPanel', () => {
  const criteria = [
    {
      id: 'quality',
      label: 'Quality',
      levels: [
        { label: 'Low', points: 2 },
        { label: 'High', points: 5 },
      ],
      selectedLevelIndex: 1,
    },
    {
      id: 'tests',
      label: 'Tests',
      levels: [
        { label: 'None', points: 0 },
        { label: 'Good', points: 3 },
      ],
      selectedLevelIndex: 0,
    },
  ];

  it('sums selected levels and emits only when editable', () => {
    const fixture = TestBed.createComponent(GenericRubricPanel);
    fixture.componentRef.setInput('criteria', criteria);
    fixture.componentRef.setInput('readonly', false);
    fixture.detectChanges();
    expect(fixture.componentInstance.totalPoints()).toBe(5);
    const selected: number[] = [];
    fixture.componentInstance.levelSelect.subscribe(({ levelIndex }) => selected.push(levelIndex));
    fixture.componentInstance.onLevelClick(criteria[0], 0);
    expect(selected).toEqual([0]);
  });
});
