import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { GenericBadge } from '../badge/badge';
import { GenericDisclosure } from './disclosure';

@Component({
  imports: [GenericDisclosure],
  template: `<generic-disclosure title="Outer" density="compact" [open]="true">
    <generic-disclosure title="Inner" />
  </generic-disclosure>`,
})
class NestedHost {}

@Component({
  imports: [GenericDisclosure, GenericBadge],
  template: `<generic-disclosure title="Unidad con título largo" density="compact">
    <generic-badge disclosureBadges>Uno</generic-badge>
    <generic-badge disclosureBadges>Dos</generic-badge>
    <generic-badge disclosureBadges>Tres</generic-badge>
    <generic-badge disclosureBadges>Cuatro</generic-badge>
  </generic-disclosure>`,
})
class BadgesHost {}

describe('GenericDisclosure', () => {
  // Spec files share one document (Vitest runs without isolation), so another file can leave
  // `data-appearance="sober"` on <html>. The arcade-only rules below must not depend on that.
  beforeEach(() => document.documentElement.setAttribute('data-appearance', 'arcade'));
  afterEach(() => document.documentElement.removeAttribute('data-appearance'));

  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericDisclosure);
    fixture.componentRef.setInput('title', 'Prácticos');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const root: HTMLElement = fixture.nativeElement.querySelector('.shell');
    const toggle = () => root.querySelector('.toggle') as HTMLButtonElement;
    const body = () => root.querySelector('.body') as HTMLElement;
    return { fixture, root, toggle, body };
  }

  it('should render the title and stay closed by default', () => {
    const { root, toggle, body, fixture } = setup();
    expect(root.textContent).toContain('Prácticos');
    expect(toggle().getAttribute('aria-expanded')).toBe('false');
    expect(body().hasAttribute('hidden')).toBe(true);
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('should expose the heading title variant without changing semantics', () => {
    const { root, toggle } = setup({ titleVariant: 'heading' });
    expect(root.querySelector('h2')?.classList).toContain('title-heading');
    expect(root.querySelector('h2')?.contains(toggle())).toBe(true);
  });

  it('should mark the section compact only with density compact, keeping the button semantics', () => {
    const { fixture, root, toggle } = setup();
    expect(root.classList).not.toContain('is-compact');

    fixture.componentRef.setInput('density', 'compact');
    fixture.detectChanges();
    expect(root.classList).toContain('is-compact');
    expect(toggle().getAttribute('aria-expanded')).toBe('false');
    expect(toggle().getAttribute('aria-controls')).toBeTruthy();
    expect(root.querySelector('h2')?.contains(toggle())).toBe(true);
  });

  it('should combine compact with flush', () => {
    const { root } = setup({ density: 'compact', flush: true });
    expect(root.classList).toContain('is-compact');
    expect(root.classList).toContain('flush');
  });

  it('should truncate with a native title only in compact density', () => {
    const { fixture, root } = setup({ summary: 'Tres ítems' });
    const text = () => root.querySelector('.title-text') as HTMLElement;
    const summary = () => root.querySelector('.tpi-disc-sum') as HTMLElement;
    expect(text().hasAttribute('title')).toBe(false);

    fixture.componentRef.setInput('density', 'compact');
    fixture.detectChanges();
    expect(text().getAttribute('title')).toBe('Prácticos');
    expect(summary().getAttribute('title')).toBe('Tres ítems');
  });

  it('should keep the summary beside the title while closed and hidden once open (compact)', () => {
    const { fixture, root } = setup({ density: 'compact', summary: 'Tres ítems' });
    const summary = () => root.querySelector('.tpi-disc-sum') as HTMLElement;
    expect(getComputedStyle(summary()).display).toBe('block');

    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    expect(getComputedStyle(summary()).display).toBe('none');
  });

  it('should size the compact header from the density, also with flush', () => {
    const head = (shell: HTMLElement) =>
      getComputedStyle(shell.querySelector('.head') as HTMLElement);
    const card = setup({ density: 'compact' });
    expect(head(card.root).padding).toBe('6px 12px');
    const flush = setup({ density: 'compact', flush: true });
    expect(head(flush.root).padding).toBe('6px 8px');
    const normal = setup({ flush: true });
    expect(head(normal.root).padding).toBe('14px 8px');
  });

  it('should not make a default disclosure nested in a compact one compact', () => {
    const fixture = TestBed.createComponent(NestedHost);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const [outer, inner] = Array.from(el.querySelectorAll<HTMLElement>('.shell'));
    expect(outer.classList).toContain('is-compact');
    expect(inner.classList).not.toContain('is-compact');
    const padding = (shell: HTMLElement) =>
      getComputedStyle(shell.querySelector('.head') as HTMLElement).paddingTop;
    expect(padding(outer)).toBe('6px');
    expect(padding(inner)).toBe('16px');
  });

  it('should let only the summary shrink when title and summary are both long', () => {
    const long = 'x'.repeat(200);
    const { root } = setup({ density: 'compact', title: long, summary: long });
    const style = (selector: string) =>
      getComputedStyle(root.querySelector(selector) as HTMLElement);
    expect(style('.title-text').flexShrink).toBe('0');
    expect(style('.title-text').maxWidth).toBe('100%');
    expect(style('.tpi-disc-sum').flexShrink).toBe('1');
    expect(style('.tpi-disc-sum').minWidth).toBe('0px');
    for (const selector of ['.title-text', '.tpi-disc-sum']) {
      expect(style(selector).overflow).toBe('hidden');
      expect(style(selector).textOverflow).toBe('ellipsis');
      expect(style(selector).whiteSpace).toBe('nowrap');
    }
  });

  it('should keep the title wide enough and wrap badges before it collapses', () => {
    const fixture = TestBed.createComponent(BadgesHost);
    fixture.detectChanges();
    const root: HTMLElement = fixture.nativeElement.querySelector('.shell');
    const style = (selector: string) =>
      getComputedStyle(root.querySelector(selector) as HTMLElement);
    expect(root.querySelectorAll('.slot-meta generic-badge')).toHaveLength(4);
    expect(style('.slot-meta').flexWrap).toBe('wrap');
    expect(style('.slot-meta').minWidth).toBe('0px');
    expect(style('.title').minWidth).not.toBe('0px');
  });

  it('should keep the full text reachable when compact truncates it', () => {
    const { root, toggle } = setup({ density: 'compact', summary: 'Tres ítems' });
    expect(root.querySelector('.title-text')?.getAttribute('title')).toBe('Prácticos');
    expect(root.querySelector('.tpi-disc-sum')?.getAttribute('title')).toBe('Tres ítems');
    expect(toggle().getAttribute('aria-labelledby')).toBe(root.querySelector('.title-text')?.id);
    expect(toggle().getAttribute('aria-describedby')).toBe(root.querySelector('.tpi-disc-sum')?.id);
  });

  it('should keep the heading variant at the title size in compact density', () => {
    const sizes = (inputs: Record<string, unknown>) => {
      const { root } = setup({ density: 'compact', ...inputs });
      const font = (selector: string) =>
        getComputedStyle(root.querySelector(selector) as HTMLElement).fontSize;
      return { title: font('.title'), text: font('.title-text') };
    };
    // The heading variant inherits the compact title size; the default one uses the arcade size.
    const heading = sizes({ titleVariant: 'heading' });
    expect(heading.text).toBe(heading.title);
    expect(sizes({}).text).toBe('var(--fs-h3-px)');
  });

  it('should reflect the open model on the button and the content', () => {
    const { root, toggle, body } = setup({ open: true });
    expect(toggle().getAttribute('aria-expanded')).toBe('true');
    expect(body().hasAttribute('hidden')).toBe(false);
    expect(root.classList).toContain('is-open');
  });

  it('should stretch host and section only with fill', () => {
    const { fixture, root } = setup();
    const host: HTMLElement = fixture.nativeElement;
    expect(host.classList.contains('is-fill')).toBe(false);
    fixture.componentRef.setInput('fill', true);
    fixture.detectChanges();
    expect(host.classList.contains('is-fill')).toBe(true);
    const style = getComputedStyle(host);
    expect(style.display).toBe('flex');
    expect(style.alignSelf).toBe('stretch');
    expect(style.flexGrow).toBe('1');
    expect(style.minHeight).toBe('0px');
    expect(getComputedStyle(root).flexGrow).toBe('1');
  });

  it('should render the summary only when provided', () => {
    expect(setup().root.querySelector('.tpi-disc-sum')).toBeNull();
    expect(
      setup({ summary: '3 pendientes' }).root.querySelector('.tpi-disc-sum')?.textContent,
    ).toContain('3 pendientes');
  });

  it('should render the count only when defined, including zero', () => {
    expect(setup().root.querySelector('.tpi-count')).toBeNull();
    expect(setup({ count: 0 }).root.querySelector('.tpi-count')?.textContent).toContain('0');
  });

  it('drops the card styling when flush', () => {
    expect(setup().root.classList).toContain('tpi-card');
    const flush = setup({ flush: true }).root.classList;
    expect(flush).toContain('flush');
    expect(flush).not.toContain('tpi-card');
  });

  it('should render the accent tile only with an icon', () => {
    expect(setup().root.querySelector('.tile')).toBeNull();
    expect(setup({ icon: 'book' }).root.querySelector('.tile generic-icon')).not.toBeNull();
  });

  it('should always render the chevron, hidden from assistive tech', () => {
    const chevron = setup().root.querySelector('.head .chevron');
    expect(chevron?.getAttribute('aria-hidden')).toBe('true');
    expect(chevron?.querySelector('generic-icon')).not.toBeNull();
  });

  it('forwards ariaKeyshortcuts to the title button, not the host', () => {
    expect(setup().toggle().hasAttribute('aria-keyshortcuts')).toBe(false);
    const { fixture, toggle } = setup({ ariaKeyshortcuts: 'Alt+ArrowUp Alt+ArrowDown' });
    expect(toggle().getAttribute('aria-keyshortcuts')).toBe('Alt+ArrowUp Alt+ArrowDown');
    expect((fixture.nativeElement as HTMLElement).hasAttribute('aria-keyshortcuts')).toBe(false);
  });

  describe('accent', () => {
    it('stays neutral without an accent, even with accentHeader', () => {
      const { root } = setup({ accentHeader: true });
      expect(root.classList).not.toContain('has-accent');
      expect(root.classList).not.toContain('has-accent-header');
      expect(root.style.getPropertyValue('--disclosure-accent')).toBe('');
    });

    it('exposes the accent without tinting the header unless asked', () => {
      const { root } = setup({ accent: 'var(--category-2)', order: 1, icon: 'book' });
      expect(root.classList).toContain('has-accent');
      expect(root.classList).not.toContain('has-accent-header');
      expect(root.style.getPropertyValue('--disclosure-accent')).toBe('var(--category-2)');
    });

    it('tints the header with accent and accentHeader, keeping the button semantics', () => {
      const { root, toggle } = setup({ accent: '#f97316', accentHeader: true, flush: true });
      expect(root.classList).toContain('has-accent-header');
      expect(toggle().hasAttribute('aria-expanded')).toBe(true);
      expect(toggle().hasAttribute('aria-controls')).toBe(true);
    });
  });

  describe('disclosure pattern', () => {
    it('puts a button with aria-expanded and aria-controls inside the heading', () => {
      const { root, toggle, body } = setup();
      const heading = root.querySelector('h2') as HTMLElement;
      expect(heading.contains(toggle())).toBe(true);
      expect(toggle().type).toBe('button');
      expect(toggle().getAttribute('aria-controls')).toBe(body().id);
      expect(toggle().textContent).toContain('Prácticos');
    });

    it('keeps the button name as the title and moves the summary to a description while closed', () => {
      const { fixture, toggle } = setup({ summary: '3 pendientes' });
      const text = (id: string | null) =>
        fixture.nativeElement.querySelector(`#${id}`)?.textContent;
      expect(text(toggle().getAttribute('aria-labelledby'))).toBe('Prácticos');
      expect(text(toggle().getAttribute('aria-describedby'))).toBe('3 pendientes');
      toggle().click();
      fixture.detectChanges();
      // Open: the summary is gone, and the name did not change.
      expect(text(toggle().getAttribute('aria-labelledby'))).toBe('Prácticos');
      expect(toggle().hasAttribute('aria-describedby')).toBe(false);
    });

    it('describes the button only when there is a summary', () => {
      expect(setup().toggle().hasAttribute('aria-describedby')).toBe(false);
    });

    it('does not turn every section into a landmark', () => {
      const { body } = setup();
      expect(body().hasAttribute('role')).toBe(false);
      expect(body().hasAttribute('aria-labelledby')).toBe(false);
    });

    it('lets every projected element keep its own pointer events', () => {
      const fixture = TestBed.createComponent(SlotsHost);
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      // The slot wrappers sit above the stretched toggle and must not let events fall through to
      // it: a non-focusable drag handle or a hover tooltip trigger needs its own pointer events.
      for (const selector of [
        '.slot-lead',
        '#lead',
        '.slot-meta',
        '.slot-meta > *',
        '.slot-actions',
      ]) {
        const element = root.querySelector(selector) as HTMLElement;
        const style = getComputedStyle(element);
        expect(style.pointerEvents, selector).not.toBe('none');
      }
      const slot = getComputedStyle(root.querySelector('.slot-lead') as HTMLElement);
      expect(slot.position).toBe('relative');
      expect(slot.zIndex).toBe('1');
    });

    it('gives each instance its own ids', () => {
      const first = setup();
      const second = setup();
      expect(first.toggle().id).not.toBe(second.toggle().id);
      expect(first.body().id).not.toBe(second.body().id);
    });

    it('opens and closes from the title button and writes the model', () => {
      const { fixture, toggle, body } = setup();
      toggle().click();
      fixture.detectChanges();
      expect(fixture.componentInstance.open()).toBe(true);
      expect(toggle().getAttribute('aria-expanded')).toBe('true');
      expect(body().hasAttribute('hidden')).toBe(false);
      toggle().click();
      fixture.detectChanges();
      expect(fixture.componentInstance.open()).toBe(false);
      expect(toggle().getAttribute('aria-expanded')).toBe('false');
    });

    it('hides the closed content until found, and opens when the browser finds text in it', () => {
      const { fixture, body } = setup();
      expect(body().getAttribute('hidden')).toBe('until-found');
      body().dispatchEvent(new Event('beforematch'));
      fixture.detectChanges();
      expect(fixture.componentInstance.open()).toBe(true);
    });

    it('takes no room while closed: the margins belong to the open state', () => {
      const { root } = setup();
      expect(root.classList).not.toContain('is-open');
    });
  });
});

