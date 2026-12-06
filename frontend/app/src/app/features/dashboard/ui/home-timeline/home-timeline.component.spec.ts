import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { TimelineActivity } from '../../data-access/dashboard-home.models';
import { HomeTimelineComponent } from './home-timeline.component';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

/** Test-only fixture, transcribed from `TIMELINE_ACTIVITIES` in the redesign mock. */
const ACTIVITIES: readonly TimelineActivity[] = [
  {
    id: 'act-1',
    dateLabel: 'jueves, 24 de septiembre de 2026',
    title: 'T1',
    courseName: '2026 - Metodología de Sistemas II',
    status: 'overdue',
    statusLabel: 'Atrasados',
    kind: 'Vencimiento de Tarea',
    reward: 'Misión Crítica',
    actionLabel: 'Resolver Misión',
  },
  {
    id: 'act-2',
    dateLabel: 'martes, 6 de octubre de 2026',
    title: 'Sprint 1 - Retrospectiva',
    courseName: '2026 - Metodología de Sistemas II',
    status: 'open',
    statusLabel: 'Abierto',
    kind: 'Vencimiento de Tarea',
    reward: '+15 Monedas TPI · +40 XP',
    actionLabel: 'Resolver Misión',
  },
  {
    id: 'act-3',
    dateLabel: 'jueves, 15 de octubre de 2026',
    title: 'TP1: Concurrencia y Sockets TCP',
    courseName: '2026 - Programación IV',
    status: 'urgent',
    statusLabel: 'Próximo a vencer',
    kind: 'Desafío Obligatorio de Código',
    reward: '+30 Monedas TPI · +100 XP',
    actionLabel: 'Subir Código',
  },
  {
    id: 'act-4',
    dateLabel: 'lunes, 19 de octubre de 2026',
    title: 'Estimación y Poker Planning',
    courseName: '2026 - Gestión de Desarrollo de Software',
    status: 'open',
    statusLabel: 'En curso',
    kind: 'Cuestionario Práctico',
    reward: '+10 Monedas TPI · +30 XP',
    actionLabel: 'Resolver Quiz',
  },
];

describe('HomeTimelineComponent', () => {
  let fixture: ComponentFixture<HomeTimelineComponent>;

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function visibleTitles(): (string | null)[] {
    return [...element().querySelectorAll('.timeline-title')].map(
      item => item.textContent?.trim() ?? null,
    );
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HomeTimelineComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(HomeTimelineComponent);
    fixture.componentRef.setInput('activities', ACTIVITIES);
    fixture.detectChanges();
  });

  it('renders every activity without filters', () => {
    expect(visibleTitles()).toEqual([
      'T1',
      'Sprint 1 - Retrospectiva',
      'TP1: Concurrencia y Sockets TCP',
      'Estimación y Poker Planning',
    ]);
  });

  it('filters overdue activities', () => {
    fixture.componentInstance.onFilterChange('overdue');
    fixture.detectChanges();

    expect(visibleTitles()).toEqual(['T1']);
  });

  it('searches by activity or course', () => {
    fixture.componentInstance.search.set('concurrencia');
    fixture.detectChanges();

    expect(visibleTitles()).toEqual(['TP1: Concurrencia y Sockets TCP']);
  });

  it('sorts by course', () => {
    fixture.componentInstance.onSortChange('course');
    fixture.detectChanges();

    expect(visibleTitles()).toEqual([
      'Estimación y Poker Planning',
      'T1',
      'Sprint 1 - Retrospectiva',
      'TP1: Concurrencia y Sockets TCP',
    ]);
  });

  it('shows the empty state without matches', () => {
    fixture.componentInstance.search.set('inexistente');
    fixture.detectChanges();

    expect(element().querySelector('generic-empty-state')).not.toBeNull();
    expect(element().querySelector('.timeline-list')).toBeNull();
  });

  it('offers "Limpiar filtros" when nothing matches and gives every activity back', () => {
    fixture.componentInstance.onFilterChange('overdue');
    fixture.componentInstance.search.set('inexistente');
    fixture.detectChanges();

    const clear = element().querySelector<HTMLElement>('generic-empty-state [action]');
    expect(clear?.textContent).toContain('Limpiar filtros');

    clear?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.filter()).toBe('');
    expect(fixture.componentInstance.search()).toBe('');
    expect(visibleTitles().length).toBe(4);
  });

  it('shows "all" as the empty-valued option of the filter and puts the search first', () => {
    const toolbar = element().querySelector('.timeline-toolbar');
    const first = toolbar?.firstElementChild;
    expect(first?.tagName.toLowerCase()).toBe('generic-search-field');

    const options = [...(toolbar?.querySelectorAll('select option') ?? [])] as HTMLOptionElement[];
    expect(options[0].value).toBe('');
    expect(options[0].textContent?.trim()).toBe('Todos los plazos');
  });

  it('ignores unknown select values', () => {
    fixture.componentInstance.onFilterChange('unknown');
    fixture.componentInstance.onSortChange('unknown');
    fixture.detectChanges();

    expect(visibleTitles().length).toBe(4);
  });

  it('hides the toolbar and shows the no-deadlines state without activities', () => {
    fixture.componentRef.setInput('activities', []);
    fixture.detectChanges();

    expect(element().querySelector('.timeline-toolbar')).toBeNull();
    expect(element().querySelector('.timeline-list')).toBeNull();
    expect(element().textContent).toContain('Sin vencimientos');
  });
});
