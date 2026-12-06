import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericPendingSurvey, GenericPendingSurveysWidget } from './pending-surveys-widget';

const SURVEYS: readonly GenericPendingSurvey[] = [
  {
    id: 'sv-1',
    course: 'Análisis Matemático I',
    closesAt: new Date(2026, 10, 23, 23, 59),
    daysLeft: 2,
    anonymous: true,
  },
  {
    id: 'sv-2',
    course: 'Base de Datos I',
    closesAt: new Date(2026, 10, 28, 23, 59),
    daysLeft: 7,
    anonymous: false,
  },
];

describe('GenericPendingSurveysWidget', () => {
  it('renders one survey at a time with daysLeft, Anónima pill, course, Responder, and StoryBars', () => {
    const fixture = TestBed.createComponent(GenericPendingSurveysWidget);
    fixture.componentRef.setInput('surveys', SURVEYS);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.wc-title-text')?.textContent?.trim()).toBe('Encuestas');
    expect(el.querySelector('.wc-count')?.textContent?.trim()).toBe('· 2');
    expect(el.querySelector('.ps-num')?.textContent?.trim()).toBe('2');
    expect(el.querySelector('.ps-countdown')?.classList.contains('is-urgent')).toBe(true);
    expect(el.querySelector('.ps-tag')?.textContent?.trim()).toBe('Anónima');
    expect(el.querySelector('.ps-course')?.textContent?.trim()).toBe('Análisis Matemático I');
    expect(el.querySelectorAll('.sb-btn').length).toBe(2);
  });

  it('emits survey id on Responder and switches slides via StoryBars', () => {
    const fixture = TestBed.createComponent(GenericPendingSurveysWidget);
    fixture.componentRef.setInput('surveys', SURVEYS);
    fixture.detectChanges();

    const responded: string[] = [];
    fixture.componentInstance.respond.subscribe(id => responded.push(id));

    const el = fixture.nativeElement as HTMLElement;
    (el.querySelector('.tpi-btn-primary') as HTMLButtonElement).click();
    expect(responded).toEqual(['sv-1']);

    el.querySelectorAll<HTMLButtonElement>('.sb-btn')[1].click();
    fixture.detectChanges();

    expect(el.querySelector('.ps-course')?.textContent?.trim()).toBe('Base de Datos I');
    expect(el.querySelector('.ps-tag')).toBeNull();
    expect(el.querySelector('.ps-countdown')?.classList.contains('is-urgent')).toBe(false);
  });

  it('renders empty state ("0 pendientes · Al día") and loading skeleton', () => {
    const fixture = TestBed.createComponent(GenericPendingSurveysWidget);
    fixture.componentRef.setInput('surveys', []);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.ps-empty-num')?.textContent?.trim()).toBe('0');
    expect(el.querySelector('.ps-empty-pill')?.textContent?.trim()).toBe('Al día');
    expect(el.querySelector('.ps-empty-title')?.textContent?.trim()).toBe(
      'No tenés encuestas pendientes',
    );

    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();
    expect(el.querySelector('.wc-skeleton')).toBeTruthy();
  });
});
