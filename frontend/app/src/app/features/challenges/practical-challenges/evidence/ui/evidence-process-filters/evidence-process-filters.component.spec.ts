import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { EvidenceMomentCounts } from '../../data-access/evidence-moments.models';
import { EvidenceProcessFiltersComponent } from './evidence-process-filters.component';

const TEXTS: Record<string, string> = {
  'evidencePanel.explorer.filters.label': 'Filter the trail',
  'evidencePanel.explorer.filters.searchLabel': 'Search the trail',
  'evidencePanel.explorer.filters.searchPlaceholder': 'Search a file, command or request…',
  'evidencePanel.explorer.filters.chips.all': 'All',
  'evidencePanel.explorer.filters.chips.ai': 'AI assistant',
  'evidencePanel.explorer.filters.chips.files': 'Files',
  'evidencePanel.explorer.filters.chips.terminal': 'Terminal',
  'evidencePanel.explorer.filters.chips.focus': 'App focus',
  'evidencePanel.explorer.filters.chips.session': 'Session and delivery',
  'evidencePanel.explorer.filters.signalsOnly': 'Only signals',
  'evidencePanel.explorer.filters.technical': 'Technical events',
  'evidencePanel.explorer.filters.technicalHidden': '{{ count }} hidden',
  'evidencePanel.explorer.filters.technicalShown': '{{ count }} shown',
};

const COUNTS: EvidenceMomentCounts = {
  all: 40,
  ai: 3,
  files: 12,
  terminal: 0,
  focus: 7,
  session: 4,
};

describe('EvidenceProcessFiltersComponent', () => {
  let fixture: ComponentFixture<EvidenceProcessFiltersComponent>;
  let root: HTMLElement;

  const render = (counts: EvidenceMomentCounts = COUNTS): void => {
    fixture.componentRef.setInput('counts', counts);
    fixture.componentRef.setInput('technicalCount', 280);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  };
  const chip = (label: string): HTMLButtonElement | undefined =>
    Array.from(root.querySelectorAll<HTMLButtonElement>('generic-filter-chips button')).find(
      button => button.textContent?.includes(label),
    );
  const checkbox = (index: number): HTMLInputElement =>
    root.querySelectorAll<HTMLInputElement>('generic-switch input')[index];

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n(TEXTS)] });
    fixture = TestBed.createComponent(EvidenceProcessFiltersComponent);
  });

  it('is one search landmark with the chips in order and their counts', () => {
    render();
    expect(root.querySelector('[role="search"]')?.getAttribute('aria-label')).toBe(
      'Filter the trail',
    );
    const labels = Array.from(
      root.querySelectorAll<HTMLButtonElement>('generic-filter-chips button'),
    ).map(button => button.textContent?.replace(/\s+/g, ' ').trim());
    expect(labels.length).toBe(6);
    expect(labels[0]).toContain('All');
    expect(labels[1]).toContain('AI assistant');
    expect(labels[5]).toContain('Session and delivery');
    expect(root.textContent).toContain('40');
  });

  it('disables an empty chip unless it is the active one', () => {
    render();
    expect(chip('Terminal')?.disabled).toBe(true);
    fixture.componentRef.setInput('category', 'terminal');
    fixture.detectChanges();
    expect(chip('Terminal')?.disabled).toBe(false);
  });

  it('writes the chosen chip into the category and goes back to all when it is cleared', () => {
    render();
    chip('Files')?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.category()).toBe('files');
    expect(chip('Files')?.getAttribute('aria-pressed')).toBe('true');

    chip('Files')?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.category()).toBe('all');
  });

  it('reads the category from the model', () => {
    render();
    fixture.componentRef.setInput('category', 'focus');
    fixture.detectChanges();
    expect(chip('App focus')?.getAttribute('aria-pressed')).toBe('true');
    expect(chip('All')?.getAttribute('aria-pressed')).toBe('false');
  });

  it('writes the search text into the query', () => {
    render();
    const input = root.querySelector<HTMLInputElement>('generic-search-field input');
    expect(input?.getAttribute('placeholder')).toBe('Search a file, command or request…');
    if (input) {
      input.value = 'App.tsx';
      input.dispatchEvent(new Event('input'));
    }
    fixture.detectChanges();
    expect(fixture.componentInstance.query()).toBe('App.tsx');
  });

  it('toggles only signals and technical events, and says the technical count', () => {
    render();
    expect(root.textContent).toContain('Only signals');
    expect(root.textContent).toContain('280');
    expect(root.textContent).toContain('280 hidden');

    checkbox(0).click();
    fixture.detectChanges();
    expect(fixture.componentInstance.signalsOnly()).toBe(true);
    expect(fixture.componentInstance.showTechnical()).toBe(false);

    checkbox(1).click();
    fixture.detectChanges();
    expect(fixture.componentInstance.showTechnical()).toBe(true);
    expect(root.textContent).toContain('280 shown');
  });

  it('puts the cursor in the search field', () => {
    render();
    document.body.appendChild(root);
    fixture.componentInstance.focusSearch();
    expect(document.activeElement).toBe(root.querySelector('generic-search-field input'));
    root.remove();
  });
});
