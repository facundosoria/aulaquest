import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import {
  GenericPendingChallenge,
  GenericPendingChallengesWidget,
} from './pending-challenges-widget';

const CHALLENGES: readonly GenericPendingChallenge[] = [
  {
    id: 'ch-1',
    title: 'Consultas con JOIN y subconsultas',
    course: 'Base de Datos I',
    courseColor: 'petroleo',
    closesAt: new Date(2026, 10, 23, 23, 59),
    daysLeft: 2,
    urgent: true,
  },
  {
    id: 'ch-2',
    title: 'Recursividad en listas',
    course: 'Programación IV',
    courseColor: 'lila',
    closesAt: new Date(2026, 10, 25, 23, 59),
    daysLeft: 4,
    urgent: false,
  },
  {
    id: 'ch-3',
    title: 'Árboles binarios de búsqueda',
    course: 'Algoritmos',
    courseColor: 'menta',
    closesAt: new Date(2026, 10, 28, 23, 59),
    daysLeft: 7,
    urgent: false,
  },
];

describe('GenericPendingChallengesWidget', () => {
  it('renders one challenge at a time in 2x1 with daysLeft, urgent tag, course, title, Empezar, and StoryBars', () => {
    const fixture = TestBed.createComponent(GenericPendingChallengesWidget);
    fixture.componentRef.setInput('challenges', CHALLENGES);
    fixture.componentRef.setInput('size', '2x1');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.wc-title-text')?.textContent?.trim()).toBe('Desafíos pendientes');
    expect(el.querySelector('.wc-count')?.textContent?.trim()).toBe('· 3');
    expect(el.querySelector('.wc-action')?.textContent?.trim()).toBe('Ver desafíos');
    expect(el.querySelector('.pc-num')?.textContent?.trim()).toBe('2');
    expect(el.querySelector('.pc-unit')?.textContent?.trim()).toBe('días');
    expect(el.querySelector('.pc-tag')?.textContent?.trim()).toBe('Urgente');
    expect(el.querySelector('.pc-title')?.textContent?.trim()).toBe(
      'Consultas con JOIN y subconsultas',
    );
    expect(el.querySelectorAll('.sb-btn').length).toBe(3);
  });

  it('emits challenge id on Empezar, viewAll on header link, and menu on ⋮', () => {
    const fixture = TestBed.createComponent(GenericPendingChallengesWidget);
    fixture.componentRef.setInput('challenges', CHALLENGES);
    fixture.detectChanges();

    const started: string[] = [];
    let viewAllCalls = 0;
    let menuCalls = 0;
    fixture.componentInstance.start.subscribe(id => started.push(id));
    fixture.componentInstance.viewAll.subscribe(() => viewAllCalls++);
    fixture.componentInstance.menu.subscribe(() => menuCalls++);

    const el = fixture.nativeElement as HTMLElement;
    (el.querySelector('.tpi-btn-primary') as HTMLButtonElement).click();
    (el.querySelector('.wc-action') as HTMLButtonElement).click();
    (el.querySelector('.wc-menu') as HTMLButtonElement).click();

    expect(started).toEqual(['ch-1']);
    expect(viewAllCalls).toBe(1);
    expect(menuCalls).toBe(1);
  });

  it('switches to another challenge when clicking a StoryBar segment', () => {
    const fixture = TestBed.createComponent(GenericPendingChallengesWidget);
    fixture.componentRef.setInput('challenges', CHALLENGES);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const bars = el.querySelectorAll<HTMLButtonElement>('.sb-btn');
    bars[1].click();
    fixture.detectChanges();

    expect(el.querySelector('.pc-num')?.textContent?.trim()).toBe('4');
    expect(el.querySelector('.pc-title')?.textContent?.trim()).toBe('Recursividad en listas');
    expect(el.querySelector('.pc-tag')).toBeNull();
  });

  it('hides "Ver desafíos" on 1x1 and 1x2 and hides StoryBars when only 1 challenge exists', () => {
    const fixture = TestBed.createComponent(GenericPendingChallengesWidget);
    fixture.componentRef.setInput('challenges', [CHALLENGES[0]]);
    fixture.componentRef.setInput('size', '1x1');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.wc-action')).toBeNull();
    expect(el.querySelector('.sb-group')).toBeNull();
    expect(el.querySelector('.wc-title-text')?.textContent?.trim()).toBe('Desafíos');

    fixture.componentRef.setInput('size', '1x2');
    fixture.detectChanges();
    expect(el.querySelector('.wc-action')).toBeNull();
    expect(el.querySelector('.pc-btn-full')).toBeTruthy();
  });

  it('renders the empty state when challenges is empty and skeleton when loading', () => {
    const fixture = TestBed.createComponent(GenericPendingChallengesWidget);
    fixture.componentRef.setInput('challenges', []);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.pc-empty-num')?.textContent?.trim()).toBe('0');
    expect(el.querySelector('.pc-empty-title')?.textContent?.trim()).toBe(
      'No hay desafíos abiertos por ahora',
    );

    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();
    expect(el.querySelector('.wc-skeleton')).toBeTruthy();
  });
});
