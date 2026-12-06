import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { describe, expect, it, vi } from 'vitest';

import { GenericAvatar } from '@2026-p4-fe/ui';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { NoteTile } from '../../data-access/notes.models';
import { NotesStripComponent } from './notes-strip.component';

const tiles: readonly NoteTile[] = [
  { authorId: 'own', name: 'Ana Pérez', own: true, avatarUrl: '/auth-photo', note: null },
  {
    authorId: 'peer',
    name: 'Lee Gómez',
    own: false,
    note: {
      id: 'note',
      authorId: 'peer',
      text: 'A full note with emoji 👩🏽‍💻',
      createdAt: '',
      expiresAt: '',
    },
  },
];

describe('NotesStripComponent', () => {
  function setup(english = false): {
    fixture: ComponentFixture<NotesStripComponent>;
    element: HTMLElement;
  } {
    TestBed.configureTestingModule({
      imports: [NotesStripComponent],
      providers: [english ? provideEnglishI18n() : provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(NotesStripComponent);
    fixture.componentRef.setInput('tiles', tiles);
    fixture.detectChanges();
    return { fixture, element: fixture.nativeElement as HTMLElement };
  }

  it('renders the own slot first, existing auth avatar and readable peer names/previews', () => {
    const { fixture, element } = setup();
    const avatars = fixture.debugElement
      .queryAll(By.directive(GenericAvatar))
      .map(avatar => avatar.componentInstance as GenericAvatar);
    expect(avatars.map(avatar => avatar.name())).toEqual(['Ana Pérez', 'Lee Gómez']);
    expect(avatars[0].src()).toBe('/auth-photo');
    expect(avatars[1].src()).toBeUndefined();
    expect(avatars.map(avatar => avatar.size())).toEqual(['md', 'md']);
    const buttons = element.querySelectorAll<HTMLButtonElement>('button[data-note-author]');
    expect(buttons[0].getAttribute('aria-label')).toContain('Crear');
    expect(buttons[1].textContent).toContain('A full note with emoji 👩🏽‍💻');
    expect(buttons[1].querySelector('.note-name')?.textContent).toBe('Lee');
    expect(buttons[1].getAttribute('aria-label')).toContain('Lee Gómez');
  });

  it('emits keyboard-native actions and describes the selected inline viewer', () => {
    const { fixture, element } = setup();
    const selected = vi.fn();
    fixture.componentInstance.selectNote.subscribe(selected);
    fixture.componentRef.setInput('selectedAuthorId', 'peer');
    fixture.detectChanges();
    const button = element.querySelector<HTMLButtonElement>('[data-note-author="peer"]')!;
    button.click();
    expect(selected).toHaveBeenCalledWith('peer');
    expect(button.getAttribute('aria-expanded')).toBe('true');
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();
    expect(button.disabled).toBe(true);
  });

  it.each(['Hi', 'e\u0301'.repeat(30), '🇦🇷'.repeat(40), '👨‍👩‍👧‍👦'.repeat(80), 'x'.repeat(80)])(
    'uses one fixed tile and bubble layout for the placeholder, short text and %s',
    text => {
      const { fixture, element } = setup();
      fixture.componentRef.setInput('ownEmpty', true);
      fixture.componentRef.setInput('tiles', [
        tiles[0],
        { ...tiles[1], authorId: 'short', note: { ...tiles[1].note!, text: 'Hi' } },
        { ...tiles[1], note: { ...tiles[1].note!, text } },
      ]);
      fixture.detectChanges();
      expect(styleValue(element, '--note-tile-width')).toBe('calc(var(--space-6) * 2.35)');
      expect(styleValue(element, '--note-tile-height')).toBe('calc(var(--space-6) * 2.85)');
      expect(styleValue(element, '--note-bubble-height')).toBe('calc(var(--space-6) * 1.15)');
      for (const tile of element.querySelectorAll('.note-tile')) {
        expect(tile.className).not.toMatch(/note-size-/);
        expect(styleValue(tile.parentElement!, 'flex')).toBe('0 0 var(--note-tile-width)');
        expect(styleValue(tile, 'width')).toBe('var(--note-tile-width)');
        expect(styleValue(tile, 'height')).toBe('var(--note-tile-height)');
        expect(styleValue(tile, 'box-sizing')).toBe('border-box');
        const preview = tile.querySelector('.note-preview')!;
        expect(styleValue(preview, 'width')).toBe('100%');
        expect(styleValue(preview, 'height')).toBe('var(--note-bubble-height)');
        expect(styleValue(preview, 'min-height')).toBe('');
        expect(styleValue(preview, 'box-sizing')).toBe('border-box');
        expect(styleValue(preview, 'flex-shrink')).toBe('0');
        expect(styleValue(preview, 'align-items')).toBe('center');
        expect(styleValue(preview, 'font-size')).toBe('var(--fs-micro)');
      }
      expect(
        element.querySelector('[data-note-author="peer"] .note-preview')?.textContent,
      ).toContain(text);
    },
  );

  it('keeps the same avatar size, overlap and author baseline for every content length', () => {
    const { fixture, element } = setup();
    fixture.componentRef.setInput('tiles', [
      tiles[0],
      { ...tiles[1], authorId: 'short', note: { ...tiles[1].note!, text: 'Hi' } },
      { ...tiles[1], note: { ...tiles[1].note!, text: 'x'.repeat(80) } },
    ]);
    fixture.detectChanges();
    expect(styleValue(element, '--note-overlap')).toBe('calc(var(--space-1) * 0.15)');
    const avatars = fixture.debugElement.queryAll(By.directive(GenericAvatar));
    expect(avatars.map(avatar => (avatar.componentInstance as GenericAvatar).size())).toEqual([
      'md',
      'md',
      'md',
    ]);
    for (const tile of element.querySelectorAll('.note-tile')) {
      expect(styleValue(tile, 'justify-content')).toBe('flex-start');
      expect(styleValue(tile, 'align-items')).toBe('center');
      expect(styleValue(tile, 'gap')).toBe('0');
      const avatar = tile.querySelector('.note-avatar')!;
      expect(styleValue(avatar, 'margin-block-start')).toBe('calc(var(--note-overlap) * -1)');
      expect(styleValue(avatar, 'flex-shrink')).toBe('0');
      const name = tile.querySelector('.note-name')!;
      expect(styleValue(name, 'line-height')).toBe('1.25');
      expect(styleValue(name, 'margin-block-start')).toBe('var(--space-1)');
      expect(styleValue(name, 'flex-shrink')).toBe('0');
      expect(styleValue(name, 'white-space')).toBe('nowrap');
    }
  });

  it('does not change fixed layout rules when selecting a note or publishing into the own slot', () => {
    const { fixture, element } = setup();
    const own = element.querySelector('[data-note-author="own"]')!;
    const peer = element.querySelector('[data-note-author="peer"]')!;
    const layout = (tile: Element): string[] => [
      styleValue(tile, 'width'),
      styleValue(tile, 'height'),
      styleValue(tile.querySelector('.note-preview')!, 'height'),
      styleValue(tile.querySelector('.note-avatar')!, 'margin-block-start'),
      styleValue(tile.querySelector('.note-name')!, 'line-height'),
    ];
    const initial = layout(own);
    expect(initial[1]).toBe('var(--note-tile-height)');
    fixture.componentRef.setInput('ownEmpty', true);
    fixture.componentRef.setInput('selectedAuthorId', 'peer');
    fixture.detectChanges();
    expect(peer.getAttribute('aria-expanded')).toBe('true');
    expect(layout(peer)).toEqual(initial);
    expect(layout(own)).toEqual(initial);
    fixture.componentRef.setInput('tiles', [
      { ...tiles[0], note: { ...tiles[1].note!, authorId: 'own', text: '漢'.repeat(80) } },
      tiles[1],
    ]);
    fixture.componentRef.setInput('selectedAuthorId', 'own');
    fixture.detectChanges();
    expect(element.querySelector('[data-note-author="own"]')).toBe(own);
    expect(own.getAttribute('aria-expanded')).toBe('true');
    expect(layout(own)).toEqual(initial);
  });

  it('contains non-shrinking spaced tiles in a scroll track constrained to the available width', () => {
    const { element } = setup();
    const track = element.querySelector('.notes-track')!;
    expect(styleValue(element, 'max-width')).toBe('100%');
    expect(styleValue(element, 'min-width')).toBe('0');
    expect(styleValue(track, 'box-sizing')).toBe('border-box');
    expect(styleValue(track, 'width')).toBe('100%');
    expect(styleValue(track, 'max-width')).toBe('100%');
    expect(styleValue(track, 'flex-wrap')).toBe('nowrap');
    expect(styleValue(track, 'overflow-x')).toBe('auto');
    expect(styleValue(track, 'gap')).toBe('calc(var(--space-1) * 0.7)');
    const tile = track.querySelector('.note-tile')!;
    expect(styleValue(tile.parentElement!, 'min-width')).toBe('0');
    expect(styleValue(tile, 'position')).not.toBe('absolute');
    expect(styleValue(tile, 'transform')).toBe('');
  });

  it('keeps confirmed tiles while exposing partial and retryable error states', () => {
    const { fixture, element } = setup();
    const retry = vi.fn();
    fixture.componentInstance.retry.subscribe(retry);
    fixture.componentRef.setInput('partial', true);
    fixture.componentRef.setInput('readError', 'chat.notes.errors.unavailable');
    fixture.detectChanges();
    expect(element.textContent).toContain('Las notas no están disponibles');
    expect(element.textContent).not.toContain('chat.notes.');
    expect(fixture.debugElement.queryAll(By.directive(GenericAvatar))).toHaveLength(2);
    element.querySelector<HTMLButtonElement>('[data-notes-retry]')!.click();
    expect(retry).toHaveBeenCalledOnce();
  });

  function styleValue(element: Element, property: string): string {
    return (
      Array.from(document.styleSheets)
        .flatMap(sheet => Array.from(sheet.cssRules))
        .filter((rule): rule is CSSStyleRule => rule instanceof CSSStyleRule)
        .filter(rule => element.matches(rule.selectorText))
        .map(rule => rule.style.getPropertyValue(property))
        .filter(Boolean)
        .at(-1) ?? ''
    )
      .replace(/\s*\*\s*/g, ' * ')
      .replace(/\b0px\b/g, '0');
  }

  it('uses three compact wrapped lines and the same font for own and external notes', () => {
    const { fixture, element } = setup();
    fixture.componentRef.setInput('tiles', [
      { ...tiles[0], note: { ...tiles[1].note!, authorId: 'own', text: 'Short' } },
      tiles[1],
    ]);
    fixture.detectChanges();
    const previews = Array.from(element.querySelectorAll('.note-preview'));
    expect(previews).toHaveLength(2);
    expect(previews.map(preview => styleValue(preview, 'font-size'))).toEqual([
      'var(--fs-micro)',
      'var(--fs-micro)',
    ]);
    expect(previews.map(preview => styleValue(preview, 'line-height'))).toEqual(['1.15', '1.15']);
    const text = element.querySelector('.note-preview-text')!;
    expect(styleValue(text, '-webkit-line-clamp')).toBe('2');
    expect(styleValue(text, 'overflow-wrap')).toBe('anywhere');
    expect(styleValue(text, 'overflow')).toBe('hidden');
    expect(styleValue(previews[0], 'padding')).toBe('0.2rem 0.4rem');
    expect(styleValue(element.querySelector('.note-tile')!, 'min-height')).toBe(
      'calc(var(--space-3) * 4 - var(--space-1))',
    );
  });

  it('emits each native pointer or keyboard activation immediately', () => {
    const { fixture, element } = setup();
    const selected = vi.fn();
    fixture.componentInstance.selectNote.subscribe(selected);
    const button = element.querySelector<HTMLButtonElement>('[data-note-author="peer"]')!;
    button.dispatchEvent(new PointerEvent('click', { pointerType: 'mouse', detail: 1 }));
    expect(selected).toHaveBeenCalledExactlyOnceWith('peer');
    button.click();
    expect(selected).toHaveBeenCalledTimes(2);
    button.dispatchEvent(new PointerEvent('click', { pointerType: 'touch' }));
    expect(selected).toHaveBeenCalledTimes(3);
  });

  it('keeps the own create action immediate', () => {
    const { fixture, element } = setup();
    const selected = vi.fn();
    fixture.componentInstance.selectNote.subscribe(selected);
    const button = element.querySelector<HTMLButtonElement>('[data-note-author="own"]')!;
    button.click();
    expect(selected).toHaveBeenCalledExactlyOnceWith('own');
  });

  it.each([false, true])('uses a translated lighter own placeholder (English: %s)', english => {
    const { fixture, element } = setup(english);
    fixture.componentRef.setInput('ownEmpty', true);
    fixture.detectChanges();
    const own = element.querySelector<HTMLButtonElement>('[data-note-author="own"]')!;
    const preview = own.querySelector('.note-preview')!;
    expect(preview.textContent?.trim()).toBe(english ? 'Your note...' : 'Tu nota...');
    expect(preview.classList.contains('note-placeholder')).toBe(true);
    expect(styleValue(preview, 'color')).toBe('var(--note-bubble-ink)');
    expect(styleValue(preview, 'background')).toBe('var(--note-bubble-empty)');
    expect(styleValue(preview, 'border-style')).toBe('');
    expect(styleValue(preview, 'font-size')).toBe('var(--fs-micro)');
    expect(own.disabled).toBe(false);
    expect(own.tabIndex).toBe(0);
    expect(own.getAttribute('aria-label')).toContain(
      english ? 'Create your note' : 'Crear tu nota',
    );
    const selected = vi.fn();
    fixture.componentInstance.selectNote.subscribe(selected);
    own.focus();
    expect(document.activeElement).toBe(own);
    own.click();
    own.dispatchEvent(new PointerEvent('click', { pointerType: 'touch' }));
    expect(selected.mock.calls).toEqual([['own'], ['own']]);
    const external = element.querySelector('[data-note-author="peer"] .note-preview')!;
    expect(external.classList.contains('note-placeholder')).toBe(false);
    expect(styleValue(external, 'color')).toBe('var(--note-bubble-ink)');
  });

  it('does not mute a published own note or show an empty placeholder without confirmed absence', () => {
    const { fixture, element } = setup();
    const own = (): Element => element.querySelector('[data-note-author="own"] .note-preview')!;
    expect(own().textContent?.trim()).toBe('');
    expect(own().classList.contains('note-placeholder')).toBe(false);
    fixture.componentRef.setInput('ownEmpty', true);
    fixture.componentRef.setInput('tiles', [
      { ...tiles[0], note: { ...tiles[1].note!, authorId: 'own', text: 'Active note' } },
      tiles[1],
    ]);
    fixture.detectChanges();
    expect(own().textContent?.trim()).toBe('Active note');
    expect(own().classList.contains('note-placeholder')).toBe(false);
    expect(styleValue(own(), 'color')).toBe('var(--note-bubble-ink)');
  });

  it('keeps English accessible labels without helper copy, counters, lifetime labels or self captions', () => {
    const { element } = setup(true);
    expect(element.querySelector('section')?.getAttribute('aria-label')).toBe('Notes');
    expect(element.textContent).not.toMatch(/Select a course|shown:|24 h|\bYou\b|verified|Notes/);
    expect(element.querySelector('.note-name')?.textContent).toBe('Ana');
    expect(element.textContent).not.toContain('chat.notes.');
  });

  it('offers an explicit retry for partial visibility without requiring a read failure', () => {
    const { fixture, element } = setup();
    const retry = vi.fn();
    fixture.componentInstance.retry.subscribe(retry);
    fixture.componentRef.setInput('partial', true);
    fixture.detectChanges();
    const button = element.querySelector<HTMLButtonElement>('[data-notes-retry]');
    expect(button).not.toBeNull();
    button?.click();
    expect(retry).toHaveBeenCalledOnce();
  });

  it('loads near the right edge, guards loading/errors/end and keeps the track and earlier tiles', () => {
    const { fixture, element } = setup();
    fixture.componentRef.setInput('hasMore', true);
    fixture.detectChanges();
    const more = vi.fn();
    fixture.componentInstance.loadMore.subscribe(more);
    const track = element.querySelector<HTMLElement>('.notes-track')!;
    const first = track.querySelector('button');
    Object.defineProperties(track, {
      clientWidth: { value: 300 },
      scrollWidth: { value: 1000 },
      scrollLeft: { value: 520, writable: true },
    });
    track.dispatchEvent(new Event('scroll'));
    expect(more).not.toHaveBeenCalled();
    track.scrollLeft = 610;
    track.dispatchEvent(new Event('scroll'));
    expect(more).toHaveBeenCalledOnce();
    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();
    track.dispatchEvent(new Event('scroll'));
    expect(more).toHaveBeenCalledOnce();
    expect(track.querySelector('generic-spinner')).not.toBeNull();
    fixture.componentRef.setInput('loading', false);
    fixture.componentRef.setInput('tiles', [...tiles, { ...tiles[1], authorId: 'next' }]);
    fixture.detectChanges();
    expect(element.querySelector('.notes-track')).toBe(track);
    expect(track.querySelector('button')).toBe(first);
    expect(track.scrollLeft).toBe(610);
    fixture.componentRef.setInput('readError', 'chat.notes.errors.generic');
    fixture.detectChanges();
    track.dispatchEvent(new Event('scroll'));
    expect(more).toHaveBeenCalledOnce();
    fixture.componentRef.setInput('readError', null);
    fixture.componentRef.setInput('hasMore', false);
    fixture.detectChanges();
    track.dispatchEvent(new Event('scroll'));
    expect(more).toHaveBeenCalledOnce();
  });

  it('offers a named keyboard/touch load action even without a horizontal scrollbar', () => {
    const { fixture, element } = setup(true);
    fixture.componentRef.setInput('hasMore', true);
    fixture.detectChanges();
    const more = vi.fn();
    fixture.componentInstance.loadMore.subscribe(more);
    const button = element.querySelector<HTMLButtonElement>('[data-notes-more]')!;
    expect(button.getAttribute('aria-label')).toBe('Load more notes');
    button.click();
    expect(more).toHaveBeenCalledOnce();
    expect(element.textContent).not.toContain('chat.notes.');
  });
});
