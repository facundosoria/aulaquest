import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { CourseTabHeaderComponent } from './course-tab-header.component';

@Component({
  standalone: true,
  imports: [CourseTabHeaderComponent],
  template: `
    <app-course-tab-header heading="Grupos" description="Creá grupos." [count]="count">
      <span titleExtra class="extra">ⓘ</span>
      <button actions type="button">Crear grupo</button>
      <nav class="below">Pestañas</nav>
    </app-course-tab-header>
  `,
})
class HostComponent {
  count: number | null = null;
}

describe('CourseTabHeaderComponent (the header every course tab shares)', () => {
  function render(count: number | null = null): HTMLElement {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.count = count;
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('puts the title and its extra on the left, the actions on the right and the rest below', () => {
    const el = render();

    expect(el.querySelector('.tab-header-title-row generic-title')?.textContent).toContain(
      'Grupos',
    );
    expect(el.querySelector('.tab-header-title-row .extra')).not.toBeNull();
    expect(el.querySelector('.tab-header-description')?.textContent).toBe('Creá grupos.');
    expect(el.querySelector('.tab-header-actions button')?.textContent).toBe('Crear grupo');
    expect(el.querySelector('.tab-header > .below')).not.toBeNull();
  });

  it('shows the count only when there is one', () => {
    expect(render().querySelector('.tab-header-title-row generic-badge')).toBeNull();
    expect(render(24).querySelector('.tab-header-title-row generic-badge')?.textContent).toContain(
      '24',
    );
  });
});
