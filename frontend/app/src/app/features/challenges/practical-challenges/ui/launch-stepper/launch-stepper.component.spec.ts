import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { LaunchStepperComponent } from './launch-stepper.component';

describe('LaunchStepperComponent', () => {
  let fixture: ComponentFixture<LaunchStepperComponent>;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function render(stage: number, spinning: number | null = null): void {
    fixture.componentRef.setInput('stage', stage);
    fixture.componentRef.setInput('levels', [1, 2]);
    fixture.componentRef.setInput('spinning', spinning);
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [LaunchStepperComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(LaunchStepperComponent);
  });

  it('renders one button per stage and marks the current one', () => {
    render(1);

    const buttons = root().querySelectorAll('button');
    expect(buttons).toHaveLength(2);
    expect(buttons[0].getAttribute('aria-current')).toBe('step');
    expect(buttons[1].getAttribute('aria-current')).toBeNull();
  });

  it('names the stage in Spanish and the state of each one', () => {
    render(2);

    const text = root().textContent ?? '';
    expect(text).toContain('ETAPA 1');
    expect(text).toContain('Superado');
    expect(text).toContain('ETAPA 2');
    expect(text).toContain('En juego');
  });

  it('marks the stage that plays the level-up animation', () => {
    render(2, 2);

    expect(root().querySelector('[data-testid="level-2"]')?.classList).toContain('spin');
    expect(root().querySelector('[data-testid="level-1"]')?.classList).not.toContain('spin');
  });

  it('says which stage was pressed', () => {
    render(1);
    const picked: number[] = [];
    fixture.componentInstance.levelPick.subscribe(level => picked.push(level));

    root().querySelector<HTMLButtonElement>('[data-testid="level-2"]')?.click();

    expect(picked).toEqual([2]);
  });
});