@Component({
  imports: [GenericDisclosure, GenericBadge],
  template: `
    <generic-disclosure title="Unit 1" [order]="1" [count]="6" [(open)]="open">
      <span disclosureLead id="lead">⠿</span>
      <generic-badge disclosureBadges tone="success">Published</generic-badge>
      <span disclosureStats>6 challenges</span>
      <button disclosureActions type="button" id="actions" (click)="clicks = clicks + 1">⋮</button>
      <p id="body">Expanded content</p>
    </generic-disclosure>
  `,
})
class SlotsHost {
  readonly open = signal(false);
  clicks = 0;
}

describe('GenericDisclosure header slots', () => {
  function setup() {
    const fixture = TestBed.createComponent(SlotsHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const head = root.querySelector('.head') as HTMLElement;
    return { fixture, root, head };
  }

  it('projects each header slot into the header, keeping the expanded content in the body', () => {
    const { root, head } = setup();
    expect(head.querySelector('.slot-lead #lead')).toBeTruthy();
    expect(head.querySelector('.slot-meta generic-badge')?.textContent).toContain('Published');
    expect(head.querySelector('.slot-meta')?.textContent).toContain('6 challenges');
    expect(head.querySelector('.slot-actions #actions')).toBeTruthy();
    expect(root.querySelector('.body #body')).toBeTruthy();
    expect(head.querySelector('#body')).toBeNull();
  });

  it('shows the order as a numeric chip before the title and keeps the heading as the title', () => {
    const { head } = setup();
    expect(head.querySelector('.order')?.textContent?.trim()).toBe('1');
    const heading = head.querySelector('h2') as HTMLElement;
    expect(heading.textContent).toContain('Unit 1');
    expect(heading.textContent).not.toContain('Published');
  });

  it('keeps every projected control outside the title button', () => {
    const { root } = setup();
    const toggle = root.querySelector('.toggle') as HTMLElement;
    const heading = root.querySelector('h2') as HTMLElement;
    expect(toggle.querySelector('button, a, [tabindex], input, select, textarea')).toBeNull();
    for (const selector of ['#lead', 'generic-badge', '#actions']) {
      const control = root.querySelector(selector) as HTMLElement;
      expect(toggle.contains(control), selector).toBe(false);
      expect(heading.contains(control), selector).toBe(false);
    }
    // The only button inside the heading is the title; the action is a separate control.
    expect(heading.querySelectorAll('button')).toHaveLength(1);
    expect(root.querySelectorAll('#actions')).toHaveLength(1);
  });

  it('leaves unused slots empty so they take no space', () => {
    const fixture = TestBed.createComponent(GenericDisclosure);
    fixture.componentRef.setInput('title', 'Plain');
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    for (const slot of ['lead', 'meta', 'actions']) {
      expect(root.querySelector(`.slot-${slot}`)?.childElementCount, slot).toBe(0);
    }
    expect(root.querySelector('.order')).toBeNull();
  });

  it('keeps the action control working and toggles only from the title button', () => {
    const { fixture, root } = setup();
    const action = root.querySelector('#actions') as HTMLButtonElement;
    action.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.clicks).toBe(1);
    expect(fixture.componentInstance.open()).toBe(false);
    (root.querySelector('.toggle') as HTMLElement).click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(true);
    expect(fixture.componentInstance.clicks).toBe(1);
  });
});

