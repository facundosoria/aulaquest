import { ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { PublishRequest } from '../../data-access/code-review.models';
import { ReviewBarComponent } from './review-bar.component';

const DRAFTS = [
  { commentId: 'c2', path: 'src/B.java', startLine: 3, endLine: 3, body: 'Segundo.' },
  { commentId: 'c1', path: 'src/A.java', startLine: 12, endLine: 14, body: 'Falta validar.' },
];

const render = (
  patch: Record<string, unknown> = {},
): {
  fixture: ComponentFixture<ReviewBarComponent>;
  published: PublishRequest[];
  opened: { path: string; line: number }[];
} => {
  TestBed.configureTestingModule({
    imports: [ReviewBarComponent],
    providers: [provideSystemSettingsTesting(), provideSpanishI18n()],
  });
  const fixture = TestBed.createComponent(ReviewBarComponent);
  const inputs: Record<string, unknown> = { reviewReady: true, ...patch };
  for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
  const result = {
    fixture,
    published: [] as PublishRequest[],
    opened: [] as { path: string; line: number }[],
  };
  fixture.componentInstance.reviewPublish.subscribe(request => result.published.push(request));
  fixture.componentInstance.commentOpen.subscribe(request => result.opened.push(request));
  fixture.detectChanges();
  return result;
};

const host = (fixture: ComponentFixture<ReviewBarComponent>): HTMLElement =>
  fixture.nativeElement as HTMLElement;

const text = (fixture: ComponentFixture<ReviewBarComponent>): string =>
  host(fixture).textContent?.replace(/\s+/g, ' ') ?? '';

describe('ReviewBarComponent', () => {
  it('is hidden while the draft holds no comments and nothing failed', () => {
    const { fixture } = render({ draftCount: 0 });
    expect(host(fixture).querySelector('.tray')).toBeNull();
  });

  it('shows a pill with how many comments wait, singular and plural', () => {
    const { fixture } = render({ draftCount: 2, drafts: DRAFTS });
    expect(text(fixture)).toContain('2 comentarios sin publicar');
    expect(host(fixture).querySelector('.pill')?.getAttribute('aria-expanded')).toBe('false');
    TestBed.resetTestingModule();

    const single = render({ draftCount: 1, drafts: [DRAFTS[0]] });
    expect(text(single.fixture)).toContain('1 comentario sin publicar');
  });

  it('steps aside for the assistant bubble only while it really covers the pill', async () => {
    const { fixture } = render({ draftCount: 1, drafts: [DRAFTS[0]] });
    const tray = host(fixture).querySelector<HTMLElement>('.tray');
    const anchor = host(fixture).querySelector<HTMLElement>('.tray-anchor');
    if (tray === null || anchor === null) throw new Error('tray not rendered');
    // The tray keeps the unshifted corner; its content is what moves aside.
    tray.getBoundingClientRect = (): DOMRect => new DOMRect(1000, 700, 120, 40);

    const bubble = document.createElement('div');
    bubble.className = 'assistant-chat-launcher';
    document.body.appendChild(bubble);
    const settle = async (): Promise<void> => {
      await new Promise<void>(resolve => requestAnimationFrame(() => resolve()));
      fixture.detectChanges();
    };

    // Bottom-right, on top of the pill: the tray leaves it room.
    bubble.getBoundingClientRect = (): DOMRect => new DOMRect(1050, 680, 56, 56);
    document.dispatchEvent(new Event('pointerup', { bubbles: true }));
    await settle();
    expect(anchor.classList).toContain('tray-anchor-clear-assistant');

    // Moved to the other edge: the corner is free again.
    bubble.getBoundingClientRect = (): DOMRect => new DOMRect(20, 680, 56, 56);
    document.dispatchEvent(new Event('pointerup', { bubbles: true }));
    await settle();
    expect(anchor.classList).not.toContain('tray-anchor-clear-assistant');

    bubble.remove();
  });

  it('lists the drafts in reading order and reveals the one that is picked', () => {
    const { fixture, opened } = render({ draftCount: 2, drafts: DRAFTS });
    host(fixture).querySelector<HTMLButtonElement>('.pill')?.click();
    fixture.detectChanges();

    const items = Array.from(host(fixture).querySelectorAll<HTMLButtonElement>('.draft'));
    expect(items.map(item => item.querySelector('.draft-where')?.textContent)).toEqual([
      'A.java · L12–14',
      'B.java · L3',
    ]);
    items[0].click();
    expect(opened).toEqual([{ path: 'src/A.java', line: 12 }]);
  });

  it('publishes the summary of the comments and clears it when the request ends', () => {
    const { fixture, published } = render({ draftCount: 1, drafts: [DRAFTS[0]] });
    const component = fixture.componentInstance;

    component.toggle();
    component.publishSummary.set('  Buen trabajo  ');
    component.publish();
    expect(published).toEqual([{ summary: 'Buen trabajo' }]);

    fixture.componentRef.setInput('reviewBusy', true);
    fixture.detectChanges();
    fixture.componentRef.setInput('reviewBusy', false);
    fixture.detectChanges();
    expect(component.open()).toBe(false);
    expect(component.publishSummary()).toBe('');
  });

  it('publishes without a summary as null and keeps the panel open when the request fails', () => {
    const { fixture, published } = render({ draftCount: 1, drafts: [DRAFTS[0]] });
    const component = fixture.componentInstance;

    component.toggle();
    component.publish();
    expect(published).toEqual([{ summary: null }]);

    fixture.componentRef.setInput('reviewBusy', true);
    fixture.detectChanges();
    fixture.componentRef.setInput('reviewError', {
      action: 'publish',
      kind: 'conflict',
      fields: [],
    });
    fixture.componentRef.setInput('reviewBusy', false);
    fixture.detectChanges();
    expect(component.open()).toBe(true);
    expect(component.notice()).toBe('practicalReview.code.review.errors.conflictPublish');
  });

  it('waits for the draft to be read and for the requests in flight before it publishes', () => {
    const waiting = render({ reviewReady: false, draftCount: 1 });
    expect(waiting.fixture.componentInstance.canPublish()).toBe(false);
    waiting.fixture.componentInstance.publish();
    expect(waiting.published).toEqual([]);
    TestBed.resetTestingModule();

    const busy = render({ reviewBusy: true, draftCount: 1 });
    expect(busy.fixture.componentInstance.canPublish()).toBe(false);
  });

  it('collapses with Escape', () => {
    const { fixture } = render({ draftCount: 1, drafts: [DRAFTS[0]] });
    fixture.componentInstance.toggle();
    fixture.detectChanges();
    expect(host(fixture).querySelector('.panel')).not.toBeNull();

    host(fixture)
      .querySelector('.tray')
      ?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();

    expect(fixture.componentInstance.open()).toBe(false);
    expect(host(fixture).querySelector('.panel')).toBeNull();
  });

  it('keeps the tray visible to tell the failure of a deletion', () => {
    const { fixture } = render({ reviewError: { action: 'delete', kind: 'failed', fields: [] } });
    expect(fixture.componentInstance.notice()).toBe('practicalReview.code.review.errors.failed');
    expect(host(fixture).querySelector('.tray')).not.toBeNull();
  });
});
