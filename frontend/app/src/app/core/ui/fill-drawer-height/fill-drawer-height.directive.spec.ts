import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { FillDrawerHeightDirective } from './fill-drawer-height.directive';

@Component({
  standalone: true,
  imports: [FillDrawerHeightDirective],
  template: `
    <div class="tpi-drawer-body">
      <div class="host" [appFillDrawerHeight]="key()">
        <textarea></textarea>
      </div>
    </div>
  `,
})
class HostComponent {
  readonly key = signal('es');
}

function box(top: number, bottom: number): DOMRect {
  return { top, bottom, left: 0, right: 0, width: 0, height: bottom - top } as DOMRect;
}

/** jsdom has no layout: the drawer body, the component and the box get fixed measures. */
function measure(host: HTMLElement, bodyBottom: number, boxTop: number, boxBottom: number): void {
  const body = host.querySelector<HTMLElement>('.tpi-drawer-body')!;
  const wrapper = host.querySelector<HTMLElement>('.host')!;
  const textarea = host.querySelector<HTMLTextAreaElement>('textarea')!;
  body.getBoundingClientRect = (): DOMRect => box(0, bodyBottom);
  // 20px of message line under the box, inside the component.
  wrapper.getBoundingClientRect = (): DOMRect => box(boxTop, boxBottom + 20);
  textarea.getBoundingClientRect = (): DOMRect => box(boxTop, boxBottom);
  Object.defineProperty(textarea, 'offsetHeight', {
    configurable: true,
    get: () => parseFloat(textarea.style.height) || boxBottom - boxTop,
  });
}

async function create(): Promise<{
  host: HTMLElement;
  fixture: ReturnType<typeof TestBed.createComponent<HostComponent>>;
}> {
  await TestBed.configureTestingModule({ imports: [HostComponent] }).compileComponents();
  const fixture = TestBed.createComponent(HostComponent);
  return { host: fixture.nativeElement as HTMLElement, fixture };
}

describe('FillDrawerHeightDirective', () => {
  afterEach(() => vi.restoreAllMocks());

  it('starts the box as tall as the room left in the drawer, below its own message line', async () => {
    const { host, fixture } = await create();
    vi.spyOn(window, 'getComputedStyle').mockReturnValue({
      paddingBottom: '20px',
    } as CSSStyleDeclaration);
    measure(host, 700, 200, 284);

    fixture.detectChanges();
    await fixture.whenStable();

    // 700 (body bottom) - 20 (padding) - 200 (box top) - 20 (message line) = 460.
    expect(host.querySelector('textarea')?.style.height).toBe('460px');
  });

  it('leaves the box alone when there is no room to speak of', async () => {
    const { host, fixture } = await create();
    vi.spyOn(window, 'getComputedStyle').mockReturnValue({
      paddingBottom: '20px',
    } as CSSStyleDeclaration);
    measure(host, 250, 200, 284);

    fixture.detectChanges();
    await fixture.whenStable();

    expect(host.querySelector('textarea')?.style.height).toBe('');
  });

  it('fits again when the room above changes, but not over a size the person dragged to', async () => {
    const { host, fixture } = await create();
    vi.spyOn(window, 'getComputedStyle').mockReturnValue({
      paddingBottom: '20px',
    } as CSSStyleDeclaration);
    measure(host, 700, 200, 284);
    fixture.detectChanges();
    await fixture.whenStable();
    const textarea = host.querySelector<HTMLTextAreaElement>('textarea')!;

    // Something appeared above: the box starts lower, so it gets shorter.
    measure(host, 700, 240, 324);
    fixture.componentInstance.key.set('en');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(textarea.style.height).toBe('420px');

    // The person dragged the corner: the next change keeps their size.
    textarea.style.height = '300px';
    measure(host, 700, 200, 284);
    fixture.componentInstance.key.set('es');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(textarea.style.height).toBe('300px');
  });
});