@Component({
  imports: [GenericDisclosure],
  template: `
    <generic-disclosure id="parent-disc" title="Parent" [open]="true">
      <generic-disclosure id="child-disc" title="Child" [open]="false">
        <p>Child content</p>
      </generic-disclosure>
    </generic-disclosure>
  `,
})
class NestedDisclosureHost {}

describe('nested GenericDisclosure and chevron hit area', () => {
  it('toggles when clicking the chevron directly', () => {
    const fixture = TestBed.createComponent(GenericDisclosure);
    fixture.componentRef.setInput('title', 'Collapsible');
    fixture.detectChanges();

    expect(fixture.componentInstance.open()).toBe(false);
    const chevron = fixture.nativeElement.querySelector('.head .chevron') as HTMLElement;
    chevron.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(true);
  });

  it('sets pointer-events none on the chevron so in-browser clicks reach the button hit area', () => {
    const fixture = TestBed.createComponent(GenericDisclosure);
    fixture.componentRef.setInput('title', 'Collapsible');
    fixture.detectChanges();

    const chevron = fixture.nativeElement.querySelector('.head .chevron') as HTMLElement;
    expect(getComputedStyle(chevron).pointerEvents).toBe('none');
  });

  it('scopes chevron open selector so open parent does not rotate closed child chevron', () => {
    const fixture = TestBed.createComponent(NestedDisclosureHost);
    fixture.detectChanges();

    const parentShell = fixture.nativeElement.querySelector('#parent-disc .shell') as HTMLElement;
    const parentChevron = fixture.nativeElement.querySelector(
      '#parent-disc > .shell > .head > .chevron',
    ) as HTMLElement;
    const childShell = fixture.nativeElement.querySelector('#child-disc .shell') as HTMLElement;
    const childChevron = fixture.nativeElement.querySelector(
      '#child-disc > .shell > .head > .chevron',
    ) as HTMLElement;

    expect(parentShell.classList.contains('is-open')).toBe(true);
    expect(childShell.classList.contains('is-open')).toBe(false);

    expect(parentChevron.matches('.shell.is-open > .head > .chevron')).toBe(true);
    expect(childChevron.matches('.shell.is-open > .head > .chevron')).toBe(false);
  });
});

