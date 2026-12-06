import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { tooltipOf } from '../../../testing/tooltip.testing';
import { AgentCitation } from '../../agent/agent.models';
import { AgentSourcesComponent } from './agent-sources.component';

describe('AgentSourcesComponent', () => {
  beforeEach(() => vi.stubGlobal('matchMedia', () => ({ matches: true })));
  afterEach(() => vi.unstubAllGlobals());

  let fixture: ComponentFixture<AgentSourcesComponent>;
  let component: AgentSourcesComponent;

  function render(citations: readonly AgentCitation[], collapsible = true): HTMLElement {
    TestBed.configureTestingModule({
      imports: [AgentSourcesComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AgentSourcesComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('citations', citations);
    fixture.componentRef.setInput('collapsibleExcerpts', collapsible);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const sampleCitations: readonly AgentCitation[] = [
    { documentName: 'apunte.pdf', pageNumber: 3, excerpt: 'Una pila es LIFO.' },
    { documentName: 'apunte.pdf', pageNumber: 5, excerpt: 'Push y pop.' },
    { documentName: 'TUP_4C_PIV_BE_TEO_U3_Docker.pdf', excerpt: 'Docker Daemon.' },
  ];

  it('keeps an opened source open by what it is when the list of citations changes', () => {
    const host = render(sampleCitations);
    host.querySelector<HTMLButtonElement>('.agent-sources-toggle')?.click();
    fixture.detectChanges();
    host.querySelectorAll<HTMLButtonElement>('.source-toggle')[0].click();
    fixture.detectChanges();

    const other: AgentCitation = { documentName: 'otro.pdf', pageNumber: 1, excerpt: 'Otro.' };
    fixture.componentRef.setInput('citations', [other, sampleCitations[0]]);
    fixture.detectChanges();

    const toggles = host.querySelectorAll<HTMLButtonElement>('.source-toggle');
    expect(toggles[0].getAttribute('aria-expanded')).toBe('false');
    expect(toggles[1].getAttribute('aria-expanded')).toBe('true');
  });

  it('opens only one of two excerpts of the same page that carry no chunk index', () => {
    const host = render([
      { documentName: 'apunte.pdf', pageNumber: 3, excerpt: 'Una pila es LIFO.' },
      { documentName: 'apunte.pdf', pageNumber: 3, excerpt: 'Una cola es FIFO.' },
    ]);
    host.querySelector<HTMLButtonElement>('.agent-sources-toggle')?.click();
    fixture.detectChanges();

    host.querySelectorAll<HTMLButtonElement>('.source-toggle')[0].click();
    fixture.detectChanges();

    const toggles = host.querySelectorAll<HTMLButtonElement>('.source-toggle');
    expect(toggles[0].getAttribute('aria-expanded')).toBe('true');
    expect(toggles[1].getAttribute('aria-expanded')).toBe('false');
  });

  it('opens only one of two identical citations', () => {
    const same: AgentCitation = { documentName: 'apunte.pdf', pageNumber: 3, excerpt: 'Una pila.' };
    const host = render([same, { ...same }]);
    host.querySelector<HTMLButtonElement>('.agent-sources-toggle')?.click();
    fixture.detectChanges();

    host.querySelectorAll<HTMLButtonElement>('.source-toggle')[1].click();
    fixture.detectChanges();

    const toggles = host.querySelectorAll<HTMLButtonElement>('.source-toggle');
    expect(toggles[0].getAttribute('aria-expanded')).toBe('false');
    expect(toggles[1].getAttribute('aria-expanded')).toBe('true');
  });

  it('forgets an opened source that is no longer in the list', () => {
    const host = render(sampleCitations);
    host.querySelector<HTMLButtonElement>('.agent-sources-toggle')?.click();
    fixture.detectChanges();
    host.querySelectorAll<HTMLButtonElement>('.source-toggle')[0].click();
    fixture.detectChanges();

    fixture.componentRef.setInput('citations', [sampleCitations[1]]);
    fixture.detectChanges();
    fixture.componentRef.setInput('citations', sampleCitations);
    fixture.detectChanges();

    // It came back: it was forgotten while away, so it starts folded.
    expect(host.querySelectorAll('.source-toggle')[0].getAttribute('aria-expanded')).toBe('false');
  });

  it('by default shows every excerpt at once and keeps the toggle on top, as before', () => {
    const host = render(sampleCitations, false);
    host.querySelector<HTMLButtonElement>('.agent-sources-toggle')?.click();
    fixture.detectChanges();

    expect(host.querySelectorAll('.source-toggle').length).toBe(0);
    expect([...host.querySelectorAll('.source-excerpt')].map(e => e.textContent?.trim())).toEqual([
      'Una pila es LIFO.',
      'Push y pop.',
      'Docker Daemon.',
    ]);
    expect(host.querySelector('.agent-sources')?.classList).not.toContain('is-collapsible');
  });

  describe('scrolling to what opened', () => {
    const scrolled = (): Element[] => {
      const spy = Element.prototype.scrollIntoView as unknown as ReturnType<typeof vi.fn>;
      return spy.mock.contexts as Element[];
    };

    beforeEach(() => {
      Element.prototype.scrollIntoView = vi.fn();
    });

    // jsdom has no scrollIntoView: leave it as it was found.
    afterEach(() => void Reflect.deleteProperty(Element.prototype, 'scrollIntoView'));

    it('brings the opened content into view in the default mode, as it always did', async () => {
      const host = render(sampleCitations, false);

      host.querySelector<HTMLButtonElement>('.agent-sources-toggle')?.click();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(scrolled().map(el => el.className)).toEqual(['agent-sources-content']);
    });

    it('brings the toggle under the last excerpt into view when the excerpts collapse', async () => {
      const host = render(sampleCitations, true);

      host.querySelector<HTMLButtonElement>('.agent-sources-toggle')?.click();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(scrolled().map(el => el.classList.contains('agent-sources-toggle'))).toEqual([true]);
    });
  });

  it('draws nothing when the answer has no sources', () => {
    const host = render([]);

    expect(host.querySelector('.agent-sources')).toBeNull();
    expect(host.querySelector('button')).toBeNull();
  });

  it('renders a collapsed toggle button with chevron, aria-label and tooltip by default', () => {
    const host = render(sampleCitations);

    const button = host.querySelector<HTMLButtonElement>('.agent-sources-toggle');
    expect(button).not.toBeNull();
    expect(button?.getAttribute('aria-label')).toBe('Ver fragmentos de las fuentes');
    expect(button?.getAttribute('aria-expanded')).toBe('false');

    const tooltip = host.querySelector('generic-tooltip');
    expect(tooltip).not.toBeNull();

    button?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();
    expect(tooltipOf(button)?.textContent?.trim()).toBe('Ver fuentes');

    // The sources list is not shown while collapsed
    expect(host.querySelector('.sources')).toBeNull();
  });

  it('reveals the sources on hover (mouseenter) and hides them on mouseleave', () => {
    const host = render(sampleCitations);
    const container = host.querySelector<HTMLElement>('.agent-sources')!;

    // Hover
    container.dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();

    expect(component.isOpen()).toBe(true);
    const sources = host.querySelectorAll('.source');
    expect(sources.length).toBe(3);
    expect(sources[0].textContent).toContain('apunte.pdf');
    expect(sources[0].textContent).toContain('pág. 3');
    expect(sources[2].textContent).toContain('TUP_4C_PIV_BE_TEO_U3_Docker.pdf');
    // Only the names show; each excerpt opens on its own and the others stay closed.
    expect(host.querySelector('.source-excerpt')).toBeNull();
    const toggles = host.querySelectorAll<HTMLButtonElement>('.source-toggle');
    expect(toggles[0].getAttribute('aria-expanded')).toBe('false');
    toggles[0].click();
    fixture.detectChanges();
    expect(toggles[0].getAttribute('aria-expanded')).toBe('true');
    expect(sources[0].textContent).toContain('Una pila es LIFO.');
    expect(sources[2].textContent).not.toContain('Docker Daemon.');
    toggles[0].click();
    fixture.detectChanges();
    expect(host.querySelector('.source-excerpt')).toBeNull();

    const chevron = host.querySelector('.agent-sources-chevron');
    expect(chevron?.classList).toContain('is-open');

    // Mouse leave: it closes after a short pause, not at once
    vi.useFakeTimers();
    container.dispatchEvent(new MouseEvent('mouseleave'));
    expect(component.isOpen()).toBe(true);
    vi.advanceTimersByTime(150);
    fixture.detectChanges();
    vi.useRealTimers();

    expect(component.isOpen()).toBe(false);
    expect(host.querySelector('.sources')).toBeNull();
  });

  it('keeps the sources open when the mouse comes back before the pause ends', () => {
    const host = render(sampleCitations);
    const container = host.querySelector<HTMLElement>('.agent-sources')!;

    vi.useFakeTimers();
    container.dispatchEvent(new MouseEvent('mouseenter'));
    container.dispatchEvent(new MouseEvent('mouseleave'));
    container.dispatchEvent(new MouseEvent('mouseenter'));
    vi.advanceTimersByTime(300);
    vi.useRealTimers();

    expect(component.isOpen()).toBe(true);
  });

  it('does not open on hover where the device cannot hover, only on click', () => {
    vi.stubGlobal('matchMedia', () => ({ matches: false }));
    const host = render(sampleCitations);
    const container = host.querySelector<HTMLElement>('.agent-sources')!;

    container.dispatchEvent(new MouseEvent('mouseenter'));
    expect(component.isOpen()).toBe(false);

    host.querySelector<HTMLButtonElement>('.agent-sources-toggle')!.click();
    expect(component.isOpen()).toBe(true);
    vi.unstubAllGlobals();
  });

  it('pins the sources open on click so they stay open after mouseleave, and closes on next click', () => {
    const host = render(sampleCitations);
    const button = host.querySelector<HTMLButtonElement>('.agent-sources-toggle')!;
    const container = host.querySelector<HTMLElement>('.agent-sources')!;

    // Click pins open
    button.click();
    fixture.detectChanges();

    expect(component.isOpen()).toBe(true);
    expect(button.getAttribute('aria-expanded')).toBe('true');
    expect(host.querySelector('.sources')).not.toBeNull();

    // Mouse leave does NOT close while pinned
    vi.useFakeTimers();
    container.dispatchEvent(new MouseEvent('mouseleave'));
    vi.advanceTimersByTime(300);
    vi.useRealTimers();
    fixture.detectChanges();

    expect(component.isOpen()).toBe(true);
    expect(host.querySelector('.sources')).not.toBeNull();

    // Second click unpins and closes
    button.click();
    fixture.detectChanges();

    expect(component.isOpen()).toBe(false);
    expect(button.getAttribute('aria-expanded')).toBe('false');
    expect(host.querySelector('.sources')).toBeNull();
  });

  it('closes pinned sources when Escape key is pressed', () => {
    const host = render(sampleCitations);
    const button = host.querySelector<HTMLButtonElement>('.agent-sources-toggle')!;

    button.click();
    fixture.detectChanges();
    expect(component.isOpen()).toBe(true);

    button.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();

    expect(component.isOpen()).toBe(false);
    expect(host.querySelector('.sources')).toBeNull();
  });

  it('closes sources opened only by hover on Escape, without letting the key reach other layers', () => {
    const host = render(sampleCitations);
    host.querySelector<HTMLElement>('.agent-sources')!.dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();
    expect(component.isOpen()).toBe(true);

    const reached = vi.fn();
    document.addEventListener('keydown', reached);
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    document.removeEventListener('keydown', reached);
    fixture.detectChanges();

    expect(component.isOpen()).toBe(false);
    expect(reached).not.toHaveBeenCalled();
  });

  it('lets Escape through to other layers while the sources are closed', () => {
    render(sampleCitations);
    const reached = vi.fn();
    document.addEventListener('keydown', reached);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    document.removeEventListener('keydown', reached);

    expect(reached).toHaveBeenCalledOnce();
  });
});
