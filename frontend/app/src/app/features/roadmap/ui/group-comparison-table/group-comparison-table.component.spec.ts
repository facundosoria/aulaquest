import { ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { GroupComparisonRow } from '../../data-access/group-progress/group-progress-summary';
import { GroupComparisonTableComponent } from './group-comparison-table.component';

describe('GroupComparisonTableComponent', () => {
  let fixture: ComponentFixture<GroupComparisonTableComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [GroupComparisonTableComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(GroupComparisonTableComponent);
  });

  it('renders a row for each group with its summary metrics and GenericProgress', () => {
    const summaries: GroupComparisonRow[] = [
      {
        group: { id: 'g-1', name: '2W1' },
        totalStudents: 25,
        averageProgress: 60,
        averageXp: 1250,
        studentsWithoutProgress: 3,
      },
      {
        group: { id: 'g-2', name: '2W2' },
        totalStudents: 30,
        averageProgress: 45,
        averageXp: 980,
        studentsWithoutProgress: 5,
      },
    ];

    fixture.componentRef.setInput('summaries', summaries);
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    const rows = element.querySelectorAll('tbody tr');
    expect(rows).toHaveLength(2);

    expect(rows[0].textContent).toContain('2W1');
    expect(rows[0].textContent).toContain('25');
    expect(rows[0].textContent).toContain('1250');
    expect(rows[0].textContent).toContain('3');
    expect(rows[0].querySelector('generic-progress')).not.toBeNull();

    expect(rows[1].textContent).toContain('2W2');
    expect(rows[1].textContent).toContain('30');
    expect(rows[1].textContent).toContain('980');
    expect(rows[1].textContent).toContain('5');
    expect(rows[1].querySelector('generic-progress')).not.toBeNull();
  });

  it('displays the load error for rows with an error', () => {
    const summaries: GroupComparisonRow[] = [
      {
        group: { id: 'g-1', name: '2W1' },
        totalStudents: 20,
        averageProgress: 80,
        averageXp: 1500,
        studentsWithoutProgress: 0,
      },
      {
        group: { id: 'g-2', name: '2W2' },
        error: true,
      },
    ];

    fixture.componentRef.setInput('summaries', summaries);
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    const rows = element.querySelectorAll('tbody tr');
    expect(rows).toHaveLength(2);

    expect(rows[1].textContent).toContain('2W2');
    expect(rows[1].textContent).toContain('No pudimos cargar el avance');
    expect(rows[1].querySelector('generic-progress')).toBeNull();
    const retried = vi.fn();
    fixture.componentInstance.retryRequested.subscribe(retried);
    const retry = rows[1].querySelector<HTMLButtonElement>(
      'button[aria-label*="Volver a consultar"]',
    );
    expect(retry).not.toBeNull();
    retry?.click();
    expect(retried).toHaveBeenCalledTimes(1);
    fixture.componentRef.setInput('retrying', true);
    fixture.detectChanges();
    expect(retry?.disabled).toBe(true);
    retry?.click();
    expect(retried).toHaveBeenCalledTimes(1);
  });

  it('emits groupSelected when the select button of a row is clicked', () => {
    const summaries: GroupComparisonRow[] = [
      {
        group: { id: 'g-1', name: '2W1' },
        totalStudents: 15,
        averageProgress: 50,
        averageXp: 800,
        studentsWithoutProgress: 2,
      },
    ];

    fixture.componentRef.setInput('summaries', summaries);
    fixture.detectChanges();

    let selectedGroupId = '';
    fixture.componentInstance.groupSelected.subscribe(id => {
      selectedGroupId = id;
    });

    const button = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'tbody tr generic-button button, tbody tr button',
    );
    expect(button).not.toBeNull();
    button?.click();

    expect(selectedGroupId).toBe('g-1');
  });
});
