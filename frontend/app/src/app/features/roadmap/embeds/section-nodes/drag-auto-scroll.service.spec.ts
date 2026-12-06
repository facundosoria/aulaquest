import { DOCUMENT } from '@angular/common';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { DragAutoScrollService } from './drag-auto-scroll.service';

describe('DragAutoScrollService', () => {
  const mounted: HTMLElement[] = [];

  afterEach(() => {
    mounted.forEach(element => element.remove());
    mounted.length = 0;
    vi.restoreAllMocks();
    TestBed.resetTestingModule();
  });

  it('scrolls an editor list before the pointer reaches its lower edge and restores its styles', () => {
    TestBed.configureTestingModule({ providers: [DragAutoScrollService] });
    const document = TestBed.inject(DOCUMENT);
    const service = TestBed.inject(DragAutoScrollService);
    const host = document.createElement('app-roadmap-section-nodes');
    const scroller = document.createElement('div');
    scroller.style.overflowY = 'auto';
    scroller.className = 'node-list';
    const list = document.createElement('ul');
    const row = document.createElement('li');
    row.draggable = true;
    list.append(row);
    scroller.append(list);
    host.append(scroller);
    document.body.append(host);
    mounted.push(host);
    Object.defineProperties(scroller, {
      clientHeight: { configurable: true, value: 500 },
      scrollHeight: { configurable: true, value: 1500 },
    });
    vi.spyOn(scroller, 'getBoundingClientRect').mockReturnValue({
      top: 0,
      bottom: 500,
      left: 0,
      right: 300,
      width: 300,
      height: 500,
      x: 0,
      y: 0,
      toJSON: () => ({}),
    });
    const frames: FrameRequestCallback[] = [];
    vi.spyOn(window, 'requestAnimationFrame').mockImplementation(callback => frames.push(callback));
    vi.spyOn(window, 'cancelAnimationFrame').mockImplementation(() => undefined);
    service.listen(host);

    row.dispatchEvent(new Event('dragstart', { bubbles: true }));
    expect(frames).toHaveLength(1);
    expect(scroller.style.overflowY).toBe('hidden');
    document.dispatchEvent(new MouseEvent('dragover', { clientX: 100, clientY: 400 }));
    frames.shift()?.(0);
    frames.shift()?.(16);

    expect(scroller.scrollTop).toBeGreaterThan(0);
    document.dispatchEvent(new Event('dragend'));
    expect(scroller.style.overflowY).toBe('auto');
  });

  it('ignores drags outside this editor', () => {
    TestBed.configureTestingModule({ providers: [DragAutoScrollService] });
    const document = TestBed.inject(DOCUMENT);
    const service = TestBed.inject(DragAutoScrollService);
    const host = document.createElement('app-roadmap-section-nodes');
    const outside = document.createElement('li');
    outside.draggable = true;
    document.body.append(host, outside);
    mounted.push(host, outside);
    const frame = vi.spyOn(window, 'requestAnimationFrame');
    service.listen(host);

    outside.dispatchEvent(new Event('dragstart', { bubbles: true }));

    expect(frame).not.toHaveBeenCalled();
  });
});
