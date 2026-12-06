import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { HexNpcPromptComponent } from './hex-npc-prompt.component';

describe('HexNpcPromptComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  function render(): { fixture: ComponentFixture<HexNpcPromptComponent>; el: HTMLElement } {
    const fixture = TestBed.createComponent(HexNpcPromptComponent);
    fixture.componentRef.setInput('emoji', '👽');
    fixture.componentRef.setInput('characterName', 'Zorg');
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('shows the character emoji and name', () => {
    const { el } = render();
    expect(el.querySelector('.npc-prompt-icon')?.textContent).toContain('👽');
    expect(el.querySelector('.npc-prompt-text')?.textContent).toContain('Zorg');
  });

  it('emits talk when the button is clicked', () => {
    const { fixture, el } = render();
    const spy = vi.fn();
    fixture.componentInstance.talk.subscribe(spy);
    el.querySelector<HTMLElement>('generic-button')!.click();
    expect(spy).toHaveBeenCalledOnce();
  });
});
