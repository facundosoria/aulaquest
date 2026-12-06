import { describe, expect, it, vi } from 'vitest';
import { routeLaunchUri } from './launch-router';

function handlers() {
  return {
    pair: vi.fn(),
    author: vi.fn(),
    invalidAuthor: vi.fn(),
    review: vi.fn(),
    invalidReview: vi.fn(),
    open: vi.fn(),
  };
}

describe('routeLaunchUri', () => {
  it('sends a student pairing link to the pairing flow, untouched', () => {
    const h = handlers();
    routeLaunchUri('tpi-assessment://pair?code=7KQ2-M9XP', h);
    expect(h.pair).toHaveBeenCalledWith('tpi-assessment://pair?code=7KQ2-M9XP');
    expect(h.author).not.toHaveBeenCalled();
    expect(h.invalidAuthor).not.toHaveBeenCalled();
  });

  it('sends anything that is not an author link to the pairing flow, which rejects it itself', () => {
    const h = handlers();
    routeLaunchUri('tpi-assessment://authority?code=7KQ2-M9XP', h);
    routeLaunchUri('tpi-assessment://other', h);
    expect(h.pair).toHaveBeenCalledTimes(2);
    expect(h.author).not.toHaveBeenCalled();
  });

  it('starts the authoring launch with the code of a valid author link', () => {
    const h = handlers();
    routeLaunchUri('tpi-assessment://author?code=DEVP-ST22', h);
    expect(h.author).toHaveBeenCalledWith('DEVP-ST22');
    expect(h.pair).not.toHaveBeenCalled();
  });

  it('is case insensitive on the scheme and host, like the OS', () => {
    const h = handlers();
    routeLaunchUri('TPI-ASSESSMENT://AUTHOR/?code=DEVP-ST22', h);
    expect(h.author).toHaveBeenCalledWith('DEVP-ST22');
  });

  it.each([
    'tpi-assessment://author',
    'tpi-assessment://author?code=bad',
    'tpi-assessment://author?code=DEVP-ST22&evil=1',
    'tpi-assessment://author/../x?code=DEVP-ST22',
  ])('rejects the malformed author link %s without exchanging anything', (uri) => {
    const h = handlers();
    routeLaunchUri(uri, h);
    expect(h.invalidAuthor).toHaveBeenCalledOnce();
    expect(h.author).not.toHaveBeenCalled();
    expect(h.pair).not.toHaveBeenCalled();
  });

  it.each(['tpi-assessment-vm://open', 'tpi-assessment://open', 'TPI-ASSESSMENT-VM://OPEN/'])(
    'only opens the app for the open link %s, which carries nothing',
    (uri) => {
      const h = handlers();
      routeLaunchUri(uri, h);
      expect(h.open).toHaveBeenCalledOnce();
      expect(h.pair).not.toHaveBeenCalled();
      expect(h.author).not.toHaveBeenCalled();
    },
  );

  it.each([
    'tpi-assessment-vm://open?code=7KQ2-M9XP',
    'tpi-assessment-vm://open/x',
    'tpi-assessment-vm://opener',
    'other://open',
  ])('sends the look-alike %s to the pairing flow, which rejects it', (uri) => {
    const h = handlers();
    routeLaunchUri(uri, h);
    expect(h.open).not.toHaveBeenCalled();
    expect(h.pair).toHaveBeenCalledWith(uri);
  });

  it('starts reviewer mode with the code of a valid review link', () => {
    const h = handlers();
    routeLaunchUri('tpi-assessment://review?code=7KQ2-M9XP', h);
    expect(h.review).toHaveBeenCalledWith('7KQ2-M9XP', undefined);
    expect(h.pair).not.toHaveBeenCalled();
    expect(h.author).not.toHaveBeenCalled();
    expect(h.open).not.toHaveBeenCalled();
  });

  it('passes the signed ticket that comes with the code', () => {
    const h = handlers();
    routeLaunchUri('tpi-assessment://review?code=7KQ2-M9XP&ticket=abc.def', h);

    expect(h.review).toHaveBeenCalledWith('7KQ2-M9XP', 'abc.def');
  });

  it('is case insensitive on the scheme and host of the review link', () => {
    const h = handlers();
    routeLaunchUri('TPI-ASSESSMENT://REVIEW/?code=7KQ2-M9XP', h);
    expect(h.review).toHaveBeenCalledWith('7KQ2-M9XP', undefined);
  });

  it.each([
    'tpi-assessment://review',
    'tpi-assessment://review?code=bad',
    'tpi-assessment://review?code=7KQ2-M9XP&token=abc',
    'tpi-assessment://review/x?code=7KQ2-M9XP',
  ])('rejects the malformed review link %s without exchanging anything', (uri) => {
    const h = handlers();
    routeLaunchUri(uri, h);
    expect(h.invalidReview).toHaveBeenCalledOnce();
    expect(h.review).not.toHaveBeenCalled();
    expect(h.pair).not.toHaveBeenCalled();
    expect(h.author).not.toHaveBeenCalled();
  });

  it('does not take the microVM scheme as a review link', () => {
    const h = handlers();
    routeLaunchUri('tpi-assessment-vm://review?code=7KQ2-M9XP', h);
    expect(h.review).not.toHaveBeenCalled();
    expect(h.pair).toHaveBeenCalledWith('tpi-assessment-vm://review?code=7KQ2-M9XP');
  });
});
