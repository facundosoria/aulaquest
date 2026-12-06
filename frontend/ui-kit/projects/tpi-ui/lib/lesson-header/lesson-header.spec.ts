import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it } from 'vitest';
import { GenericProgress } from '../progress/progress';
import { GenericLessonHeader } from './lesson-header';

function render(inputs: Record<string, unknown>) {
  const fixture = TestBed.createComponent(GenericLessonHeader);
  fixture.componentRef.setInput('title', 'Introduction');
  for (const [name, value] of Object.entries(inputs)) {
    fixture.componentRef.setInput(name, value);
  }
  fixture.detectChanges();
  const progress: GenericProgress = fixture.debugElement.query(
    By.directive(GenericProgress),
  ).componentInstance;
  return { element: fixture.nativeElement as HTMLElement, progress };
}

describe('GenericLessonHeader', () => {
  it('renders the title, subtitle, badge and progress', () => {
    const { element, progress } = render({
      subtitle: 'First steps',
      badgeLabel: 'Lesson 1',
      progress: 40,
    });
    expect(element.querySelector('h1')?.textContent).toBe('Introduction');
    expect(element.querySelector('p')?.textContent).toBe('First steps');
    expect(element.querySelector('generic-badge')?.textContent).toContain('Lesson 1');
    expect(progress.value()).toBe(40);
  });

  it('omits the subtitle and badge when they are empty', () => {
    const { element } = render({});
    expect(element.querySelector('p')).toBeNull();
    expect(element.querySelector('generic-badge')).toBeNull();
  });

  it.each([
    ['neutral', 'primary'],
    ['gold', 'gold'],
  ])('passes the %s tone to the progress as %s', (tone, progressTone) => {
    expect(render({ tone }).progress.tone()).toBe(progressTone);
  });
});
