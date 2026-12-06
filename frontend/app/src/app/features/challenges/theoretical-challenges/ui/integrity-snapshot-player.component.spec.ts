import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  IntegritySnapshotPlayerComponent,
  readableAnswer,
} from './integrity-snapshot-player.component';

describe('IntegritySnapshotPlayerComponent', () => {
  let fixture: ComponentFixture<IntegritySnapshotPlayerComponent>;
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const render = (
    snapshots: { seq: number; clientTs: string; text: string }[],
    events: {
      seq: number;
      type: string;
      clientTs: string;
      data: Record<string, unknown>;
    }[] = [],
  ): void => {
    fixture.componentRef.setInput('snapshots', snapshots);
    fixture.componentRef.setInput('events', events);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [IntegritySnapshotPlayerComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(IntegritySnapshotPlayerComponent);
  });

  it('shows the last capture by default, with its caption and no slider', () => {
    render([
      { seq: 1, clientTs: '2026-10-20T14:30:00Z', text: 'primera' },
      { seq: 2, clientTs: '2026-10-20T14:32:00Z', text: 'primera y segunda' },
      { seq: 3, clientTs: '2026-10-20T14:35:00Z', text: 'primera y tercera' },
    ]);

    expect(root().querySelector('.answer')?.textContent).toContain('primera y tercera');
    expect(root().querySelector('.caption')?.textContent).toContain('Última captura registrada');
    expect(root().querySelector('[role="slider"]')).toBeNull();
    expect(root().textContent).not.toContain(' / ');
  });

  it('highlights the pasted text against the capture before it', () => {
    render(
      [
        { seq: 1, clientTs: '', text: 'respuesta' },
        { seq: 3, clientTs: '', text: 'respuesta externa' },
      ],
      [{ seq: 2, type: 'PASTE', clientTs: '', data: { length: 8, internal: false } }],
    );

    expect(root().querySelector('mark')?.textContent).toContain('externa');
  });

  it('offers the earlier captures under a disclosure when they differ', () => {
    render([
      { seq: 1, clientTs: '2026-10-20T14:30:00Z', text: 'primera' },
      { seq: 2, clientTs: '2026-10-20T14:32:00Z', text: 'segunda' },
    ]);

    expect(root().querySelector('generic-disclosure')).not.toBeNull();
    expect(root().querySelector('generic-select')).not.toBeNull();
    expect(fixture.componentInstance.captureOptions().map(option => option.value)).toEqual([
      '0',
      '1',
    ]);
  });

  it('shows the chosen capture, says which one it is and goes back to the last', () => {
    render([
      { seq: 1, clientTs: '2026-10-20T14:30:00Z', text: 'primera' },
      { seq: 2, clientTs: '2026-10-20T14:32:00Z', text: 'segunda' },
      { seq: 3, clientTs: '2026-10-20T14:35:00Z', text: 'tercera' },
    ]);

    fixture.componentInstance.choose('0');
    fixture.detectChanges();

    expect(fixture.componentInstance.viewIndex()).toBe(0);
    expect(root().querySelector('.answer')?.textContent).toContain('primera');
    expect(root().querySelector('.notice')?.textContent).toContain('captura 1 de 3');
    expect(root().querySelector('p.caption:not(.notice)')).toBeNull();

    const back = Array.from(root().querySelectorAll('.notice button')).at(0) as HTMLElement;
    back.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.viewIndex()).toBe(2);
    expect(root().querySelector('.answer')?.textContent).toContain('tercera');
    expect(root().querySelector('.notice')).toBeNull();
  });

  it('labels each capture with its number, total and time of day', () => {
    render([
      { seq: 1, clientTs: '2026-10-20T14:30:00Z', text: 'primera' },
      { seq: 2, clientTs: '2026-10-20T14:32:00Z', text: 'segunda' },
    ]);

    const [first] = fixture.componentInstance.captureOptions();

    expect(first.label).toMatch(/^Captura 1 de 2 · \d{2}:\d{2}$/);
  });

  it('shows no control when every capture reads the same', () => {
    render([
      { seq: 1, clientTs: '', text: 'igual' },
      { seq: 2, clientTs: '', text: 'igual' },
    ]);

    expect(root().querySelector('generic-disclosure')).toBeNull();
  });

  it('shows no control with a single capture', () => {
    render([{ seq: 1, clientTs: '', text: 'unica' }]);

    expect(root().querySelector('generic-disclosure')).toBeNull();
    expect(root().querySelector('.answer')?.textContent).toContain('unica');
  });

  it('says there is no capture when the list is empty', () => {
    render([]);

    expect(root().querySelector('.answer')?.textContent).toContain(
      'No hay capturas de texto para mostrar.',
    );
  });

  it('shows the stored answer as text instead of its JSON', () => {
    expect(readableAnswer('{"answer":"Paris"}')).toBe('Paris');
    expect(readableAnswer('{"value":3}')).toBe('3');
    expect(readableAnswer('{"answer":"Pa')).toBe('{"answer":"Pa');
    expect(readableAnswer('texto libre')).toBe('texto libre');
  });
});
