import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { DEFAULT_SYSTEM_SETTINGS } from '../../../../../core/config/system-settings';
import { SystemSettingsService } from '../../../../../core/config/system-settings/system-settings.service';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import {
  RefactoringBaseline,
  RefactoringMetrics,
  RefactoringPreview,
} from '../../data-access/challenge-authoring.models';

import { RefactoringBaselinePanelComponent } from './refactoring-baseline-panel.component';

const METRICS: RefactoringMetrics = {
  complexityScore: 45,
  styleScore: 70,
  cyclomaticComplexity: 12,
  maxNestingDepth: 3,
  complexityIssueCount: 4,
  styleIssueCount: 1,
};

const DRAFT_METRICS: RefactoringMetrics = {
  complexityScore: 52.5,
  styleScore: 70,
  cyclomaticComplexity: 10,
  maxNestingDepth: 3,
  complexityIssueCount: 2,
  styleIssueCount: 1,
};

const baseline = (overrides: Partial<RefactoringBaseline> = {}): RefactoringBaseline => ({
  baselineId: 'baseline-1',
  status: 'READY',
  templateCommitSha: 'template-sha',
  testsCommitSha: 'tests-sha',
  failingTests: [],
  passingTests: ['ar.edu.utn.MainTest#works'],
  metrics: METRICS,
  reason: null,
  requestedAt: '2026-01-01T00:00:00Z',
  completedAt: '2026-01-01T00:00:10Z',
  ...overrides,
});

const preview = (overrides: Partial<RefactoringPreview> = {}): RefactoringPreview => ({
  previewId: 'preview-1',
  status: 'READY',
  metrics: DRAFT_METRICS,
  baselineMetrics: METRICS,
  complexityImprovementPct: 16.67,
  styleRegressionPct: 0,
  minComplexityImprovementPct: 10,
  maxStyleRegressionPct: 0,
  failingTests: [],
  passingTests: ['ar.edu.utn.MainTest#works'],
  reason: null,
  requestedAt: '2026-01-01T00:00:00Z',
  completedAt: '2026-01-01T00:00:05Z',
  ...overrides,
});

