import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { PlanSection, SummaryPlan } from '../../../data-access/notebook.models';
import { NotebookSummaryPanelComponent } from './notebook-summary-panel.component';

const mockSection = (id: string, title: string, uncovered = false): PlanSection => ({
  id,
  title,
  focus: 'Explicación detallada',
  depth: 'normal',
  examples: true,
  uncovered,
});

const mockPlan: SummaryPlan = {
  title: 'Microservicios con Kafka',
  goal: 'Repasar parcial 1',
  level: 'intermediate',
  sections: [
    mockSection('sec-1', 'Qué es un microservicio'),
    mockSection('sec-2', 'Eventos con Kafka'),
    mockSection('sec-3', 'Seguridad entre servicios', true),
  ],
  emphasis: ['Tienda online'],
  exclude: ['Docker'],
  version: 2,
};

describe('NotebookSummaryPanelComponent', () => {
  let fixture: ComponentFixture<NotebookSummaryPanelComponent>;
  let component: NotebookSummaryPanelComponent;

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [NotebookSummaryPanelComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(NotebookSummaryPanelComponent);
    component = fixture.componentInstance;
  });

  it('renders summary plan information, sections, and emphasis chips', () => {
    fixture.componentRef.setInput('plan', mockPlan);
    fixture.componentRef.setInput('summaryVersion', 2);
    fixture.componentRef.setInput('selectedSourcesCount', 4);
    fixture.detectChanges();

    expect(text()).toContain('Microservicios con Kafka');
    expect(text()).toContain('Repasar parcial 1');
    expect(text()).toContain('Tienda online');
    expect(text()).toContain('Docker');
    expect(text()).toContain('Sin material');
  });

  it('disables create PDF button when there are no selected sources', () => {
    fixture.componentRef.setInput('plan', mockPlan);
    fixture.componentRef.setInput('selectedSourcesCount', 0);
    fixture.detectChanges();

    const btn = (fixture.nativeElement as HTMLElement).querySelector(
      'footer generic-button button',
    );
    expect(btn?.getAttribute('disabled')).not.toBeNull();
  });

  it('emits createPdf when button is enabled and clicked', () => {
    fixture.componentRef.setInput('plan', mockPlan);
    fixture.componentRef.setInput('selectedSourcesCount', 3);
    fixture.detectChanges();

    let created = false;
    component.createPdf.subscribe(() => {
      created = true;
    });

    const btn = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      'footer generic-button',
    )!;
    btn.click();
    expect(created).toBe(true);
  });

  it('emits planChange when reordering sections', () => {
    fixture.componentRef.setInput('plan', mockPlan);
    fixture.detectChanges();

    let emittedPlan: unknown = null;
    component.planChange.subscribe(val => {
      emittedPlan = val;
    });

    const reordered = [
      { id: 'sec-2', label: 'Eventos con Kafka', data: mockPlan.sections[1] },
      { id: 'sec-1', label: 'Qué es un microservicio', data: mockPlan.sections[0] },
      { id: 'sec-3', label: 'Seguridad entre servicios', data: mockPlan.sections[2] },
    ];

    const reorderList = (fixture.nativeElement as HTMLElement).querySelector(
      'generic-reorder-list',
    );
    expect(reorderList).toBeTruthy();

    (component as unknown as { onReorder: (items: unknown[]) => void }).onReorder(reordered);

    expect(emittedPlan).toEqual({
      title: mockPlan.title,
      goal: mockPlan.goal,
      level: mockPlan.level,
      sections: [mockPlan.sections[1], mockPlan.sections[0], mockPlan.sections[2]],
      emphasis: mockPlan.emphasis,
      exclude: mockPlan.exclude,
      version: 2,
    });
  });

  it('saves "Enfocarse en" trimmed, without repeats and at most five', () => {
    fixture.componentRef.setInput('plan', mockPlan);
    fixture.detectChanges();
    const emitted: unknown[] = [];
    component.planChange.subscribe(value => emitted.push(value));
    const api = component as unknown as {
      onTagsChange: (field: 'emphasis' | 'exclude', values: readonly string[]) => void;
    };

    api.onTagsChange('emphasis', [' Kafka ', 'Kafka', 'a', 'b', 'c', 'd', 'e']);
    expect(emitted).toEqual([
      expect.objectContaining({ emphasis: ['Kafka', 'a', 'b', 'c', 'd'], exclude: ['Docker'] }),
    ]);

    api.onTagsChange('exclude', ['Docker']);
    expect(emitted).toHaveLength(1);
  });

  it('warns when a chosen source is a PDF made from a summary', () => {
    fixture.componentRef.setInput('plan', mockPlan);
    fixture.componentRef.setInput('generatedSelected', 1);
    fixture.detectChanges();
    expect(text()).toContain('va a repetir lo que ya resumiste');
  });
});
