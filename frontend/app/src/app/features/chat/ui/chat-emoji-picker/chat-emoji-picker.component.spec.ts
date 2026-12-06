import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CHAT_EMOJIS } from '../../data-access/chat-emoji.catalog';
import { ChatEmojiPickerComponent } from './chat-emoji-picker.component';

const DICTIONARY: Record<string, string> = {
  'chat.emoji.trigger': 'Elegir un emoji',
  'chat.emoji.panel': 'Selector de emojis',
  'chat.emoji.groups.faces': 'Caritas',
  'chat.emoji.groups.sad': 'Tristes y enojadas',
  'chat.emoji.groups.gestures': 'Gestos',
  'chat.emoji.groups.hearts': 'Corazones y símbolos',
};

describe('ChatEmojiPickerComponent', () => {
  let fixture: ComponentFixture<ChatEmojiPickerComponent>;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatEmojiPickerComponent],
      providers: [provideFakeI18n(DICTIONARY)],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatEmojiPickerComponent);
  });

  afterEach(() => {
    fixture.destroy();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  function trigger(): HTMLButtonElement | null {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'generic-popover button',
    );
  }

  function panel(): HTMLElement | null {
    return document.body.querySelector<HTMLElement>('.picker');
  }

  function cells(): HTMLButtonElement[] {
    return Array.from(panel()?.querySelectorAll<HTMLButtonElement>('.cell') ?? []);
  }

  async function settle(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  async function open(): Promise<void> {
    trigger()!.click();
    await settle();
    await new Promise(resolve => queueMicrotask(() => resolve(undefined)));
    await new Promise(resolve => setTimeout(resolve, 0));
    await settle();
  }

  async function press(key: string, on: HTMLElement | null = panel()): Promise<void> {
    on!.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    await settle();
    await new Promise(resolve => setTimeout(resolve, 0));
    await settle();
  }

  it('shows a button named by the dictionary, with the picker closed', async () => {
    await settle();

    expect(trigger()!.getAttribute('aria-label')).toBe('Elegir un emoji');
    expect(trigger()!.getAttribute('aria-expanded')).toBe('false');
    expect(panel()).toBeNull();
  });

  it('opens a picker with the 103 agreed emojis, split in four named groups', async () => {
    await settle();
    await open();

    expect(trigger()!.getAttribute('aria-expanded')).toBe('true');
    expect(panel()!.getAttribute('aria-label')).toBe('Selector de emojis');
    expect(cells().map(cell => cell.textContent?.trim())).toEqual(
      CHAT_EMOJIS.map(emoji =>
        emoji === '\u2764' || emoji === '\u270C' ? `${emoji}\uFE0F` : emoji,
      ),
    );
    expect(
      Array.from(panel()!.querySelectorAll('[role="group"]'), group =>
        group.getAttribute('aria-label'),
      ),
    ).toEqual(['Caritas', 'Tristes y enojadas', 'Gestos', 'Corazones y símbolos']);
  });

  it('moves the focus into the picker, and the grid is a single tab stop', async () => {
    await settle();
    await open();

    expect(document.activeElement).toBe(cells()[0]);
    expect(cells().filter(cell => cell.tabIndex === 0)).toHaveLength(1);
    expect(cells()[0].tabIndex).toBe(0);
  });

  it('moves across the grid with the arrow keys and takes the tab stop along', async () => {
    await settle();
    await open();

    await press('ArrowRight', cells()[0]);
    expect(document.activeElement).toBe(cells()[1]);
    expect(cells()[1].tabIndex).toBe(0);
    expect(cells()[0].tabIndex).toBe(-1);

    await press('ArrowDown', cells()[1]);
    expect(document.activeElement).toBe(cells()[10]);

    await press('ArrowLeft', cells()[10]);
    await press('ArrowUp', cells()[9]);
    expect(document.activeElement).toBe(cells()[0]);
  });

  it('stays inside the group it is in, so the four headings keep their meaning', async () => {
    await settle();
    await open();

    const start = cells()[56];
    start.focus();
    await press('ArrowDown', start);
    expect(document.activeElement).toBe(cells()[59]);

    await press('ArrowRight', cells()[59]);
    expect(document.activeElement).toBe(cells()[59]);
  });

  it('picks with the mouse and closes, leaving the emoji in its emoji form', async () => {
    await settle();
    await open();
    const picked = vi.fn();
    fixture.componentInstance.emojiSelected.subscribe(picked);
    const heart = cells().find(cell => cell.textContent?.trim().startsWith('\u2764'))!;

    heart.click();
    await settle();

    expect(picked).toHaveBeenCalledWith('\u2764\uFE0F');
    expect(panel()).toBeNull();
  });

  it('picks with Enter and with Space from the keyboard', async () => {
    await settle();
    await open();
    const first = cells()[0].textContent?.trim();
    const picked = vi.fn();
    fixture.componentInstance.emojiSelected.subscribe(picked);

    await press('Enter', cells()[0]);
    await open();
    await press(' ', cells()[0]);

    expect(picked).toHaveBeenCalledTimes(2);
    expect(picked).toHaveBeenNthCalledWith(1, first);
    expect(picked).toHaveBeenNthCalledWith(2, first);
  });

  it('closes with Escape and gives the focus back to its button', async () => {
    await settle();
    await open();

    await press('Escape', cells()[0]);

    expect(panel()).toBeNull();
    expect(document.activeElement).toBe(trigger());
  });

  it('cannot be opened while it is disabled', async () => {
    fixture.componentRef.setInput('disabled', true);
    await settle();

    expect(trigger()!.disabled).toBe(true);
    trigger()!.click();
    await settle();

    expect(panel()).toBeNull();
  });
});
