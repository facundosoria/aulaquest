import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { expect, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import { MarkContentReadComponent } from './mark-content-read.component';

describe('MarkContentReadComponent', () => {
  it('gates the reading action on the capability and reacts to changes', () => {
    const allowed = signal(false);
    const markContentRead = vi.fn();
    const ensureOpen = vi.fn();
    TestBed.configureTestingModule({
      imports: [MarkContentReadComponent],
      providers: [
        provideFakeI18n(),
        { provide: PermissionsService, useValue: { can: (): boolean => allowed() } },
        {
          provide: RoadmapStore,
          useValue: {
            sections: signal([{ activities: [{ id: 'node-1', contentId: 'content-1' }] }]),
            completedNodeIds: signal(new Set<string>()),
            ensureOpen,
            markContentRead,
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(MarkContentReadComponent);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('contentId', 'content-1');
    fixture.detectChanges();
    expect(fixture.componentInstance.nodes()).toEqual([]);
    expect(ensureOpen).not.toHaveBeenCalled();

    allowed.set(true);
    fixture.detectChanges();
    expect(fixture.componentInstance.pendingIds()).toEqual(['node-1']);
    expect(ensureOpen).toHaveBeenCalledWith('cohort-1');
    fixture.componentInstance.markRead();
    expect(markContentRead).toHaveBeenCalledWith(
      'node-1',
      expect.any(Function),
      expect.any(Function),
    );

    allowed.set(false);
    fixture.detectChanges();
    expect(fixture.componentInstance.nodes()).toEqual([]);
  });
  it('prevents duplicate requests and re-enables the button after success or failure', () => {
    const callbacks: { ok: () => void; error: () => void }[] = [];
    const markContentRead = vi.fn((_id: string, ok: () => void, error: () => void) => {
      callbacks.push({ ok, error });
    });
    TestBed.configureTestingModule({
      imports: [MarkContentReadComponent],
      providers: [
        provideFakeI18n(),
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
        {
          provide: RoadmapStore,
          useValue: {
            sections: signal([{ activities: [{ id: 'node-1', contentId: 'content-1' }] }]),
            completedNodeIds: signal(new Set<string>()),
            ensureOpen: vi.fn(),
            markContentRead,
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(MarkContentReadComponent);
    fixture.componentRef.setInput('contentId', 'content-1');
    fixture.detectChanges();
    const button = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'generic-button button',
    )!;
    button.click();
    fixture.detectChanges();
    button.click();
    fixture.componentInstance.markRead();
    expect(markContentRead).toHaveBeenCalledTimes(1);
    expect(button.disabled).toBe(true);
    callbacks[0].error();
    fixture.detectChanges();
    expect(button.disabled).toBe(false);
    button.click();
    fixture.detectChanges();
    expect(button.disabled).toBe(true);
    callbacks[1].ok();
    fixture.detectChanges();
    expect(fixture.componentInstance.pendingIds()).toEqual([]);
    fixture.componentInstance.markRead();
    expect(markContentRead).toHaveBeenCalledTimes(2);
  });
});
