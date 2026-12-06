import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { GenericTimeline, GenericTimelineItem, toIsoDatetime } from './timeline';

const MOCK_ITEMS: GenericTimelineItem[] = [
  {
    id: 't1',
    title: 'Desafío iniciado',
    timestamp: '2026-11-01T10:00:00Z',
    description: 'El estudiante clonó el repositorio e inició el workspace.',
    tone: 'primary',
    icon: 'play',
    statusText: 'Iniciado',
  },
  {
    id: 't2',
    title: 'Ejecución de tests de integración',
    timestamp: '2026-11-01T10:15:00Z',
    description: 'Falló el test de autenticación JWT.',
    tone: 'danger',
    icon: 'alert',
    statusText: 'Fallido',
  },
  {
    id: 't3',
    title: 'Solución verificada',
    timestamp: '2026-11-01T10:30:00Z',
    description: 'Todos los tests pasaron exitosamente.',
    tone: 'success',
    icon: 'check',
    statusText: 'Aprobado',
  },
];

describe('toIsoDatetime', () => {
  it('gives an empty value for an invalid Date instead of throwing', () => {
    expect(toIsoDatetime(new Date(Number.NaN))).toBe('');
  });
});

describe('GenericTimeline', () => {
  let fixture: ComponentFixture<GenericTimeline>;
  let component: GenericTimeline;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GenericTimeline],
    }).compileComponents();

    fixture = TestBed.createComponent(GenericTimeline);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('items', MOCK_ITEMS);
    fixture.componentRef.setInput('ariaLabel', 'Línea de tiempo de evidencias');
    fixture.detectChanges();
  });

  it('renders an ordered list with correct aria-label and items', () => {
    const list = fixture.nativeElement.querySelector('ol.tpi-timeline');
    expect(list).toBeTruthy();
    expect(list.getAttribute('aria-label')).toBe('Línea de tiempo de evidencias');

    const items = fixture.nativeElement.querySelectorAll('li.tpi-timeline-item');
    expect(items.length).toBe(3);
  });

  it('formats dates in time tags with datetime attribute', () => {
    const timeElements = fixture.nativeElement.querySelectorAll('time.tpi-timeline-time');
    expect(timeElements.length).toBe(3);
    expect(timeElements[0].getAttribute('datetime')).toBe('2026-11-01T10:00:00Z');
  });

  it('renders status badge and tone indicator', () => {
    const items = fixture.nativeElement.querySelectorAll('li.tpi-timeline-item');
    expect(items[0].getAttribute('data-tone')).toBe('primary');
    expect(
      items[0]
        .querySelector('.tpi-timeline-indicator')
        ?.classList.contains('tpi-indicator-primary'),
    ).toBe(true);
    expect(items[0].textContent).toContain('Iniciado');

    expect(items[1].getAttribute('data-tone')).toBe('danger');
    expect(
      items[1].querySelector('.tpi-timeline-indicator')?.classList.contains('tpi-indicator-danger'),
    ).toBe(true);
    expect(items[1].textContent).toContain('Fallido');
  });

  it('renders connectors for non-last items and omits for last item', () => {
    const items = fixture.nativeElement.querySelectorAll('li.tpi-timeline-item');
    expect(items[0].querySelector('.tpi-timeline-connector')).toBeTruthy();
    expect(items[1].querySelector('.tpi-timeline-connector')).toBeTruthy();
    expect(items[2].querySelector('.tpi-timeline-connector')).toBeNull();
  });

  it('emits itemSelect when content node is clicked or activated by keyboard', () => {
    let selected: GenericTimelineItem | undefined;
    component.itemSelect.subscribe(item => (selected = item));

    const contentNodes = fixture.nativeElement.querySelectorAll('.tpi-timeline-content');
    contentNodes[1].click();
    expect(selected).toEqual(MOCK_ITEMS[1]);

    contentNodes[2].dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(selected).toEqual(MOCK_ITEMS[2]);

    contentNodes[0].dispatchEvent(new KeyboardEvent('keydown', { key: ' ' }));
    expect(selected).toEqual(MOCK_ITEMS[0]);
  });

  it('applies horizontal orientation data attribute', () => {
    fixture.componentRef.setInput('orientation', 'horizontal');
    fixture.detectChanges();

    const list = fixture.nativeElement.querySelector('ol.tpi-timeline');
    expect(list.getAttribute('data-orientation')).toBe('horizontal');
  });

  it('renders items as non-interactive text when selectable is off', () => {
    fixture.componentRef.setInput('selectable', false);
    fixture.detectChanges();
    const content = fixture.nativeElement.querySelector('.tpi-timeline-content') as HTMLElement;
    expect(content.hasAttribute('role')).toBe(false);
    expect(content.hasAttribute('tabindex')).toBe(false);
    let selected = 0;
    component.itemSelect.subscribe(() => selected++);
    content.click();
    expect(selected).toBe(0);
  });
});