describe('GenericDisclosure chevron position', () => {
  const setup = (chevron?: 'start' | 'end') => {
    const fixture = TestBed.createComponent(GenericDisclosure);
    fixture.componentRef.setInput('title', 'Unidad 1');
    fixture.componentRef.setInput('order', 1);
    if (chevron) fixture.componentRef.setInput('chevron', chevron);
    fixture.detectChanges();
    return fixture.nativeElement.querySelector('.shell') as HTMLElement;
  };

  it('keeps the chevron at the end by default', () => {
    expect(setup().classList).not.toContain('chevron-start');
  });

  it('moves the chevron before the order chip, keeping it decorative', () => {
    const root = setup('start');
    expect(root.classList).toContain('chevron-start');
    const chevron = root.querySelector('.head > .chevron') as HTMLElement;
    const order = root.querySelector('.head > .order') as HTMLElement;
    expect(Number(getComputedStyle(chevron).order)).toBeLessThan(
      Number(getComputedStyle(order).order),
    );
    expect(chevron.getAttribute('aria-hidden')).toBe('true');
  });

  it('turns a leading chevron from right (closed) to down (open)', () => {
    const fixture = TestBed.createComponent(GenericDisclosure);
    fixture.componentRef.setInput('title', 'Unidad 1');
    fixture.componentRef.setInput('chevron', 'start');
    fixture.detectChanges();
    const chevron = fixture.nativeElement.querySelector('.head > .chevron') as HTMLElement;
    expect(getComputedStyle(chevron.querySelector('generic-icon')!).transform).toBe('none');

    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    expect(getComputedStyle(chevron).transform).toBe('rotate(90deg)');
  });
});

