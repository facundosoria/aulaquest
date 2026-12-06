import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericTooltip } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { RubricSplitSummaryComponent } from './rubric-split-summary.component';

describe('RubricSplitSummaryComponent', () => {
  it('names every share with its number and only draws the ones that weigh something', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(RubricSplitSummaryComponent);
    fixture.componentRef.setInput('parts', [
      { key: 'correctness', label: 'Corrección', value: 80 },
      { key: 'performance', label: 'Rendimiento', value: 0 },
      { key: 'style', label: 'Estilo', value: 20 },
    ]);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelectorAll('.split-segment').length).toBe(2);
    expect(root.querySelectorAll('.split-legend li').length).toBe(3);
    expect(root.textContent).toContain('Corrección');
    expect(root.textContent).toContain('80 %');
    expect(root.textContent).toContain('0 %');
  });

  it('makes each segment focusable with a styled tooltip "name · share" and lets the legend jump', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(RubricSplitSummaryComponent);
    fixture.componentRef.setInput('parts', [
      { key: 'item:correctness', label: 'Corrección', value: 60, tone: 0 },
      { key: 'item:style', label: 'Estilo', value: 33.33, tone: 2 },
      { key: 'item:none', label: 'Vacía', value: 0, tone: 3 },
    ]);
    fixture.componentRef.setInput('interactive', true);
    fixture.componentRef.setInput('heading', false);
    fixture.componentRef.setInput('palette', 'plan');
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const picked: string[] = [];
    fixture.componentInstance.pick.subscribe(key => picked.push(key));

    const segments = [...root.querySelectorAll<HTMLElement>('generic-tooltip .split-segment')];
    expect(segments.length).toBe(2);
    expect(segments.every(segment => segment.tabIndex === 0)).toBe(true);
    expect(segments[0].getAttribute('aria-label')).toBe('Corrección · 60 %');
    expect(segments[1].getAttribute('aria-label')).toBe('Estilo · 33,33 %');
    const tooltips = fixture.debugElement
      .queryAll(By.directive(GenericTooltip))
      .map(found => (found.componentInstance as GenericTooltip).text());
    expect(tooltips).toEqual(['Corrección · 60 %', 'Estilo · 33,33 %']);
    // Never the native tooltip.
    expect(root.querySelector('[title]')).toBeNull();
    expect(segments[1].getAttribute('data-tone')).toBe('2');

    root.querySelector<HTMLButtonElement>('.split-legend button')?.click();
    expect(picked).toEqual(['item:correctness']);
  });
});
