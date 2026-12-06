import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseAiSectionNavComponent } from './course-ai-section-nav.component';

describe('CourseAiSectionNavComponent', () => {
  it('links the seven sections in order, with no Rubric nor Golden Set, whether AI is on or off', () => {
    const cohort = signal({ aiEnabled: false });
    TestBed.configureTestingModule({
      imports: [CourseAiSectionNavComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CohortContextFacade, useValue: { cohort } },
      ],
    });
    const fixture = TestBed.createComponent(CourseAiSectionNavComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.componentRef.setInput('active', 'calibration');
    fixture.detectChanges();
    const links = () => [...(fixture.nativeElement as HTMLElement).querySelectorAll('a')];
    const labels = [
      'Proveedores',
      'Funciones',
      'Cuaderno',
      'Calibraci\u00f3n',
      'Keys de alumnos',
      'Cr\u00e9ditos',
      'Consumo',
    ];
    expect(links().map(link => link.textContent?.trim())).toEqual(labels);
    expect(links()[2].getAttribute('href')).toBe('/courses/cohort-1/ai-consumption/notebook');
    expect(links()[3].getAttribute('href')).toBe('/courses/cohort-1/ai-consumption/calibration');
    expect(links()[3].getAttribute('aria-current')).toBe('page');
    expect(links()[4].getAttribute('href')).toBe('/courses/cohort-1/ai-consumption/student-keys');
    expect(links().some(link => /Golden Set|Rúbrica/.test(link.textContent ?? ''))).toBe(false);
    expect(links()[1].getAttribute('href')).toBe('/courses/cohort-1/ai-consumption/models');
    cohort.set({ aiEnabled: true });
    fixture.detectChanges();
    expect(links().map(link => link.textContent?.trim())).toEqual(labels);
  });
});
