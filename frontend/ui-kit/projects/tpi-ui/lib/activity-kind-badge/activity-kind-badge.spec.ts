import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericActivityKindBadge } from './activity-kind-badge';

describe('GenericActivityKindBadge', () => {
  it.each([
    ['reading', 'Lectura', 'tpi-badge-outline'],
    ['video', 'Video', 'tpi-badge-primary'],
    ['quiz', 'Quiz', 'tpi-badge-gold'],
    ['assignment', 'Tarea', 'tpi-badge-secondary'],
    ['discussion', 'Discusión', 'tpi-badge-success'],
  ] as const)('renders %s as "%s" with %s', (kind, label, chipClass) => {
    const fixture = TestBed.createComponent(GenericActivityKindBadge);
    fixture.componentRef.setInput('kind', kind);
    fixture.detectChanges();
    const chip: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
    expect(chip.textContent.trim()).toBe(label);
    expect(chip.classList.contains(chipClass)).toBe(true);
  });
});
