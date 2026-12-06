import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import { ReviewSubmissionService } from '../../data-access/review-submission.service';
import { VpcrReviewSubmissionResponse } from '../../data-access/review-challenge.models';
import { VpcrTeacherSubmissionComponent } from './vpcr-teacher-submission.component';

function resourceOf<T>(value: T | undefined): {
  hasValue: () => boolean;
  value: () => T | undefined;
  isLoading: () => boolean;
  error: () => unknown;
  reload: () => void;
} {
  const current = signal<T | undefined>(value);
  return {
    hasValue: (): boolean => current() !== undefined,
    value: current,
    isLoading: signal(false).asReadonly(),
    error: signal<unknown>(undefined).asReadonly(),
    reload: vi.fn(),
  };
}

const review: VpcrReviewSubmissionResponse = {
  id: 's1',
  submissionId: 's1',
  attemptId: 'a1',
  summary: 'Summary',
  decision: 'REQUEST_CHANGES',
  submittedAt: '2026-01-01T00:00:00Z',
  status: 'SUBMITTED',
  grade: {
    quality: 50,
    source: 'AUTOMATIC',
    gradedAt: '2026-01-02T00:00:00Z',
  },
  comments: [
    {
      id: 'c1',
      position: 0,
      filePath: 'src/Main.java',
      targetType: 'FILE',
      startLine: 2,
      endLine: 4,
      side: 'NEW',
      prPart: null,
      branchRole: null,
      severity: 'BLOCKER',
      body: 'Body',
      suggestedFix: null,
    },
    {
      id: 'c2',
      position: 1,
      filePath: null,
      targetType: 'PR_MESSAGE',
      startLine: null,
      endLine: null,
      side: null,
      prPart: 'BRANCH',
      branchRole: 'SOURCE',
      severity: 'MAJOR',
      body: 'Branch body',
      suggestedFix: 'Fix',
    },
  ],
};

describe('VpcrTeacherSubmissionComponent', () => {
  let fixture: ComponentFixture<VpcrTeacherSubmissionComponent>;
  let component: VpcrTeacherSubmissionComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [VpcrTeacherSubmissionComponent],
      providers: [
        provideFakeI18n(),
        {
          provide: ReviewSubmissionService,
          useValue: { teacherSubmission: vi.fn(() => resourceOf(review)) },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(VpcrTeacherSubmissionComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('attemptId', 'a1');
    fixture.detectChanges();
  });

  it('reads the teacher projection', () => {
    expect(component.submission()?.submissionId).toBe('s1');
    expect(component.submission()?.comments).toHaveLength(2);
  });

  it('formats FILE and PR_MESSAGE locations', () => {
    const comments = component.submission()?.comments ?? [];
    expect(component.commentLocation(comments[0])).toContain('src/Main.java');
    expect(component.commentLocation(comments[0])).toContain('vpcr.commentRange');
    expect(component.commentLocation(comments[1])).toContain('vpcr.prPartBranch');
  });

  it('renders the automatic grade', () => {
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('50/100');
  });

  it('labels the decision it was sent with', () => {
    expect(component.decisionLabel('REQUEST_CHANGES')).toBe('vpcr.decisionRequestChanges');
  });
});
