import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChatMuteToggleComponent } from './chat-mute-toggle.component';

describe('ChatMuteToggleComponent', () => {
  let fixture: ComponentFixture<ChatMuteToggleComponent>;
  let element: HTMLElement;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatMuteToggleComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatMuteToggleComponent);
    element = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('muted', false);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  function control(): HTMLButtonElement {
    const button = element.querySelector<HTMLButtonElement>('button.chat-mute');
    expect(button).not.toBeNull();
    return button!;
  }

  function status(): HTMLElement | null {
    return element.querySelector<HTMLElement>('[role="status"]');
  }

  function setMuted(muted: boolean): void {
    fixture.componentRef.setInput('muted', muted);
    fixture.detectChanges();
  }

  it('is a native button the keyboard reaches and activates on its own', () => {
    const button = control();

    expect(button.tagName).toBe('BUTTON');
    expect(button.type).toBe('button');
    expect(button.disabled).toBe(false);
    expect(button.tabIndex).not.toBe(-1);
  });

  it('shows the icon alone, with no visible text', () => {
    expect(control().textContent?.trim()).toBe('');
    expect(control().querySelector('svg')).not.toBeNull();
    expect(control().querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('names the action it performs, and repeats it as the tooltip', () => {
    expect(control().getAttribute('aria-label')).toBe('Silenciar chat');
    expect(control().getAttribute('title')).toBe('Silenciar chat');

    setMuted(true);

    expect(control().getAttribute('aria-label')).toBe('Activar el sonido del chat');
    expect(control().getAttribute('title')).toBe('Activar el sonido del chat');
  });

  it('exposes the state as a pressed toggle', () => {
    expect(control().getAttribute('aria-pressed')).toBe('false');

    setMuted(true);

    expect(control().getAttribute('aria-pressed')).toBe('true');
  });

  it('swaps the icon with the state, so it is not told by colour alone', () => {
    expect(control().querySelector('[data-icon="active"]')).not.toBeNull();
    expect(control().querySelector('[data-icon="muted"]')).toBeNull();

    setMuted(true);

    expect(control().querySelector('[data-icon="muted"]')).not.toBeNull();
    expect(control().querySelector('[data-icon="active"]')).toBeNull();
  });

  it('marks the silenced button so the fill follows the state', () => {
    expect(control().classList.contains('chat-mute-on')).toBe(false);

    setMuted(true);

    expect(control().classList.contains('chat-mute-on')).toBe(true);
  });

  it('announces the state out of sight, so nothing is written on screen', () => {
    const region = status();

    expect(region?.textContent?.trim()).toBe('Chat con avisos');
    expect(region?.classList.contains('chat-mute-sr')).toBe(true);
    expect(element.textContent?.trim()).toBe('Chat con avisos');

    setMuted(true);

    expect(status()?.textContent?.trim()).toBe('Chat silenciado');
  });

  it('asks for the opposite state when it is pressed', () => {
    const emitted = vi.fn();
    fixture.componentInstance.mutedChange.subscribe(emitted);

    control().click();
    fixture.detectChanges();

    expect(emitted).toHaveBeenCalledTimes(1);
    expect(emitted).toHaveBeenCalledWith(true);
  });

  it('asks for the alerts back when it is pressed while silenced', () => {
    setMuted(true);
    const emitted = vi.fn();
    fixture.componentInstance.mutedChange.subscribe(emitted);

    control().click();
    fixture.detectChanges();

    expect(emitted).toHaveBeenCalledWith(false);
  });

  it('blocks a second change while the first one is in flight', () => {
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();
    const emitted = vi.fn();
    fixture.componentInstance.mutedChange.subscribe(emitted);

    control().click();
    fixture.detectChanges();

    expect(control().disabled).toBe(true);
    expect(emitted).not.toHaveBeenCalled();
  });
});
