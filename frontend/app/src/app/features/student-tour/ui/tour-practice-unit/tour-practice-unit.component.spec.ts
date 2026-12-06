import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { StudentTourState } from '../../student-tour.state';
import { TourPracticeUnitComponent } from './tour-practice-unit.component';

describe('TourPracticeUnitComponent', () => {
  const enter = vi.fn();
  let fixture: ComponentFixture<TourPracticeUnitComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(() => {
    enter.mockClear();
    TestBed.configureTestingModule({
      imports: [TourPracticeUnitComponent],
      providers: [provideSpanishI18n(), { provide: StudentTourState, useValue: { enter } }],
    });
    fixture = TestBed.createComponent(TourPracticeUnitComponent);
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.detectChanges();
  });

  it('draws a unit of practice with a theory and a practical node', () => {
    expect(host().textContent).toContain('Unidad de prueba');
    const nodes = Array.from(host().querySelectorAll('[data-tour-node]'));

    expect(nodes.map(node => node.getAttribute('data-tour-node'))).toEqual(['theory', 'practical']);
    expect(nodes[0].textContent).toContain('Desafío teórico de prueba');
    expect(nodes[1].textContent).toContain('Desafío práctico de prueba');
  });

  it('says in each node that the practice gives nothing', () => {
    for (const node of Array.from(host().querySelectorAll('[data-tour-node]'))) {
      expect(node.textContent).toContain('no suma XP ni monedas');
    }
  });

  it('enters a node by its name, with the course it is shown in', () => {
    const buttons = host().querySelectorAll<HTMLElement>('[data-tour-node] button');

    buttons[0].click();
    buttons[1].click();

    expect(enter).toHaveBeenNthCalledWith(1, 'theory', 'c1');
    expect(enter).toHaveBeenNthCalledWith(2, 'practical', 'c1');
  });
});
