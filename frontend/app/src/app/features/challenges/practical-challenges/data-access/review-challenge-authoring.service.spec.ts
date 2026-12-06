import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { ReviewChallengeAuthoringService } from './review-challenge-authoring.service';
import {
  DEFAULT_VPCR_LANGUAGE,
  VpcrAnchorPreviewRequest,
  VpcrReviewChallengeRequest,
} from './review-challenge.models';

const request: VpcrReviewChallengeRequest = {
  title: 'Review',
  statement: 'Find the bug',
  pullRequest: {
    number: 7,
    title: 'Change',
    description: 'Description',
    author: 'ana',
    state: 'OPEN',
    headBranch: 'feature/a',
    baseBranch: 'develop',
  },
  conventions: ['One convention'],
  language: DEFAULT_VPCR_LANGUAGE,
  lockVersion: 3,
  files: [{ path: 'src/Main.java', originalContent: 'old', modifiedContent: 'new' }],
  expectedFindings: [
    {
      title: 'Finding',
      severity: 'MAJOR',
      filePath: 'src/Main.java',
      explanation: null,
      anchors: [
        {
          side: 'NEW',
          startLine: 1,
          endLine: 2,
          diffHash: 'vpcr-diff-v1:sha256:abc',
          fingerprint: 'vpcr-anchor-v1:sha256:def',
        },
      ],
    },
  ],
};

describe('ReviewChallengeAuthoringService', () => {
  let service: ReviewChallengeAuthoringService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(ReviewChallengeAuthoringService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('saves the draft with snake_case fields and the lock version', () => {
    service.saveDraft('challenge-1', request).subscribe();

    const req = http.expectOne('/api/practical-challenge/challenges/challenge-1/review-content');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toMatchObject({
      lock_version: 3,
      pull_request: {
        head_branch: 'feature/a',
        base_branch: 'develop',
      },
      files: [{ path: 'src/Main.java', original_content: 'old', modified_content: 'new' }],
      expected_findings: [
        {
          file_path: 'src/Main.java',
          anchors: [{ start_line: 1, end_line: 2, diff_hash: 'vpcr-diff-v1:sha256:abc' }],
        },
      ],
    });
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({
      title: 'Review',
      statement: 'Find the bug',
      pull_request: { number: 7, state: 'OPEN' },
      conventions: [],
      files: [],
      content_version_id: 'v-1',
      version_number: 1,
      lock_version: 4,
      status: 'DRAFT',
      content_hash: null,
      diff_hash: 'diff',
      problems: [],
      warnings: [],
      expected_findings: [],
    });
  });

  it('previews with the review-content preview URL', () => {
    service.preview('challenge-1', request).subscribe();

    const req = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/review-content/preview',
    );
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toMatchObject({ title: 'Review' });
    req.flush({ files: [], warnings: [], diff_hash: 'diff-1' });
  });

  it('previews an anchor and reads the camelCase response', () => {
    const anchorRequest: VpcrAnchorPreviewRequest = {
      content: request,
      anchor: { filePath: 'src/Main.java', side: 'NEW', startLine: 1, endLine: 2 },
    };
    let result: { diffHash?: string; valid?: boolean } | undefined;
    service.anchorPreview('challenge-1', anchorRequest).subscribe(value => (result = value));

    const req = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/review-content/anchors/preview',
    );
    expect(req.request.body).toMatchObject({
      anchor: { file_path: 'src/Main.java', start_line: 1, end_line: 2 },
    });
    req.flush({
      diff_hash: 'diff-1',
      fingerprint: 'fp-1',
      valid: true,
      problems: [],
    });

    expect(result?.diffHash).toBe('diff-1');
    expect(result?.valid).toBe(true);
  });

  it('marks the content ready without a body', () => {
    service.markReady('challenge-1').subscribe();

    const req = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/review-content/ready',
    );
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toBeNull();
    req.flush({ status: 'READY', version_number: 1 });
  });

  it('reads the authoring aggregate from the review-content URL', () => {
    const resource = TestBed.runInInjectionContext(() => service.getAuthoring(() => 'challenge-1'));
    resource.value();
    TestBed.tick();
    const req = http.expectOne('/api/practical-challenge/challenges/challenge-1/review-content');
    req.flush({
      title: 'Review',
      files: [],
      content_version_id: 'v-1',
      version_number: 1,
      lock_version: 4,
      status: 'DRAFT',
      expected_findings: [],
    });

    expect(req.request.method).toBe('GET');
  });

  it('reads content status from the status resource', () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.contentStatus(() => 'challenge-1'),
    );
    resource.value();
    TestBed.tick();
    const req = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/review-content/status',
    );
    req.flush({ content_ready: true, version_number: 2 });

    expect(req.request.method).toBe('GET');
  });
});
