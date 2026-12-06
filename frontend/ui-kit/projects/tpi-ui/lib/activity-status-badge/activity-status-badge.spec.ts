import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericActivityStatusBadge } from './activity-status-badge';

describe('GenericActivityStatusBadge', () => {
  it.each([
    ['not-started', 'No iniciado', 'tpi-badge-outline'],
    ['in-progress', 'En progreso', 'tpi-badge-primary'],
    ['completed', 'Completado', 'tpi-badge-success'],
    ['overdue', 'Atrasado', 'tpi-badge-danger'],
  ] as const)('renders %s as "%s" with %s', (status, label, chipClass) => {
    const fixture = TestBed.createComponent(GenericActivityStatusBadge);
    fixture.componentRef.setInput('status', status);
    fixture.detectChanges();
    const chip: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
    expect(chip.textContent.trim()).toBe(label);
    expect(chip.classList.contains(chipClass)).toBe(true);
  });
});
