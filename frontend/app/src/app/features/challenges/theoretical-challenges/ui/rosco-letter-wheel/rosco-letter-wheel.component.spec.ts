import { ComponentFixture, TestBed } from '@angular/core/testing';
import { expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { RoscoLetterDraft } from '../rosco-creator/rosco-creator.models';

import { RoscoLetterWheelComponent } from './rosco-letter-wheel.component';

describe('RoscoLetterWheelComponent', () => {
  let fixture: ComponentFixture<RoscoLetterWheelComponent>;
  const currentDraft: RoscoLetterDraft = {
    letter: 'A',
    enabled: false,
    mode: 'STARTS_WITH',
    statement: 'Unsaved clue',
    answersText: 'Array',
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [RoscoLetterWheelComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(RoscoLetterWheelComponent);
    fixture.componentRef.setInput('nodes', [
      { letter: 'A', x: 10, y: 20, enabled: false, isComplete: true, isSelected: true },
      { letter: 'B', x: 30, y: 40, enabled: true, isComplete: false, isSelected: false },
    ]);
    fixture.componentRef.setInput('selectedLetter', 'A');
    fixture.componentRef.setInput('currentDraft', currentDraft);
    fixture.componentRef.setInput('currentComplete', true);
    fixture.detectChanges();
  });

  it('emits wheel selection and hub activation while rendering the current letter state', () => {
    const component = fixture.componentInstance;
    const selected = vi.fn();
    const toggled = vi.fn();
    component.letterSelected.subscribe(selected);
    component.enabledToggled.subscribe(toggled);

    const element = fixture.nativeElement as HTMLElement;
    const letters = element.querySelectorAll<HTMLButtonElement>('.wheel-node-btn');
    expect(letters.length).toBe(2);
    expect(letters[0].classList.contains('selected')).toBe(true);
    expect(letters[0].classList.contains('disabled')).toBe(true);
    expect(letters[0].getAttribute('role')).toBe('tab');
    expect(letters[0].getAttribute('aria-selected')).toBe('true');
    expect(letters[0].tabIndex).toBe(0);
    expect(letters[1].tabIndex).toBe(-1);
    letters[1].click();
    element.querySelector<HTMLButtonElement>('.wheel-center-hub button')?.click();

    expect(selected).toHaveBeenCalledWith('B');
    expect(toggled).toHaveBeenCalledWith('A');
    expect(element.querySelector('.hub-status-text')?.textContent?.trim()).toBe('Excluida');
  });

  it('keeps letter tabs keyboard reachable in circular order and moves focus with selection', () => {
    const element = fixture.nativeElement as HTMLElement;
    const letters = element.querySelectorAll<HTMLButtonElement>('.wheel-node-btn');
    const selected = vi.fn();
    fixture.componentInstance.letterSelected.subscribe(selected);

    letters[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));

    expect(selected).toHaveBeenCalledWith('B');
    expect(document.activeElement).toBe(letters[1]);
  });
});