describe('RefactoringBaselinePanelComponent', () => {
  let fixture: ComponentFixture<RefactoringBaselinePanelComponent>;
  let settings: SystemSettingsStub;

  beforeEach(() => {
    settings = createSystemSettingsStub();
    TestBed.configureTestingModule({
      imports: [RefactoringBaselinePanelComponent],
      providers: [provideSpanishI18n(), { provide: SystemSettingsService, useValue: settings }],
    });
    fixture = TestBed.createComponent(RefactoringBaselinePanelComponent);
  });

  const render = (): void => fixture.detectChanges();

  it('shows baseline, draft and delta metrics with the thresholds', () => {
    fixture.componentRef.setInput('baseline', baseline());
    fixture.componentRef.setInput('preview', preview());
    render();

    const baselineColumn = elementOf(fixture).querySelector(
      '[data-testid="refactoring-baseline-metrics"]',
    );
    const draftColumn = elementOf(fixture).querySelector(
      '[data-testid="refactoring-draft-metrics"]',
    );
    const deltaColumn = elementOf(fixture).querySelector(
      '[data-testid="refactoring-delta-metrics"]',
    );

    expect(baselineColumn?.textContent).toContain('45');
    expect(draftColumn?.textContent).toContain('52,5');
    expect(deltaColumn?.textContent).toContain('16,67 %');
    expect(deltaColumn?.textContent).toContain('mínimo 10 %');
    expect(deltaColumn?.textContent).toContain('cumple');
    expect(deltaColumn?.textContent).toContain('máximo 0 %');
  });

  it('uses the regional number format of the system settings', () => {
    settings.settings.set({ ...DEFAULT_SYSTEM_SETTINGS, numberLocale: 'en-US' });
    fixture.componentRef.setInput('baseline', baseline());
    fixture.componentRef.setInput('preview', preview());
    render();

    const draftColumn = elementOf(fixture).querySelector(
      '[data-testid="refactoring-draft-metrics"]',
    );
    const deltaColumn = elementOf(fixture).querySelector(
      '[data-testid="refactoring-delta-metrics"]',
    );

    expect(draftColumn?.textContent).toContain('52.5');
    expect(deltaColumn?.textContent).toContain('16.67 %');
  });

  it('does not present the saved baseline when the preview has no comparable one', () => {
    fixture.componentRef.setInput('baseline', baseline());
    fixture.componentRef.setInput('preview', preview({ baselineMetrics: null }));
    render();

    const baselineColumn = elementOf(fixture).querySelector(
      '[data-testid="refactoring-baseline-metrics"]',
    );

    expect(baselineColumn?.textContent).not.toContain('45');
    expect(
      elementOf(fixture).querySelector('[data-testid="refactoring-no-baseline"]'),
    ).not.toBeNull();
  });

  it('lists the tests that fail and pass in the saved validation and the draft', () => {
    fixture.componentRef.setInput(
      'baseline',
      baseline({ failingTests: ['LibraryTest#fails'], passingTests: ['LibraryTest#works'] }),
    );
    fixture.componentRef.setInput(
      'preview',
      preview({
        failingTests: ['LibraryTest#stillFails'],
        passingTests: ['LibraryTest#alsoWorks'],
      }),
    );
    render();

    expect(
      elementOf(fixture).querySelector('[data-testid="refactoring-baseline-failing"]')?.textContent,
    ).toContain('LibraryTest#fails');
    expect(
      elementOf(fixture).querySelector('[data-testid="refactoring-baseline-passing"]')?.textContent,
    ).toContain('LibraryTest#works');
    expect(
      elementOf(fixture).querySelector('[data-testid="refactoring-preview-failing"]')?.textContent,
    ).toContain('LibraryTest#stillFails');
    expect(
      elementOf(fixture).querySelector('[data-testid="refactoring-preview-passing"]')?.textContent,
    ).toContain('LibraryTest#alsoWorks');
  });

  it('never renders the backend reason text', () => {
    fixture.componentRef.setInput(
      'baseline',
      baseline({
        status: 'INVALID',
        reason: 'The starter does not pass every hidden regression test',
      }),
    );
    render();

    expect(textOf(fixture)).not.toContain('The starter does not pass every hidden regression test');
  });

  it('shows the required files that are still missing', () => {
    fixture.componentRef.setInput('missingFiles', ['tests/refactoring.yml', 'pom.xml']);
    render();

    const callout = elementOf(fixture).querySelector('[data-testid="refactoring-missing"]');
    expect(callout?.textContent).toContain('tests/refactoring.yml');
    expect(callout?.textContent).toContain('pom.xml');
  });

  it('marks a preview computed from an older draft as stale', () => {
    fixture.componentRef.setInput('preview', preview());
    fixture.componentRef.setInput('stale', true);
    render();

    expect(
      elementOf(fixture).querySelector('[data-testid="refactoring-preview-stale"]'),
    ).not.toBeNull();
  });

  it('explains that there are no metrics yet', () => {
    fixture.componentRef.setInput('baseline', null);
    render();

    expect(textOf(fixture)).toContain('Todavía no hay métricas');
    expect(
      elementOf(fixture).querySelector('[data-testid="refactoring-baseline-metrics"]'),
    ).toBeNull();
  });

  it('does not present metrics of an INVALID baseline as the baseline', () => {
    fixture.componentRef.setInput('baseline', baseline({ status: 'INVALID' }));
    fixture.componentRef.setInput('preview', preview({ status: 'INVALID', baselineMetrics: null }));
    render();

    expect(
      elementOf(fixture).querySelector('[data-testid="refactoring-no-baseline"]'),
    ).not.toBeNull();
    const baselineColumn = elementOf(fixture).querySelector(
      '[data-testid="refactoring-baseline-metrics"]',
    );
    expect(baselineColumn?.textContent).not.toContain('45');
    expect(
      elementOf(fixture).querySelector('[data-testid="refactoring-draft-metrics"]')?.textContent,
    ).toContain('52,5');
  });

  it('exposes the metric sections as named headings', () => {
    fixture.componentRef.setInput('baseline', baseline());
    render();

    expect(elementOf(fixture).querySelector('#refactoring-metrics-title')?.textContent).toContain(
      'Métricas de mantenibilidad',
    );
    expect(elementOf(fixture).querySelector('#refactoring-baseline-tests')?.textContent).toContain(
      'Tests de la validación guardada',
    );
  });
});
