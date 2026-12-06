import { describe, expect, it } from 'vitest';

import {
  canonicalYouTubeWatchUrl,
  parseYouTubeUrl,
  resolveExternalContent,
  syncYouTubeLink,
  type YouTubeVideoLink,
} from './youtube-url';

describe('syncYouTubeLink', () => {
  const home = 'https://www.youtube.com/';
  const base = { type: 'LINK', url: home, autoSwitched: false } as const;

  it('keeps the not-a-video warning back only while the address is being typed', () => {
    expect(syncYouTubeLink({ ...base, trigger: 'change' }).notice).toBeNull();
    expect(syncYouTubeLink({ ...base, trigger: 'focusout' }).notice).toEqual({
      kind: 'not-a-video',
    });
    expect(syncYouTubeLink({ ...base, trigger: 'pick' }).notice).toEqual({ kind: 'not-a-video' });
  });
});

function video(link: unknown): YouTubeVideoLink {
  if (typeof link !== 'object' || link === null || !('kind' in link) || link.kind !== 'video') {
    throw new Error('Expected a YouTube video');
  }
  return link as YouTubeVideoLink;
}

describe('parseYouTubeUrl', () => {
  it.each([
    ['https://www.youtube.com/watch?v=dQw4w9WgXcQ', 'dQw4w9WgXcQ', false],
    ['https://youtube.com/watch?v=dQw4w9WgXcQ', 'dQw4w9WgXcQ', false],
    ['https://m.youtube.com/watch?v=dQw4w9WgXcQ', 'dQw4w9WgXcQ', false],
    ['https://music.youtube.com/watch?v=dQw4w9WgXcQ', 'dQw4w9WgXcQ', false],
    ['https://gaming.youtube.com/watch?v=dQw4w9WgXcQ', 'dQw4w9WgXcQ', false],
    ['https://youtu.be/dQw4w9WgXcQ', 'dQw4w9WgXcQ', false],
    ['https://www.youtu.be/dQw4w9WgXcQ', 'dQw4w9WgXcQ', false],
    ['https://www.youtube.com/shorts/dQw4w9WgXcQ', 'dQw4w9WgXcQ', false],
    ['https://www.youtube.com/embed/dQw4w9WgXcQ', 'dQw4w9WgXcQ', false],
    ['https://www.youtube.com/live/dQw4w9WgXcQ', 'dQw4w9WgXcQ', false],
    ['https://www.youtube.com/v/dQw4w9WgXcQ', 'dQw4w9WgXcQ', true],
    ['https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ', 'dQw4w9WgXcQ', true],
    ['https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123', 'dQw4w9WgXcQ', false],
    ['https://WWW.YOUTUBE.COM/watch?v=dQw4w9WgXcQ', 'dQw4w9WgXcQ', false],
    ['www.youtube.com/watch?v=dQw4w9WgXcQ', 'dQw4w9WgXcQ', false],
    ['  https://youtu.be/dQw4w9WgXcQ  ', 'dQw4w9WgXcQ', false],
  ])('reads %s as the video %s', (url, videoId, needsCanonicalUrl) => {
    expect(parseYouTubeUrl(url)).toEqual({
      kind: 'video',
      videoId,
      startSeconds: null,
      needsCanonicalUrl,
    });
  });

  it.each([
    ['https://youtu.be/dQw4w9WgXcQ?t=90', 90],
    ['https://youtu.be/dQw4w9WgXcQ?t=90s', 90],
    ['https://youtu.be/dQw4w9WgXcQ?t=1m30s', 90],
    ['https://youtu.be/dQw4w9WgXcQ?t=1h2m3s', 3723],
    ['https://www.youtube.com/watch?v=dQw4w9WgXcQ&start=45', 45],
    ['https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=0', null],
    ['https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=soon', null],
  ])('reads the start time of %s', (url, startSeconds) => {
    expect(parseYouTubeUrl(url)).toMatchObject({ kind: 'video', startSeconds });
  });

  it.each([
    'https://www.youtube.com',
    'https://youtube.com',
    'https://www.youtube.com/',
    'https://www.youtube.com/@canal',
    'https://www.youtube.com/c/canal',
    'https://www.youtube.com/user/canal',
    'https://www.youtube.com/playlist?list=PL123',
    'https://www.youtube.com/watch?list=PL123',
    'https://www.youtube.com/watch?v=short',
    'https://youtu.be/',
    'https://youtu.be/short',
    'https://www.youtube.com/embed/videoseries?list=PL123',
    'https://www.youtube.com/embed/live_stream',
    'https://www.youtube.com/results?search_query=angular',
    'https://www.youtube.com/feed/subscriptions',
  ])('rejects the YouTube page %s, which is not a video', url => {
    expect(parseYouTubeUrl(url)).toEqual({ kind: 'youtube-not-a-video' });
  });

  it.each([
    'https://vimeo.com/76979871',
    'https://example.com/watch?v=dQw4w9WgXcQ',
    'https://notyoutube.com/watch?v=dQw4w9WgXcQ',
    'https://youtube.com.evil.com/watch?v=dQw4w9WgXcQ',
    'https://youtube.co/watch?v=dQw4w9WgXcQ',
    'javascript:alert(1)',
    'ftp://youtube.com/x',
    'no es una url',
    '',
  ])('leaves the foreign address %s out of YouTube', url => {
    expect(parseYouTubeUrl(url)).toEqual({ kind: 'not-youtube' });
  });
});

