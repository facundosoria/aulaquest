import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCourseMetaBadges } from './course-meta-badges';

function chips(inputs: Record<string, unknown>): HTMLElement[] {
  const fixture = TestBed.createComponent(GenericCourseMetaBadges);
  for (const [name, value] of Object.entries(inputs)) {
    fixture.componentRef.setInput(name, value);
  }
  fixture.detectChanges();
  return Array.from(fixture.nativeElement.querySelectorAll('.tpi-badge'));
}

describe('GenericCourseMetaBadges', () => {
  it.each([
    ['difficulty', { difficulty: 'beginner' }, ['Principiante']],
    ['duration', { durationLabel: '6 semanas' }, ['6 semanas']],
    ['status', { status: 'published' }, ['Publicado']],
    [
      'all the metadata',
      { difficulty: 'intermediate', durationLabel: '6 semanas', status: 'draft' },
      ['Intermedio', '6 semanas', 'Borrador'],
    ],
  ])('renders only the provided %s', (_name, inputs, labels) => {
    expect(chips(inputs).map(chip => chip.textContent.trim())).toEqual(labels);
  });

  it('renders no badges when metadata is absent', () => {
    expect(chips({})).toHaveLength(0);
  });

  it.each([
    ['beginner', 'tpi-badge-success'],
    ['intermediate', 'tpi-badge-gold'],
    ['advanced', 'tpi-badge-danger'],
  ])('colours %s difficulty with %s', (difficulty, chipClass) => {
    expect(chips({ difficulty })[0].classList.contains(chipClass)).toBe(true);
  });

  it('applies the size to every badge', () => {
    const badges = chips({
      difficulty: 'advanced',
      durationLabel: '6 semanas',
      status: 'archived',
      size: 'sm',
    });
    expect(badges.every(chip => chip.classList.contains('tpi-sm'))).toBe(true);
  });

  it('passes statusLabel to the status badge', () => {
    expect(
      chips({ status: 'archived', statusLabel: 'Archived' }).map(c => c.textContent.trim()),
    ).toEqual(['Archived']);
  });
});
