import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { NpcDialogueComponent, type NpcDialogueFrame } from './npc-dialogue.component';

const FRAME: NpcDialogueFrame = {
  text: '¿Qué imprime?',
  code: 'print(1)',
  options: [
    { id: 'answer-0', label: '1' },
    { id: 'answer-1', label: '2' },
  ],
};

describe('NpcDialogueComponent', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });
  afterEach(() => vi.useRealTimers());

  function render(frame: NpcDialogueFrame = FRAME): {
    fixture: ComponentFixture<NpcDialogueComponent>;
    el: HTMLElement;
    body: HTMLButtonElement;
  } {
    const fixture = TestBed.createComponent(NpcDialogueComponent);
    fixture.componentRef.setInput('speaker', 'Zorg');
    fixture.componentRef.setInput('frame', frame);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const body = el.querySelector<HTMLButtonElement>('.npc-dialogue-body')!;
    return { fixture, el, body };
  }

  it('types the text out and only then shows the code and the options', () => {
    const { fixture, el } = render();
    expect(el.querySelector('.npc-dialogue-text')?.textContent?.trim()).toBe('');
    expect(el.querySelector('.npc-dialogue-options')).toBeNull();

    vi.advanceTimersByTime(2000);
    fixture.detectChanges();
    expect(el.querySelector('.npc-dialogue-text')?.textContent?.trim()).toBe(FRAME.text);
    expect(el.querySelector('.npc-dialogue-code')?.textContent).toContain('print(1)');
    expect(el.querySelectorAll('.npc-dialogue-options generic-button').length).toBe(2);
  });

  it('clicking the box skips the typing', () => {
    const { fixture, el } = render();
    el.querySelector<HTMLButtonElement>('.npc-dialogue-body')!.click();
    fixture.detectChanges();
    expect(el.querySelector('.npc-dialogue-text')?.textContent?.trim()).toBe(FRAME.text);
  });

  it('emits the picked option and "bye" from the close button', () => {
    const { fixture, el } = render();
    const picked: string[] = [];
    fixture.componentInstance.choose.subscribe(id => picked.push(id));
    el.querySelector<HTMLButtonElement>('.npc-dialogue-body')!.click();
    fixture.detectChanges();
    el.querySelector<HTMLElement>('.npc-dialogue-options button')!.click();
    const close = el.querySelector<HTMLButtonElement>('.npc-dialogue-close')!;
    expect(close.getAttribute('aria-label')).toBe('Cerrar');
    close.click();
    expect(picked).toEqual(['answer-0', 'bye']);
  });

  it('hides generic "Chau" / "Bye" option button while keeping the close button', () => {
    const { fixture, el } = render({
      text: 'Nos vemos',
      options: [{ id: 'bye', label: 'Chau', hidden: true }],
    });
    el.querySelector<HTMLButtonElement>('.npc-dialogue-body')!.click();
    fixture.detectChanges();
    expect(el.querySelectorAll('.npc-dialogue-options generic-button').length).toBe(0);
    expect(el.querySelector('.npc-dialogue-close')).toBeTruthy();
  });

  it('keeps actionable buttons like "Voy a la torre" visible even when id is "bye"', () => {
    const { fixture, el } = render({
      text: 'La torre está abierta',
      options: [{ id: 'bye', label: 'Voy a la torre ⚔️' }],
    });
    el.querySelector<HTMLButtonElement>('.npc-dialogue-body')!.click();
    fixture.detectChanges();
    const buttons = el.querySelectorAll('.npc-dialogue-options generic-button');
    expect(buttons.length).toBe(1);
    expect(buttons[0].textContent).toContain('Voy a la torre ⚔️');

    const picked: string[] = [];
    fixture.componentInstance.choose.subscribe(id => picked.push(id));
    buttons[0].querySelector('button')!.click();
    expect(picked).toEqual(['bye']);
  });

  it('is a modal dialog in a kit card, named after the speaker', () => {
    const { el } = render();
    const dialog = el.querySelector<HTMLElement>('.npc-dialogue');
    expect(dialog?.getAttribute('role')).toBe('dialog');
    expect(dialog?.getAttribute('aria-modal')).toBe('true');
    const titleId = dialog?.getAttribute('aria-labelledby');
    expect(titleId).toBeTruthy();
    expect(el.querySelector(`#${titleId}`)?.textContent?.trim()).toBe('Zorg');
    expect(dialog?.querySelector('generic-card')).toBeTruthy();
  });

  it('takes the focus when it opens and gives it back when it closes', async () => {
    const trigger = document.createElement('button');
    document.body.appendChild(trigger);
    trigger.focus();

    const { fixture, el } = render();
    await fixture.whenStable();
    expect(document.activeElement).toBe(el.querySelector('.npc-dialogue'));

    fixture.destroy();
    expect(document.activeElement).toBe(trigger);
    trigger.remove();
  });

  describe('Enter continues the talk (T-69.1)', () => {
    const TALK: NpcDialogueFrame = {
      text: 'Hola, viajero',
      options: [
        { id: 'next', label: 'Seguir' },
        { id: 'bye', label: 'Chau' },
      ],
    };

    function pressEnter(
      target: EventTarget = document,
      init: KeyboardEventInit = {},
    ): KeyboardEvent {
      const enter = new KeyboardEvent('keydown', {
        key: 'Enter',
        bubbles: true,
        cancelable: true,
        ...init,
      });
      target.dispatchEvent(enter);
      return enter;
    }

    function listen(fixture: ComponentFixture<NpcDialogueComponent>): string[] {
      const picked: string[] = [];
      fixture.componentInstance.choose.subscribe(id => picked.push(id));
      return picked;
    }

    it('first shows the whole line, then picks "Seguir"', () => {
      const { fixture, el } = render(TALK);
      const picked = listen(fixture);
      expect(picked).toEqual([]);

      const firstEnter = pressEnter();
      fixture.detectChanges();
      expect(firstEnter.defaultPrevented).toBe(true);
      expect(el.querySelector('.npc-dialogue-text')?.textContent?.trim()).toBe(TALK.text);
      expect(picked).toEqual([]);

      pressEnter();
      expect(picked).toEqual(['next']);
    });

    it('also continues while the text has the focus (after clicking it to skip the typing)', () => {
      const { fixture, el } = render(TALK);
      const picked = listen(fixture);
      const text = el.querySelector<HTMLButtonElement>('.npc-dialogue-body')!;
      text.click();
      fixture.detectChanges();

      pressEnter(text);
      expect(picked).toEqual(['next']);
    });

    it('picks the only option when there is just one, like "Chau"', () => {
      const { fixture } = render({
        text: 'Nos vemos',
        options: [{ id: 'bye', label: 'Chau', hidden: true }],
      });
      const picked = listen(fixture);
      pressEnter();
      fixture.detectChanges();
      expect(picked).toEqual([]);

      const enter = pressEnter();
      expect(enter.defaultPrevented).toBe(true);
      expect(picked).toEqual(['bye']);
    });

    it('picks a single visible option, like "Voy a la torre"', () => {
      const { fixture } = render({
        text: 'La torre está abierta',
        options: [{ id: 'bye', label: 'Voy a la torre ⚔️' }],
      });
      const picked = listen(fixture);
      pressEnter();
      fixture.detectChanges();

      const enter = pressEnter();
      expect(enter.defaultPrevented).toBe(true);
      expect(picked).toEqual(['bye']);
    });

    it('counts a hidden "Chau" as an option, so Enter never picks "go" either', () => {
      const { fixture } = render({
        text: 'Mi desafío ya lo superaste',
        options: [
          { id: 'go', label: 'Intentarlo de nuevo' },
          { id: 'bye', label: 'Chau', hidden: true },
        ],
      });
      const picked = listen(fixture);
      pressEnter();
      fixture.detectChanges();

      const enter = pressEnter();
      expect(enter.defaultPrevented).toBe(false);
      expect(picked).toEqual([]);
    });

    it('does nothing with two or more options and no "Seguir": the student picks one', () => {
      const { fixture } = render();
      const picked = listen(fixture);
      pressEnter();
      fixture.detectChanges();

      const enter = pressEnter();
      expect(enter.defaultPrevented).toBe(false);
      expect(picked).toEqual([]);
    });

    it('leaves Enter to a focused option or the close button', () => {
      const { fixture, el } = render(TALK);
      const picked = listen(fixture);
      vi.advanceTimersByTime(2000);
      fixture.detectChanges();

      const enter = pressEnter(el.querySelector<HTMLElement>('.npc-dialogue-options button')!);
      pressEnter(el.querySelector<HTMLElement>('.npc-dialogue-close')!);
      expect(enter.defaultPrevented).toBe(false);
      expect(picked).toEqual([]);
    });

    describe('choices like "Ir al cuestionario / Todavía no"', () => {
      function choices(): {
        fixture: ComponentFixture<NpcDialogueComponent>;
        options: HTMLButtonElement[];
        body: HTMLButtonElement;
      } {
        const { fixture, el } = render({
          text: '¿Listo?',
          options: [
            { id: 'go', label: 'Ir al cuestionario' },
            { id: 'bye', label: 'Todavía no' },
          ],
        });
        const body = el.querySelector<HTMLButtonElement>('.npc-dialogue-body')!;
        body.click();
        fixture.detectChanges();
        return {
          fixture,
          options: Array.from(
            el.querySelectorAll<HTMLButtonElement>('.npc-dialogue-options button'),
          ),
          body,
        };
      }

      it('Tab from the box goes straight to the first option, not to the close button', async () => {
        const { fixture, options } = choices();
        await fixture.whenStable();
        const box = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
          '.npc-dialogue',
        );
        expect(document.activeElement).toBe(box);

        const tab = new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true });
        box?.dispatchEvent(tab);
        expect(tab.defaultPrevented).toBe(true);
        expect(document.activeElement).toBe(options[0]);
      });

      it('Tab from the text also goes to the first option', () => {
        const { fixture, options, body } = choices();
        body.click();
        fixture.detectChanges();
        body.focus();
        body.dispatchEvent(
          new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true }),
        );
        expect(document.activeElement).toBe(options[0]);
      });

      it('leaves Tab between the options and Shift+Tab to the browser', () => {
        const { options } = choices();
        const opt = options[0];
        opt.focus();

        const normalTab = new KeyboardEvent('keydown', {
          key: 'Tab',
          bubbles: true,
          cancelable: true,
        });
        opt.dispatchEvent(normalTab);
        expect(normalTab.defaultPrevented).toBe(false);

        const shiftTab = new KeyboardEvent('keydown', {
          key: 'Tab',
          shiftKey: true,
          bubbles: true,
          cancelable: true,
        });
        opt.dispatchEvent(shiftTab);
        expect(shiftTab.defaultPrevented).toBe(false);
      });

      it('does not move the focus to an option while the line is still being typed', () => {
        const { fixture, body } = render({
          text: 'Una línea muy larga que tarda en tipear',
          options: [
            { id: 'go', label: 'Ir al cuestionario' },
            { id: 'bye', label: 'Todavía no' },
          ],
        });
        body.focus();
        const box = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
          '.npc-dialogue',
        );
        const tab = new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true });
        box?.dispatchEvent(tab);
        expect(tab.defaultPrevented).toBe(false);
        expect(document.activeElement).toBe(body);
      });

      it('never picks an option by itself: Enter does nothing until one has the focus', () => {
        const { fixture, options } = choices();
        const picked: string[] = [];
        fixture.componentInstance.choose.subscribe(id => picked.push(id));
        expect(pressEnter().defaultPrevented).toBe(false);
        expect(pressEnter().defaultPrevented).toBe(false);
        expect(picked).toEqual([]);

        options[0].click();
        expect(picked).toEqual(['go']);
      });

      it('keeps the focus in the dialogue after picking, when the next line replaces the options', async () => {
        const { fixture, options } = choices();
        const picked: string[] = [];
        fixture.componentInstance.choose.subscribe(id => picked.push(id));
        const box = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
          '.npc-dialogue',
        );
        options[0].click();
        fixture.detectChanges();
        expect(picked).toEqual(['go']);
        expect(document.activeElement).toBe(box);

        fixture.componentRef.setInput('frame', {
          text: 'Segunda línea',
          options: [{ id: 'next', label: 'Seguir' }],
        });
        fixture.detectChanges();
        await fixture.whenStable();
        expect((fixture.nativeElement as HTMLElement).contains(document.activeElement)).toBe(true);
      });
    });

    it('ignores a held Enter, so a line is never skipped unread', () => {
      const { fixture, el } = render(TALK);
      const picked = listen(fixture);
      pressEnter(document, { repeat: true });
      fixture.detectChanges();
      expect(el.querySelector('.npc-dialogue-text')?.textContent?.trim()).toBe('');
      vi.advanceTimersByTime(2000);

      pressEnter(document, { repeat: true });
      expect(picked).toEqual([]);
    });
  });
});
