import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCourseStatusBadge } from './course-status-badge';

describe('GenericCourseStatusBadge', () => {
  it.each([
    ['draft', 'Borrador', 'tpi-badge-outline'],
    ['published', 'Publicado', 'tpi-badge-success'],
    ['archived', 'Archivado', 'tpi-badge-danger'],
  ] as const)('renders %s as "%s" with %s', (status, label, chipClass) => {
    const fixture = TestBed.createComponent(GenericCourseStatusBadge);
    fixture.componentRef.setInput('status', status);
    fixture.detectChanges();
    const chip: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
    expect(chip.textContent.trim()).toBe(label);
    expect(chip.classList.contains(chipClass)).toBe(true);
  });

  it('replaces the label with customLabel and keeps the tone', () => {
    const fixture = TestBed.createComponent(GenericCourseStatusBadge);
    fixture.componentRef.setInput('status', 'archived');
    fixture.componentRef.setInput('customLabel', 'Archived');
    fixture.detectChanges();
    const chip: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
    expect(chip.textContent.trim()).toBe('Archived');
    expect(chip.classList.contains('tpi-badge-danger')).toBe(true);
  });

  it('keeps the default label when customLabel is blank', () => {
    const fixture = TestBed.createComponent(GenericCourseStatusBadge);
    fixture.componentRef.setInput('status', 'draft');
    fixture.componentRef.setInput('customLabel', '  ');
    fixture.detectChanges();
    const chip: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
    expect(chip.textContent.trim()).toBe('Borrador');
  });
});