describe('GenericDisclosure preview lines', () => {
  let resize: (() => void) | undefined;
  const original = globalThis.ResizeObserver;

  beforeEach(() => {
    globalThis.ResizeObserver = class {
      constructor(callback: () => void) {
        resize = callback;
      }
      observe() {
        // The spec calls the callback by hand.
      }
      disconnect() {
        // Nothing to release.
      }
    } as unknown as typeof ResizeObserver;
  });
  afterEach(() => {
    globalThis.ResizeObserver = original;
    resize = undefined;
  });

  const setup = (inputs: Record<string, unknown>) => {
    const fixture = TestBed.createComponent(GenericDisclosure);
    fixture.componentRef.setInput('title', 'Enunciado');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const root = fixture.nativeElement.querySelector('.shell') as HTMLElement;
    const clip = root.querySelector('.clip') as HTMLElement;
    const content = clip.firstElementChild as HTMLElement;
    const measure = (contentHeight: number, clipHeight: number) => {
      Object.defineProperty(content, 'offsetHeight', { value: contentHeight, configurable: true });
      Object.defineProperty(clip, 'clientHeight', { value: clipHeight, configurable: true });
      resize?.();
      fixture.detectChanges();
    };
    const more = () => root.querySelector('.preview-toggle') as HTMLButtonElement | null;
    return { fixture, root, clip, measure, more };
  };

  it('hides the whole content when closed without preview lines', () => {
    const { root, clip, more } = setup({});
    expect(root.querySelector('.body')?.getAttribute('hidden')).toBe('until-found');
    expect(clip.classList).not.toContain('is-clipped');
    expect(more()).toBeNull();
  });

  it('shows the first lines while closed and a toggle when the content overflows', () => {
    const { root, clip, measure, more } = setup({ previewLines: 3 });
    measure(120, 60);
    expect(root.querySelector('.body')?.hasAttribute('hidden')).toBe(false);
    expect(clip.classList).toContain('is-clipped');
    expect(clip.style.getPropertyValue('--preview-lines')).toBe('3');
    expect(more()?.textContent?.trim()).toBe('Ver más');
    expect(more()?.getAttribute('aria-expanded')).toBe('false');
    expect(more()?.getAttribute('aria-controls')).toBe(root.querySelector('.body')?.id);
  });

  it('hides the toggle when the content fits in the preview lines', () => {
    const { measure, more } = setup({ previewLines: 3 });
    measure(40, 60);
    expect(more()).toBeNull();
  });

  it('opens and closes from the toggle, keeping it while open', () => {
    const { fixture, clip, measure, more } = setup({
      previewLines: 3,
      previewMoreLabel: 'Ver enunciado completo',
    });
    measure(120, 60);
    expect(more()?.textContent?.trim()).toBe('Ver enunciado completo');

    more()?.click();
    fixture.detectChanges();
    // Open, the clip is gone and the content fits: the toggle must stay to close it again.
    measure(120, 120);
    expect(fixture.componentInstance.open()).toBe(true);
    expect(clip.classList).not.toContain('is-clipped');
    expect(more()?.textContent?.trim()).toBe('Ver menos');
    expect(more()?.getAttribute('aria-expanded')).toBe('true');

    more()?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('hides the toggle when a section starts open with content that fits the preview lines', () => {
    const { clip, measure, more } = setup({ previewLines: 3, open: true });
    clip.style.lineHeight = '20px';
    measure(20, 20);
    expect(more()).toBeNull();
    measure(120, 120);
    expect(more()?.textContent?.trim()).toBe('Ver menos');
  });

  it('makes controls below the clip inert while closed and releases them once open', () => {
    const { fixture, clip, measure } = setup({ previewLines: 1 });
    const content = clip.firstElementChild as HTMLElement;
    content.innerHTML =
      '<a href="#a">visible</a><button>hidden</button><button inert>own inert</button>';
    const [visible, hidden, ownInert] = Array.from(content.children) as HTMLElement[];
    const rect = (el: Element, bottom: number) =>
      (el.getBoundingClientRect = () => ({ bottom }) as DOMRect);
    rect(clip, 20);
    rect(visible, 18);
    rect(hidden, 60);
    rect(ownInert, 60);

    measure(80, 20);
    expect(visible.hasAttribute('inert')).toBe(false);
    expect(hidden.hasAttribute('inert')).toBe(true);

    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    measure(80, 80);
    expect(hidden.hasAttribute('inert')).toBe(false);
    expect(ownInert.hasAttribute('inert')).toBe(true);
  });

  it('makes a control inserted below the clip inert without waiting for a resize', async () => {
    const { clip, measure } = setup({ previewLines: 1 });
    const content = clip.firstElementChild as HTMLElement;
    clip.getBoundingClientRect = () => ({ bottom: 20 }) as DOMRect;
    measure(80, 20);

    const added = document.createElement('button');
    added.getBoundingClientRect = () => ({ bottom: 60 }) as DOMRect;
    content.append(added);
    // MutationObserver callbacks run as a microtask; no resize callback is fired here.
    await Promise.resolve();
    expect(added.hasAttribute('inert')).toBe(true);
  });

  it('opens a preview without the entry animation, since its content is already shown', () => {
    // Mirrors the selector that plays `disclosure-in` in disclosure.css.
    const animated = '.shell.is-open:not(.is-preview) > .body';
    const { root } = setup({ previewLines: 3, open: true });
    expect(root.querySelector('.body')?.matches(animated)).toBe(false);

    const plain = TestBed.createComponent(GenericDisclosure);
    plain.componentRef.setInput('title', 'Sin vista previa');
    plain.componentRef.setInput('open', true);
    plain.detectChanges();
    expect(plain.nativeElement.querySelector('.body')?.matches(animated)).toBe(true);
  });
});

describe('GenericDisclosure section appearance', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericDisclosure);
    fixture.componentRef.setInput('title', 'Sección');
    for (const [k, v] of Object.entries(inputs)) fixture.componentRef.setInput(k, v);
    fixture.detectChanges();
    return { fixture, root: fixture.nativeElement.querySelector('.shell') as HTMLElement };
  }

  it('is unchanged by default', () => {
    const { root } = setup();
    expect(root.classList).not.toContain('is-section');
    expect(root.classList).not.toContain('chevron-start');
  });

  it('uses a leading chevron and keeps the button semantics', () => {
    const { root } = setup({ appearance: 'section' });
    const toggle = root.querySelector('.toggle') as HTMLButtonElement;
    expect(root.classList).toContain('is-section');
    expect(root.classList).toContain('chevron-start');
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(toggle.getAttribute('aria-controls')).toBe(root.querySelector('.body')?.id);
  });

  it('opens on click and reflects the open state', () => {
    const { fixture, root } = setup({ appearance: 'section' });
    (root.querySelector('.toggle') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(root.classList).toContain('is-open');
    expect(root.querySelector('.toggle')?.getAttribute('aria-expanded')).toBe('true');
  });

  it('combines cleanly with compact density', () => {
    const { root } = setup({ appearance: 'section', density: 'compact', summary: 'Resumen' });
    expect(root.classList).toContain('is-section');
    expect(root.classList).toContain('is-compact');
    expect(root.querySelector('.toggle')?.getAttribute('aria-expanded')).toBe('false');
  });

  it('uses Highlight borders in forced-colors mode when open', () => {
    const css = readFileSync('projects/tpi-ui/lib/disclosure/disclosure.css', 'utf8') as string;
    const fc = css.slice(css.indexOf('@media (forced-colors: active)'));
    expect(fc).toContain('.shell.is-section.is-open');
    expect(fc).toContain('border-color: Highlight');
    expect(fc).toContain('border-left: 4px solid Highlight');
  });
});
