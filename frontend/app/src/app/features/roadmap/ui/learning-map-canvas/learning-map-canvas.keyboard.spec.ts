import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  LearningMapCanvasComponent,
  type LearningMapConnectionRequest,
} from './learning-map-canvas.component';

describe('LearningMapCanvasComponent keyboard connections', () => {
  afterEach(() => TestBed.resetTestingModule());

  function setup(): {
    host: HTMLElement;
    requests: LearningMapConnectionRequest[];
    render: () => void;
  } {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(LearningMapCanvasComponent);
    fixture.componentRef.setInput('units', [
      {
        id: 'section',
        name: 'Section',
        icon: '',
        accent: 'primary',
        nodes: [
          {
            id: 'a',
            name: 'A',
            typeLabel: '',
            glyph: 'quiz',
            landmark: false,
            optional: false,
            summary: '',
            draft: false,
          },
          {
            id: 'b',
            name: 'B',
            typeLabel: '',
            glyph: 'quiz',
            landmark: false,
            optional: false,
            summary: '',
            draft: false,
          },
        ],
      },
    ]);
    fixture.componentRef.setInput(
      'validateConnection',
      (_source: unknown, target: { id: string }) =>
        target.id === 'b' ? { allowed: false, reason: 'Blocked' } : { allowed: true, reason: '' },
    );
    const requests: LearningMapConnectionRequest[] = [];
    fixture.componentInstance.connectRequested.subscribe(request => requests.push(request));
    fixture.detectChanges();
    document.body.appendChild(fixture.nativeElement);
    return {
      host: fixture.nativeElement as HTMLElement,
      requests,
      render: () => fixture.detectChanges(),
    };
  }

  function key(element: Element, value: string, options: KeyboardEventInit = {}): KeyboardEvent {
    const event = new KeyboardEvent('keydown', {
      key: value,
      bubbles: true,
      cancelable: true,
      ...options,
    });
    element.dispatchEvent(event);
    return event;
  }

  it('connects a section to a node with C, Tab and Enter', () => {
    const { host, requests, render } = setup();
    const section = host.querySelector<HTMLElement>('[data-section="section"]')!;
    const a = host.querySelector<HTMLElement>('[data-node="a"]')!;
    section.focus();
    key(section, 'c');
    key(section, 'Tab');
    render();
    expect(document.activeElement).toBe(a);
    expect(a.getAttribute('data-drop')).toBe('valid');
    key(a, 'Enter');
    expect(requests).toEqual([
      { sourceId: 'section', sourceKind: 'section', targetId: 'a', targetKind: 'node' },
    ]);
  });

  it('announces a refused target and Escape returns focus to the source', () => {
    const { host, requests, render } = setup();
    const a = host.querySelector<HTMLElement>('[data-node="a"]')!;
    const b = host.querySelector<HTMLElement>('[data-node="b"]')!;
    a.focus();
    key(a, 'C');
    key(a, 'ArrowRight');
    render();
    expect(b.getAttribute('data-drop')).toBe('invalid');
    expect(host.querySelector('p[aria-live]')?.textContent).toContain('Blocked');
    key(b, 'Enter');
    expect(requests).toEqual([]);
    key(b, 'Escape');
    expect(document.activeElement).toBe(a);
  });

  it('does not intercept modified shortcuts or editable fields', () => {
    const { host } = setup();
    const a = host.querySelector<HTMLElement>('[data-node="a"]')!;
    expect(key(a, 'c', { ctrlKey: true }).defaultPrevented).toBe(false);
    const input = document.createElement('input');
    host.querySelector('.viewport')!.appendChild(input);
    expect(key(input, 'c').defaultPrevented).toBe(false);
    expect(key(input, '+').defaultPrevented).toBe(false);
  });
});
