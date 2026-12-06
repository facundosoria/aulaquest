import {
  ACCESS_DENIED,
  ASSESSMENT_DISABLED,
  EvidencePanelInput,
  evidenceErrorSlug,
  evidenceErrorStatus,
  normalizeConfidenceCounts,
  resolveEvidencePanelState,
} from './evidence-panel.state';

/**
 * Builds a valid panel input, overridable per test.
 * @param overrides input fields to override
 * @returns the panel input
 */
const validInput = (overrides: Partial<EvidencePanelInput> = {}): EvidencePanelInput => ({
  attemptIdPresent: true,
  summaryStatus: 200,
  hasSessions: true,
  errorType: undefined,
  ...overrides,
});

describe('Evidence panel state', () => {
  it('is loading while the summary has not arrived', () => {
    expect(resolveEvidencePanelState(validInput({ summaryStatus: undefined }))).toBe('loading');
  });

  it('is not-found when the attempt id is missing', () => {
    expect(resolveEvidencePanelState(validInput({ attemptIdPresent: false }))).toBe('not-found');
  });

  it('is ready with sessions, even before any event is loaded', () => {
    // Regression: the state must NOT wait for timeline items. Items load only once
    // the state is ready, so gating on them deadlocks the panel.
    expect(resolveEvidencePanelState(validInput())).toBe('ready');
  });

  it('is empty when the attempt has no sessions', () => {
    expect(resolveEvidencePanelState(validInput({ hasSessions: false }))).toBe('empty');
  });

  it('is forbidden on access-denied, by status or slug', () => {
    expect(resolveEvidencePanelState(validInput({ summaryStatus: 403 }))).toBe('forbidden');
    expect(resolveEvidencePanelState(validInput({ errorType: ACCESS_DENIED }))).toBe('forbidden');
  });

  it('is disabled on assessment-disabled', () => {
    expect(resolveEvidencePanelState(validInput({ errorType: ASSESSMENT_DISABLED }))).toBe(
      'disabled',
    );
  });

  it('is not-found on a 404', () => {
    expect(resolveEvidencePanelState(validInput({ summaryStatus: 404 }))).toBe('not-found');
  });

  it('is error on any other failure', () => {
    expect(resolveEvidencePanelState(validInput({ summaryStatus: 500 }))).toBe('error');
    expect(resolveEvidencePanelState(validInput({ summaryStatus: 429 }))).toBe('error');
  });

  it('normalizes the confidence counts to the three labels', () => {
    expect(normalizeConfidenceCounts({ ATTESTED: 3 })).toEqual({
      ATTESTED: 3,
      CORROBORATED: 0,
      CLIENT_REPORTED: 0,
    });
  });
});

describe('Evidence panel error readers', () => {
  it('reads the status of a raw HttpErrorResponse', () => {
    expect(evidenceErrorStatus({ status: 404 })).toBe(404);
  });

  it('reads the status of an ApiError, which carries it under problem', () => {
    // The auth interceptor wraps a problem+json into an ApiError; the status is
    // on `problem.status`, so reading `error.status` alone would miss it.
    expect(
      evidenceErrorStatus({ problem: { status: 503, type: 'x/y' }, slug: 'assessment-disabled' }),
    ).toBe(503);
  });

  it('reads the status of an unconverted problem body', () => {
    expect(evidenceErrorStatus({ status: 403, error: { status: 403 } })).toBe(403);
  });

  it('returns undefined for a value that carries no status', () => {
    expect(evidenceErrorStatus(new Error('network down'))).toBeUndefined();
    expect(evidenceErrorStatus(undefined)).toBeUndefined();
  });

  it('reads the slug of an ApiError from its slug field', () => {
    expect(
      evidenceErrorSlug({
        slug: 'access-denied',
        problem: { type: 'https://tpi.utn.frc/errors/access-denied' },
      }),
    ).toBe('access-denied');
  });

  it('reads the slug from the problem type when slug is null', () => {
    expect(
      evidenceErrorSlug({
        slug: null,
        problem: { type: 'https://tpi.utn.frc/errors/assessment-disabled' },
      }),
    ).toBe('assessment-disabled');
  });

  it('reads the slug from an unconverted problem body', () => {
    expect(
      evidenceErrorSlug({ error: { type: 'https://tpi.utn.frc/errors/attempt-not-found' } }),
    ).toBe('attempt-not-found');
  });

  it('returns undefined when there is no slug to read', () => {
    expect(evidenceErrorSlug(undefined)).toBeUndefined();
    expect(evidenceErrorSlug({ status: 500 })).toBeUndefined();
  });
});
