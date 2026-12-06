import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { SokobanAttemptState } from '../../data-access/sokoban.models';
import { SokobanVictoryComponent } from './sokoban-victory.component';

describe('SokobanVictoryComponent', () => {
  const solved: SokobanAttemptState = {
    challengeId: 'c1',
    player: { row: 4, col: 4 },
    playerDir: 'right',
    box: { row: 4, col: 5 },
    unlockedGateIds: ['g1', 'g2'],
    gatesResolved: 2,
    totalGates: 4,
    solved: true,
    score: 65,
    startedAt: '2026-10-16T00:00:00Z',
    completedAt: '2026-10-16T00:10:00Z',
  };

  let fixture: ComponentFixture<SokobanVictoryComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(SokobanVictoryComponent);
    fixture.componentRef.setInput('state', solved);
    fixture.detectChanges();
  });

  it('congratulates, and shows the blocks solved and the informative score', () => {
    expect(host().querySelector('h2')!.textContent).toContain('¡Nivel completado!');
    expect(host().querySelector('.facts')!.textContent).toContain('2/4');
    expect(host().querySelector('.facts')!.textContent).toContain('65');
  });

  it('is a named group, so a screen reader announces it as one thing', () => {
    const group = host().querySelector('[role="group"]')!;

    expect(group.getAttribute('aria-labelledby')).toBe('sokoban-victory-title');
    expect(host().querySelector('#sokoban-victory-title')).not.toBeNull();
  });

  it('puts the keyboard focus on the action, since the game is played with the keyboard', async () => {
    await fixture.whenStable();

    expect(document.activeElement).toBe(host().querySelector('button'));
  });

  it('asks to play again', () => {
    let asked = 0;
    fixture.componentInstance.playAgain.subscribe(() => asked++);

    host().querySelector('button')!.click();

    expect(asked).toBe(1);
  });
});
