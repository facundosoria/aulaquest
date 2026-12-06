import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { VpcrReviewSubmissionResponse } from '../../data-access/review-challenge.models';
import { ReviewSubmissionSummaryComponent } from './review-submission-summary.component';

const submission: VpcrReviewSubmissionResponse = {
  id: 's-1',
  submissionId: 's-1',
  attemptId: 'a-1',
  summary: 'Looks good overall',
  decision: 'COMMENT_ONLY',
  submittedAt: '2026-01-01T00:00:00Z',
  status: 'SUBMITTED',
  comments: [
    {
      id: 'c-1',
      position: 1,
      targetType: 'FILE',
      filePath: 'src/Main.java',
      startLine: 2,
      endLine: 2,
      side: 'OLD',
      prPart: null,
      branchRole: null,
      severity: 'MAJOR',
      body: 'Review this line',
      suggestedFix: 'Rename the variable',
    },
  ],
  grade: {
    quality: 50,
    source: 'AUTOMATIC',
    gradedAt: '2026-01-02T00:00:00Z',
  },
};

describe('ReviewSubmissionSummaryComponent', () => {
  let fixture: ComponentFixture<ReviewSubmissionSummaryComponent>;
  let component: ReviewSubmissionSummaryComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ReviewSubmissionSummaryComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ReviewSubmissionSummaryComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('submission', submission);
    fixture.detectChanges();
  });

  it('renders the submitted review summary', () => {
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(component.data()).toEqual(submission);
    expect(text).toContain('Enviada');
    expect(text).toContain('Solo comentar');
    expect(text).toContain('Enviado:');
    expect(text).toContain('Looks good overall');
    expect(text).toContain('Review this line');
    expect(text).toContain('Rename the variable');
  });

  it('renders the automatic grade', () => {
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('Calificación automática');
    expect(text).toContain('50/100');
    expect(text).toContain('Calculada automáticamente');
  });

  it('renders the location of a FILE comment', () => {
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('src/Main.java · línea 2');
  });

  it('emits back when the student returns to the course', () => {
    let back = false;
    component.back.subscribe(() => (back = true));

    const button = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('button'),
    ).find(element => element.textContent?.includes('Volver'));
    button?.click();

    expect(back).toBe(true);
  });
});
