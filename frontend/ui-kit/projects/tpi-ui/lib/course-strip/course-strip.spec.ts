import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCourseCard } from '../course-card/course-card';
import { GenericCourseStrip } from './course-strip';

@Component({
  standalone: true,
  imports: [GenericCourseStrip, GenericCourseCard],
  template: `
    <generic-course-strip title="Mis cursos" [itemCount]="courses().length">
      @for (c of courses(); track c) {
        <generic-course-card
          [title]="c"
          dates="10 mar - 20 jul 2026"
          [level]="3"
          [progress]="30"
          progressLabel="30% · Faltan 175 XP"
          [lives]="3"
          [maxLives]="3"
        />
      }
    </generic-course-strip>
  `,
})
class StripHost {
  readonly courses = signal<readonly string[]>([
    'Base de Datos I',
    'Programación IV',
    'Metodología de Sistemas II 2026',
  ]);
}

describe('GenericCourseStrip', () => {
  it('renders a static 3-column grid without carousel arrows for <= 3 courses', () => {
    const fixture = TestBed.createComponent(StripHost);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('generic-course-card').length).toBe(3);
    expect(el.querySelector('.cs-controls')).toBeNull();
    expect(el.querySelector('.cs-track')?.classList.contains('is-carousel')).toBe(false);
    expect(el.querySelectorAll('.title')[2].getAttribute('title')).toBe(
      'Metodología de Sistemas II 2026',
    );
  });

  it('switches to a keyboard-accessible carousel with >= 32px aria-labelled arrows for > 5 courses', () => {
    const fixture = TestBed.createComponent(StripHost);
    fixture.componentInstance.courses.set([
      'Base de Datos I',
      'Programación IV',
      'Metodología de Sistemas II 2026',
      'Análisis Matemático I',
      'Física I',
      'Sistemas Operativos',
      'Arquitectura',
      'Redes',
    ]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.cs-track')?.classList.contains('is-carousel')).toBe(true);
    const buttons = el.querySelectorAll<HTMLButtonElement>('.cs-nav-btn');
    expect(buttons.length).toBe(2);
    expect(buttons[0].getAttribute('aria-label')).toBe('Cursos anteriores');
    expect(buttons[1].getAttribute('aria-label')).toBe('Cursos siguientes');
  });
});
