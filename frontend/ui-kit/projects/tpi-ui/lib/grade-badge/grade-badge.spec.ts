import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericGradeBadge } from './grade-badge';

describe('GenericGradeBadge', () => {
  it.each([
    [60, 60, 'success'],
    [59, 60, 'gold'],
    [42, 60, 'gold'],
    [41, 60, 'danger'],
    [90, 90, 'success'],
    [63, 90, 'gold'],
    [62, 90, 'danger'],
    [0, 60, 'danger'],
    [120, 60, 'success'],
    [0, 0, 'success'],
  ])('maps score %s with threshold %s to %s', (score, threshold, tone) => {
    const fixture = TestBed.createComponent(GenericGradeBadge);
    fixture.componentRef.setInput('score', score);
    fixture.componentRef.setInput('passingThreshold', threshold);
    fixture.detectChanges();
    const chip: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
    expect(chip.classList.contains(`tpi-badge-${tone}`)).toBe(true);
  });

  // The aria-label stays unasserted: it lands on the role-less <generic-badge> host, where screen
  // readers ignore it. Assert the accessible name once the component exposes it on the chip.
  it('renders the score as a percentage', () => {
    const fixture = TestBed.createComponent(GenericGradeBadge);
    fixture.componentRef.setInput('score', 80);
    fixture.detectChanges();
    const chip: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
    expect(chip.textContent.trim()).toBe('80%');
  });
});
