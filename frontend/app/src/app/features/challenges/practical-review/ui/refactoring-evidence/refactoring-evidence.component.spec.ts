import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf } from '../../../../../testing/dom.testing';
import {
  RefactoringEvidenceView,
  refactoringEvidenceView,
} from '../../data-access/attempt-feedback.rules';

import { RefactoringEvidenceComponent } from './refactoring-evidence.component';

const view = (): RefactoringEvidenceView =>
  refactoringEvidenceView({
    behavior: { preserved: true, testsPassed: 8, testsTotal: 8 },
    maintainability: {
      baseline: {
        complexityScore: 40,
        styleScore: 60,
        cyclomaticComplexity: 12,
        maxNestingDepth: 4,
        complexityIssueCount: 2,
        styleIssueCount: 1,
      },
      submitted: {
        complexityScore: 50,
        styleScore: 58,
        cyclomaticComplexity: 9,
        maxNestingDepth: 3,
        complexityIssueCount: 1,
        styleIssueCount: 2,
      },
      delta: { complexityImprovementPct: 25, styleRegressionPct: 3.33 },
      thresholds: { minComplexityImprovementPct: 10, maxStyleRegressionPct: 5 },
      improved: true,
    },
    policyVersion: 1,
    testsSha: 'abcdef1234567890',
  })!;

describe('RefactoringEvidenceComponent', () => {
  let fixture: ComponentFixture<RefactoringEvidenceComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [RefactoringEvidenceComponent],
      providers: [provideSystemSettingsTesting(), provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(RefactoringEvidenceComponent);
  });

  const render = (
    patch: Partial<{
      evidence: RefactoringEvidenceView | null;
      loading: boolean;
      error: boolean;
      showAudit: boolean;
      llmGraded: boolean;
    }> = {},
  ): void => {
    fixture.componentRef.setInput('evidence', 'evidence' in patch ? patch.evidence : view());
    fixture.componentRef.setInput('loading', patch.loading ?? false);
    fixture.componentRef.setInput('error', patch.error ?? false);
    fixture.componentRef.setInput('showAudit', patch.showAudit ?? false);
    fixture.componentRef.setInput('llmGraded', patch.llmGraded ?? false);
    fixture.detectChanges();
  };

  it('shows the behavior and maintainability gates with their measurements', () => {
    render();

    const root = elementOf(fixture);
    expect(root.textContent).toContain('Preservado');
    expect(root.textContent).toContain('8 de 8');
    expect(root.textContent).toContain('Cumple la política');
    expect(root.textContent).toContain('Complejidad (0-100)');
    expect(root.textContent).toContain('Hallazgos de complejidad');
    expect(root.textContent).toContain('Hallazgos de estilo');
    expect(root.textContent).toContain('50');
    expect(root.textContent).toContain('25,00 %');
    expect(root.textContent).toContain('10 %');
    expect(root.textContent).not.toContain('cumple');
  });

  it('does not report an unknown behavior as a failed gate', () => {
    const unknown = refactoringEvidenceView({
      behavior: { testsPassed: 3, testsTotal: 4 },
      maintainability: { improved: true },
    })!;
    render({ evidence: unknown });

    const root = elementOf(fixture);
    expect(root.textContent).toContain('Sin evaluar');
    expect(root.textContent).not.toContain('No preservado');
  });

  it('uses danger for a failed deterministic gate and gold for the LLM grade', () => {
    const failed = refactoringEvidenceView({
      maintainability: { improved: false },
    })!;
    fixture.componentRef.setInput('evidence', failed);
    fixture.componentRef.setInput('llmGraded', false);
    expect(fixture.componentInstance.maintainabilityTone()).toBe('danger');

    fixture.componentRef.setInput('llmGraded', true);
    expect(fixture.componentInstance.maintainabilityTone()).toBe('gold');
  });

  it('shows the audit identifiers only when asked', () => {
    render({ showAudit: true });
    expect(elementOf(fixture).textContent).toContain('Versión de la política');
    expect(elementOf(fixture).textContent).toContain('abcdef1');

    render({ showAudit: false });
    expect(elementOf(fixture).textContent).not.toContain('Versión de la política');
  });

  it('explains that the correction has no metrics', () => {
    const empty = refactoringEvidenceView({
      behavior: { preserved: true, testsPassed: 1, testsTotal: 1 },
      maintainability: {
        baseline: {},
        submitted: {},
        delta: {},
        thresholds: {},
        improved: false,
      },
    })!;
    render({ evidence: empty });
    expect(elementOf(fixture).textContent).toContain(
      'No hay métricas de mantenibilidad disponibles para esta corrección.',
    );
  });

  it('keeps an unavailable issue count unavailable instead of turning it into zero', () => {
    const unavailable = refactoringEvidenceView({
      behavior: { preserved: true, testsPassed: 1, testsTotal: 1 },
      maintainability: {
        baseline: { complexityScore: 40, complexityIssueCount: null },
        submitted: { complexityScore: 50, complexityIssueCount: null },
        delta: {},
        thresholds: {},
        improved: true,
      },
    })!;
    render({ evidence: unavailable });

    expect(elementOf(fixture).textContent).toContain('Hallazgos de complejidad');
    expect(elementOf(fixture).textContent).toContain('—');
  });

  it('shows a loading skeleton while the correction is read', () => {
    render({ loading: true, evidence: null });
    expect(elementOf(fixture).querySelector('generic-skeleton')).not.toBeNull();
  });

  it('explains a failed read and offers a retry', () => {
    const retried = vi.fn();
    fixture.componentInstance.retry.subscribe(retried);
    render({ error: true, evidence: null });

    expect(elementOf(fixture).textContent).toContain(
      'No pudimos cargar la corrección de refactoring',
    );
    elementOf(fixture).querySelector<HTMLElement>('generic-callout generic-button')?.click();
    expect(retried).toHaveBeenCalledTimes(1);
  });
});