describe('canonicalYouTubeWatchUrl', () => {
  it('writes a watch address for a video', () => {
    expect(canonicalYouTubeWatchUrl(video(parseYouTubeUrl('https://youtu.be/dQw4w9WgXcQ')))).toBe(
      'https://www.youtube.com/watch?v=dQw4w9WgXcQ',
    );
  });

  it('keeps the start time', () => {
    expect(
      canonicalYouTubeWatchUrl(video(parseYouTubeUrl('https://youtu.be/dQw4w9WgXcQ?t=90'))),
    ).toBe('https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=90');
  });
});

describe('resolveExternalContent', () => {
  it('publishes a YouTube video as an external video', () => {
    expect(resolveExternalContent('LINK', 'https://www.youtube.com/watch?v=dQw4w9WgXcQ')).toEqual({
      kind: 'ok',
      type: 'VIDEO_EXTERNAL',
      url: 'https://www.youtube.com/watch?v=dQw4w9WgXcQ',
    });
  });

  it('keeps the URL the teacher wrote for a youtu.be video with start time', () => {
    expect(resolveExternalContent('LINK', 'https://youtu.be/dQw4w9WgXcQ?t=90')).toEqual({
      kind: 'ok',
      type: 'VIDEO_EXTERNAL',
      url: 'https://youtu.be/dQw4w9WgXcQ?t=90',
    });
  });

  it('rewrites a youtube-nocookie address to the watch format the RAG accepts', () => {
    expect(
      resolveExternalContent('LINK', 'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ'),
    ).toEqual({
      kind: 'ok',
      type: 'VIDEO_EXTERNAL',
      url: 'https://www.youtube.com/watch?v=dQw4w9WgXcQ',
    });
  });

  it.each([
    'https://www.youtube.com/v/dQw4w9WgXcQ',
    'https://m.youtu.be/dQw4w9WgXcQ',
    'https://youtu.be/dQw4w9WgXcQ/extra',
    'https://youtu.be/dQw4w9WgXcQ/',
    'https://www.youtube.com/embed/dQw4w9WgXcQ?v=abcdefghijk',
  ])('canonicalizes an incompatible address %s', url => {
    expect(resolveExternalContent('LINK', url)).toEqual({
      kind: 'ok',
      type: 'VIDEO_EXTERNAL',
      url: 'https://www.youtube.com/watch?v=dQw4w9WgXcQ',
    });
  });

  it('blocks a YouTube page that is not a video, whatever the chosen type', () => {
    expect(resolveExternalContent('LINK', 'https://www.youtube.com')).toEqual({
      kind: 'blocked',
      reason: 'youtube-not-a-video',
    });
    expect(resolveExternalContent('VIDEO_EXTERNAL', 'https://www.youtube.com/@canal')).toEqual({
      kind: 'blocked',
      reason: 'youtube-not-a-video',
    });
  });

  it('keeps a link to another site as a link', () => {
    expect(resolveExternalContent('LINK', 'https://example.com/guia')).toEqual({
      kind: 'ok',
      type: 'LINK',
      url: 'https://example.com/guia',
    });
  });

  it('leaves an external video from another site untouched', () => {
    expect(resolveExternalContent('VIDEO_EXTERNAL', 'https://vimeo.com/76979871')).toEqual({
      kind: 'ok',
      type: 'VIDEO_EXTERNAL',
      url: 'https://vimeo.com/76979871',
    });
  });

  it('keeps an external video that already is a YouTube video', () => {
    expect(resolveExternalContent('VIDEO_EXTERNAL', 'https://youtu.be/dQw4w9WgXcQ')).toEqual({
      kind: 'ok',
      type: 'VIDEO_EXTERNAL',
      url: 'https://youtu.be/dQw4w9WgXcQ',
    });
  });
});
