import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { DataSectionComponent } from './data-section.component';

@Component({
  imports: [DataSectionComponent],
  template: `
    <app-data-section title="Alumnos" [count]="count">
      <button action>Agregar</button>
      <p class="body">Tabla</p>
    </app-data-section>
  `,
})
class Host {
  count: number | null = 12;
}

describe('DataSectionComponent', () => {
  const setup = (count: number | null): HTMLElement => {
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.count = count;
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  it('shows the title, the count, the action and the body', () => {
    const root = setup(12);
    expect(root.querySelector('section')?.getAttribute('aria-label')).toBe('Alumnos');
    expect(root.querySelector('header')?.textContent).toContain('12');
    expect(root.querySelector('.action button')?.textContent).toContain('Agregar');
    expect(root.querySelector('.body')?.textContent).toContain('Tabla');
  });

  it('hides the count when it is null', () => {
    expect(setup(null).querySelector('generic-badge')).toBeNull();
  });

  it('shows a count of zero', () => {
    expect(setup(0).querySelector('generic-badge')?.textContent).toContain('0');
  });
});
