import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericStackedBar, StackedBarSegment } from './stacked-bar';

describe('GenericStackedBar', () => {
  const sampleSegments: StackedBarSegment[] = [
    { id: 'tests', label: 'Tests', value: 40, state: 'done' },
    { id: 'patterns', label: 'Patterns', value: 22.5, state: 'done' },
    { id: 'coverage', label: 'Coverage', value: 15, state: 'pending' },
    { id: 'style', label: 'Style', value: 10, state: 'failed' },
  ];

  it('renders segments with widths proportional to value/max', () => {
    const fixture = TestBed.createComponent(GenericStackedBar);
    fixture.componentRef.setInput('segments', sampleSegments);
    fixture.componentRef.setInput('max', 100);
    fixture.detectChanges();

    const segments = fixture.nativeElement.querySelectorAll('.tpi-stacked-bar-segment');
    expect(segments.length).toBe(4);
    expect(segments[0].style.width).toBe('40%');
    expect(segments[1].style.width).toBe('22.5%');
    expect(segments[2].style.width).toBe('15%');
    expect(segments[3].style.width).toBe('10%');
  });

  it('applies state classes for done, pending and failed', () => {
    const fixture = TestBed.createComponent(GenericStackedBar);
    fixture.componentRef.setInput('segments', sampleSegments);
    fixture.detectChanges();

    const segments = fixture.nativeElement.querySelectorAll('.tpi-stacked-bar-segment');
    expect(segments[0].classList.contains('is-done')).toBe(true);
    expect(segments[2].classList.contains('is-pending')).toBe(true);
    expect(segments[3].classList.contains('is-failed')).toBe(true);
  });

  it('resolves colors from categorical palette, tone and colorIndex', () => {
    const fixture = TestBed.createComponent(GenericStackedBar);
    fixture.componentRef.setInput('segments', [
      { id: 's1', label: 'S1', value: 20 },
      { id: 's2', label: 'S2', value: 20, colorIndex: 5 },
      { id: 's3', label: 'S3', value: 20, tone: 'success' },
      { id: 's4', label: 'S4', value: 20, tone: '--custom-color' },
    ]);
    fixture.detectChanges();

    const segments = fixture.nativeElement.querySelectorAll('.tpi-stacked-bar-segment');
    expect(segments[0].style.getPropertyValue('--seg-color')).toBe('var(--category-1)');
    expect(segments[1].style.getPropertyValue('--seg-color')).toBe('var(--category-5)');
    expect(segments[2].style.getPropertyValue('--seg-color')).toBe('var(--accent-success-fill)');
    expect(segments[3].style.getPropertyValue('--seg-color')).toBe('var(--custom-color)');
  });

  it('renders the threshold marker with line and label', () => {
    const fixture = TestBed.createComponent(GenericStackedBar);
    fixture.componentRef.setInput('max', 100);
    fixture.componentRef.setInput('marker', { value: 60, label: 'Para aprobar: más de 60' });
    fixture.detectChanges();

    const marker = fixture.nativeElement.querySelector('.tpi-stacked-bar-marker');
    expect(marker).toBeTruthy();
    expect(marker.style.left).toBe('60%');

    const label = fixture.nativeElement.querySelector('.tpi-stacked-bar-marker-label');
    expect(label.textContent.trim()).toBe('Para aprobar: más de 60');
  });

  it('emits segmentClick on click, Enter and Space', () => {
    const fixture = TestBed.createComponent(GenericStackedBar);
    fixture.componentRef.setInput('segments', sampleSegments);
    fixture.detectChanges();

    const clicked = vi.fn();
    fixture.componentInstance.segmentClick.subscribe(clicked);

    const segments = fixture.nativeElement.querySelectorAll('.tpi-stacked-bar-segment');

    segments[0].click();
    expect(clicked).toHaveBeenCalledWith('tests');

    segments[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    expect(clicked).toHaveBeenCalledWith('patterns');

    segments[2].dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true }));
    expect(clicked).toHaveBeenCalledWith('coverage');
  });

  it('provides accessible role and computed description', () => {
    const fixture = TestBed.createComponent(GenericStackedBar);
    fixture.componentRef.setInput('segments', sampleSegments);
    fixture.componentRef.setInput('marker', { value: 60, label: 'Para aprobar: más de 60' });
    fixture.detectChanges();

    const root = fixture.nativeElement.querySelector('.tpi-stacked-bar-root');
    expect(root.getAttribute('role')).toBe('group');
    const aria = root.getAttribute('aria-label');
    expect(aria).toContain('Tests: 40');
    expect(aria).toContain('Coverage: 15 (pendiente)');
    expect(aria).toContain('Style: 10 (no alcanzó mínimo)');
    expect(aria).toContain('Umbral Para aprobar: más de 60 (60)');
  });

  it('accepts explicit ariaLabel override', () => {
    const fixture = TestBed.createComponent(GenericStackedBar);
    fixture.componentRef.setInput('segments', sampleSegments);
    fixture.componentRef.setInput('ariaLabel', 'Resumen de evaluación');
    fixture.detectChanges();

    const root = fixture.nativeElement.querySelector('.tpi-stacked-bar-root');
    expect(root.getAttribute('aria-label')).toBe('Resumen de evaluación');
  });

  it('handles empty segments and zero max without crash', () => {
    const fixture = TestBed.createComponent(GenericStackedBar);
    fixture.componentRef.setInput('segments', []);
    fixture.componentRef.setInput('max', 0);
    fixture.detectChanges();

    const segments = fixture.nativeElement.querySelectorAll('.tpi-stacked-bar-segment');
    expect(segments.length).toBe(0);
    expect(fixture.componentInstance.effectiveMax()).toBe(100);
  });
});
