import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { PrerequisiteJumpService } from './prerequisite-jump.service';

describe('PrerequisiteJumpService', () => {
  let service: PrerequisiteJumpService;
  let host: HTMLElement;
  // jsdom has no scrollIntoView, and other specs leave their own copy on HTMLElement.prototype,
  // which shadows the one on Element.prototype: the spy goes on both and each is put back.
  const prototypes = [Element.prototype, HTMLElement.prototype];
  let saved: (PropertyDescriptor | undefined)[];

  beforeEach(() => {
    vi.useFakeTimers();
    saved = prototypes.map(proto => Object.getOwnPropertyDescriptor(proto, 'scrollIntoView'));
    for (const proto of prototypes) {
      Object.defineProperty(proto, 'scrollIntoView', {
        configurable: true,
        writable: true,
        value: vi.fn(),
      });
    }
    host = document.createElement('div');
    document.body.appendChild(host);
    service = TestBed.inject(PrerequisiteJumpService);
  });

  afterEach(() => {
    host.remove();
    vi.useRealTimers();
    prototypes.forEach((proto, index) => {
      const descriptor = saved[index];
      if (descriptor) Object.defineProperty(proto, 'scrollIntoView', descriptor);
      else delete (proto as { scrollIntoView?: unknown }).scrollIntoView;
    });
  });

  function row(id: string, control = true): HTMLElement {
    const li = document.createElement('li');
    li.id = id;
    li.tabIndex = -1;
    if (control) li.appendChild(document.createElement('button'));
    host.appendChild(li);
    return li;
  }

  it('scrolls to the row, marks only it for a moment and focuses its control', () => {
    const first = row('target');
    const other = row('other');
    other.setAttribute('data-jump', 'true');

    service.go(['Unidad 1'], 'target');

    expect(first.scrollIntoView).toHaveBeenCalled();
    expect(first.getAttribute('data-jump')).toBe('true');
    expect(other.hasAttribute('data-jump')).toBe(false);
    expect(document.activeElement).toBe(first.querySelector('button'));
    vi.advanceTimersByTime(2600);
    expect(first.hasAttribute('data-jump')).toBe(false);
  });

  it('focuses the row itself when it has no control, like a blocked row', () => {
    const blocked = row('blocked', false);

    service.go(['Unidad 1'], 'blocked');

    expect(document.activeElement).toBe(blocked);
  });

  it('opens a folded unit and lands on the row once it renders', () => {
    const card = document.createElement('article');
    card.dataset['sectionTitle'] = 'Unidad 1';
    const details = document.createElement('details');
    details.className = 'section-disclosure';
    const summary = document.createElement('summary');
    // jsdom opens the <details> itself when its summary is clicked, like a browser does.
    summary.addEventListener('click', () => {
      row('late');
    });
    details.appendChild(summary);
    card.appendChild(details);
    host.appendChild(card);

    service.go(['Unidad 1'], 'late');
    vi.runOnlyPendingTimers();

    expect(details.open).toBe(true);
    expect(document.getElementById('late')?.getAttribute('data-jump')).toBe('true');
  });

  it('reports the focus it moves, so the caller does not mark prerequisites for it', () => {
    const li = row('target');
    let seen = false;
    li.querySelector('button')?.addEventListener('focus', () => (seen = service.isMovingFocus));

    service.go(['Unidad 1'], 'target');

    expect(seen).toBe(true);
    expect(service.isMovingFocus).toBe(false);
  });
});
