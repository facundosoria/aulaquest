import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericListItem } from './list-item';
import { GenericRadioList } from './radio-list';

@Component({
  imports: [GenericListItem, GenericRadioList],
  template: `
    <div genericRadioList aria-label="Tipo">
      @for (type of types; track type) {
        <generic-list-item
          [title]="type"
          clickable
          [selected]="pick() === type"
          (itemClick)="pick.set(type)"
        >
          <button trailing type="button">Info</button>
        </generic-list-item>
      }
    </div>
  `,
})
class Host {
  types = ['a', 'b', 'c'];
  pick = signal<string | null>(null);
}

function setup() {
  const fixture = TestBed.createComponent(Host);
  fixture.detectChanges();
  const group = fixture.nativeElement.querySelector('[genericRadioList]') as HTMLElement;
  const radios = () => Array.from(group.querySelectorAll<HTMLElement>('[role="radio"]'));
  const press = (el: Element, key: string, init: KeyboardEventInit = {}) => {
    el.dispatchEvent(
      new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init }),
    );
    fixture.detectChanges();
  };
  return { fixture, group, radios, press };
}

@Component({
  imports: [GenericListItem, GenericRadioList],
  template: `
    <div genericRadioList aria-label="Tipo">
      <generic-list-item
        title="a"
        clickable
        [selected]="pick() === 'a'"
        (itemClick)="pick.set('a')"
      />
      <generic-list-item title="link" href="/x" [selected]="false" />
      <generic-list-item title="plain" [selected]="false" />
      <generic-list-item
        title="b"
        clickable
        [selected]="pick() === 'b'"
        (itemClick)="pick.set('b')"
      />
    </div>
  `,
})
class MixedHost {
  pick = signal<string | null>(null);
}

describe('GenericRadioList with link and plain rows', () => {
  function setupMixed() {
    const fixture = TestBed.createComponent(MixedHost);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const radios = () => Array.from(el.querySelectorAll<HTMLElement>('[role="radio"]'));
    const press = (target: Element, key: string) => {
      target.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
      fixture.detectChanges();
    };
    return { fixture, el, radios, press };
  }

  it('only exposes the clickable rows as radios', () => {
    const { radios } = setupMixed();
    expect(radios().length).toBe(2);
    expect(radios().map(r => r.tabIndex)).toEqual([0, -1]);
  });

  it('skips link and plain rows with the arrow keys and never navigates', () => {
    const { fixture, el, radios, press } = setupMixed();
    radios()[0].focus();
    press(radios()[0], 'ArrowDown');
    expect(fixture.componentInstance.pick()).toBe('b');
    expect(document.activeElement).toBe(radios()[1]);
    expect(el.querySelector('a')!.getAttribute('role')).toBeNull();
  });

  it('ignores the keys pressed on a link row', () => {
    const { fixture, el, press } = setupMixed();
    press(el.querySelector('a')!, 'ArrowDown');
    expect(fixture.componentInstance.pick()).toBeNull();
  });
});

describe('GenericRadioList', () => {
  it('makes the container a radiogroup of radio rows', () => {
    const { group, radios } = setup();
    expect(group.getAttribute('role')).toBe('radiogroup');
    expect(radios().map(r => r.getAttribute('aria-checked'))).toEqual(['false', 'false', 'false']);
  });

  it('gives the first row the tab stop when nothing is chosen', () => {
    const { radios } = setup();
    expect(radios().map(r => r.tabIndex)).toEqual([0, -1, -1]);
  });

  it('moves the tab stop to the chosen row', () => {
    const { fixture, radios } = setup();
    fixture.componentInstance.pick.set('c');
    fixture.detectChanges();
    expect(radios().map(r => r.tabIndex)).toEqual([-1, -1, 0]);
  });

  it('moves, focuses and chooses the next row with the arrow keys, wrapping at the ends', () => {
    const { fixture, radios, press } = setup();
    radios()[0].focus();
    press(radios()[0], 'ArrowDown');
    expect(fixture.componentInstance.pick()).toBe('b');
    expect(document.activeElement).toBe(radios()[1]);
    expect(radios()[1].getAttribute('aria-checked')).toBe('true');

    press(radios()[1], 'ArrowRight');
    press(radios()[2], 'ArrowDown');
    expect(fixture.componentInstance.pick()).toBe('a');

    press(radios()[0], 'ArrowUp');
    expect(fixture.componentInstance.pick()).toBe('c');
    expect(document.activeElement).toBe(radios()[2]);
  });

  it('jumps to the ends with Home and End', () => {
    const { fixture, radios, press } = setup();
    press(radios()[0], 'End');
    expect(fixture.componentInstance.pick()).toBe('c');
    press(radios()[2], 'Home');
    expect(fixture.componentInstance.pick()).toBe('a');
  });

  it('chooses the first row with Home and the last with End when nothing is chosen yet', () => {
    const { fixture, radios, press } = setup();
    radios()[0].focus();
    press(radios()[0], 'Home');
    expect(fixture.componentInstance.pick()).toBe('a');

    fixture.componentInstance.pick.set(null);
    fixture.detectChanges();
    radios()[2].focus();
    press(radios()[2], 'End');
    expect(fixture.componentInstance.pick()).toBe('c');
  });

  it('does not emit again when the end row is already chosen', () => {
    const { fixture, radios, press } = setup();
    fixture.componentInstance.pick.set('a');
    fixture.detectChanges();
    const set = vi.spyOn(fixture.componentInstance.pick, 'set');
    press(radios()[0], 'Home');
    expect(set).not.toHaveBeenCalled();
  });

  it('prevents the page scroll on a handled key and ignores the other keys', () => {
    const { fixture, radios, press } = setup();
    const arrow = new KeyboardEvent('keydown', {
      key: 'ArrowDown',
      bubbles: true,
      cancelable: true,
    });
    radios()[0].dispatchEvent(arrow);
    expect(arrow.defaultPrevented).toBe(true);

    const before = fixture.componentInstance.pick();
    press(radios()[0], 'a');
    press(radios()[0], 'ArrowDown', { shiftKey: true });
    expect(fixture.componentInstance.pick()).toBe(before);
  });

  it('does not take the arrow keys of a control in the trailing content', () => {
    const { fixture, group, press } = setup();
    const trailing = group.querySelector('button[trailing]')!;
    const arrow = new KeyboardEvent('keydown', {
      key: 'ArrowDown',
      bubbles: true,
      cancelable: true,
    });
    trailing.dispatchEvent(arrow);
    expect(arrow.defaultPrevented).toBe(false);
    press(trailing, 'ArrowDown');
    expect(fixture.componentInstance.pick()).toBeNull();
  });
});
