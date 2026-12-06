import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { SokobanAttemptState, SokobanGate } from '../../data-access/sokoban.models';
import { SokobanSidePanelComponent } from './sokoban-side-panel.component';

describe('SokobanSidePanelComponent', () => {
  const gates: SokobanGate[] = [
    { id: 'g1', row: 1, col: 1, topic: 'Polimorfismo', description: 'Clase Ave y Pinguino.' },
    { id: 'g2', row: 2, col: 2, topic: 'Streams', description: 'Suma de pares.' },
  ];
  const attempt = (overrides: Partial<SokobanAttemptState> = {}): SokobanAttemptState => ({
    challengeId: 'c1',
    player: { row: 1, col: 1 },
    playerDir: 'down',
    box: { row: 1, col: 2 },
    unlockedGateIds: [],
    gatesResolved: 0,
    totalGates: 2,
    solved: false,
    score: 0,
    startedAt: '2026-10-16T00:00:00Z',
    ...overrides,
  });

  let fixture: ComponentFixture<SokobanSidePanelComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const render = (state: SokobanAttemptState = attempt(), busy = false): void => {
    fixture = TestBed.createComponent(SokobanSidePanelComponent);
    fixture.componentRef.setInput('state', state);
    fixture.componentRef.setInput('gates', gates);
    fixture.componentRef.setInput('busy', busy);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  it('offers a named direction pad for touch screens and emits the direction pressed', () => {
    render();
    const moves: string[] = [];
    fixture.componentInstance.moveRequested.subscribe(direction => moves.push(direction));

    const pad = host().querySelector('.pad');
    expect(pad?.getAttribute('aria-label')).toBe('Mover al personaje');
    const buttons = Array.from(pad?.querySelectorAll('button') ?? []);
    expect(buttons.map(button => button.getAttribute('aria-label'))).toEqual([
      'Mover arriba',
      'Mover a la izquierda',
      'Mover a la derecha',
      'Mover abajo',
    ]);

    buttons[2].click();
    buttons[3].click();
    expect(moves).toEqual(['right', 'down']);
  });

  it('disables the direction pad while a move is in flight', () => {
    render(attempt(), true);

    const buttons = Array.from(host().querySelectorAll<HTMLButtonElement>('.pad button'));
    expect(buttons.every(button => button.disabled)).toBe(true);
  });

  it('shows the title as the only level-1 heading of the screen content', () => {
    render();

    const headings = host().querySelectorAll('h1');
    expect(headings.length).toBe(1);
    expect(headings[0].textContent).toContain('Depósito — Bloques de Código');
  });

  it('lists every block with its topic and statement', () => {
    render();
    const blocks = host().querySelectorAll('.block');

    expect(blocks.length).toBe(2);
    expect(blocks[0].textContent).toContain('Polimorfismo');
    expect(blocks[0].textContent).toContain('Clase Ave y Pinguino.');
    expect(blocks[1].textContent).toContain('Streams');
  });

  it('says in words whether each block is solved or pending', () => {
    render(attempt({ unlockedGateIds: ['g2'], gatesResolved: 1 }));
    const blocks = host().querySelectorAll('.block');

    expect(blocks[0].classList.contains('block-solved')).toBe(false);
    expect(blocks[0].querySelector('.block-state')!.textContent).toContain('Pendiente');
    expect(blocks[1].classList.contains('block-solved')).toBe(true);
    expect(blocks[1].querySelector('.block-state')!.textContent).toContain('Resuelto');
  });

  it('shows the progress as a counter and tells it in words to a screen reader', () => {
    render(attempt({ unlockedGateIds: ['g1'], gatesResolved: 1 }));
    const counter = host().querySelector('.counter')!;

    expect(counter.querySelector('.sr-only')!.textContent).toContain('1 de 2 resueltos');
    expect(counter.textContent).toContain('1');
    expect(counter.textContent).toContain('/2');
  });

  it('shows the informative score with the note that it does not count for the grade', () => {
    render(attempt({ score: 35 }));

    expect(host().querySelector('.score-value')!.textContent).toContain('35');
    expect(host().querySelector('.score-note')!.textContent).toContain('no cuenta para la nota');
  });

  it('asks to restart from the button', () => {
    render();
    let asked = 0;
    fixture.componentInstance.resetRequested.subscribe(() => asked++);

    host().querySelector<HTMLElement>('generic-button')!.click();

    expect(asked).toBe(1);
  });

  it('does not offer the restart while a request is in flight', () => {
    render(attempt(), true);

    expect(host().querySelector('generic-button button')!.hasAttribute('disabled')).toBe(true);
  });
});
