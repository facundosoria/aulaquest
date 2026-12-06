import { TestBed } from '@angular/core/testing';
import {
  DefaultUrlSerializer,
  Event,
  NavigationCancel,
  NavigationEnd,
  NavigationStart,
  Router,
  UrlTree,
} from '@angular/router';

import { Subject } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { NavigationHistoryService } from './navigation-history.service';

describe('NavigationHistoryService', () => {
  function setup(initialUrl = '/o/tup/courses/c/general'): {
    history: NavigationHistoryService;
    events: Subject<Event>;
    navigate: (url: string, label: string) => void;
  } {
    const events = new Subject<Event>();
    const serializer = new DefaultUrlSerializer();
    TestBed.configureTestingModule({
      providers: [
        {
          provide: Router,
          useValue: {
            url: initialUrl,
            events,
            parseUrl: (url: string): UrlTree => serializer.parse(url),
          },
        },
      ],
    });
    const history = TestBed.inject(NavigationHistoryService);
    history.rememberLabel(initialUrl, 'Course');
    let id = 0;
    return {
      history,
      events,
      navigate: (url, label): void => {
        events.next(new NavigationStart(++id, url));
        events.next(new NavigationEnd(id, url, url));
        history.rememberLabel(url, label);
      },
    };
  }

  it('captures the outgoing label before the new editor binds its breadcrumbs', () => {
    const { history, events } = setup();
    const edit = '/o/tup/courses/c/general/sections/s/challenge/n/edit';
    events.next(new NavigationStart(1, edit));
    history.rememberLabel('/o/tup/courses/c/general', 'Challenge editor');
    events.next(new NavigationEnd(1, edit, edit));
    expect(history.challengeOrigin()).toMatchObject({
      url: '/o/tup/courses/c/general',
      label: 'Course',
    });
  });

  it('keeps the previous table page, filters and fragment in the actual link', () => {
    const origin = '/o/tup/courses/c/submissions?page=3&status=pending#row-4';
    const { history, navigate } = setup(origin);
    navigate('/o/tup/challenges/practical/review/a', 'Review');
    expect(new DefaultUrlSerializer().serialize(history.challengeOrigin()!.tree)).toBe(origin);
  });

  it('unwinds nested challenge screens without sending Back into a loop', () => {
    const { history, navigate } = setup();
    navigate('/o/tup/challenges/c/edit', 'Edit');
    navigate('/o/tup/challenges/theoretical/authoring/c', 'Quiz');
    expect(history.challengeOrigin()?.label).toBe('Edit');
    navigate('/o/tup/challenges/c/edit', 'Edit');
    expect(history.challengeOrigin()?.label).toBe('Course');
    navigate('/o/tup/courses/c/general', 'Course');
    expect(history.entries()).toEqual([]);
  });

  it('does not replace the entry screen on query-only changes', () => {
    const { history, navigate } = setup();
    navigate('/o/tup/challenges/c/tracking?page=1', 'Tracking');
    navigate('/o/tup/challenges/c/tracking?page=2', 'Tracking');
    expect(history.challengeOrigin()?.label).toBe('Course');
    expect(history.entries()).toHaveLength(1);
  });

  it('does not record cancelled navigation', () => {
    const { history, events, navigate } = setup();
    events.next(new NavigationStart(1, '/o/tup/challenges/c/edit'));
    events.next(new NavigationCancel(1, '/o/tup/challenges/c/edit', 'Unsaved changes'));
    expect(history.entries()).toEqual([]);
    navigate('/o/tup/challenges/c/view', 'Challenge');
    expect(history.challengeOrigin()?.label).toBe('Course');
  });

  it('does not return to another organization', () => {
    const { history, navigate } = setup();
    navigate('/o/other/challenges/c/edit', 'Edit');
    expect(history.challengeOrigin()).toBeNull();
  });

  it('clears navigation context when leaving the signed-in session', () => {
    const { history, navigate } = setup();
    navigate('/o/tup/challenges/c/edit', 'Edit');
    navigate('/o/tup/login', 'Login');
    navigate('/o/tup/challenges/d/edit', 'Another challenge');
    expect(history.challengeOrigin()).toBeNull();
  });

  it('leaves direct-entry challenge screens to their existing fallback', () => {
    const { history } = setup('/o/tup/challenges/c/edit');
    expect(history.challengeOrigin()).toBeNull();
  });

  it('covers the course question bank and theoretical correction screens', () => {
    const { history, navigate } = setup();
    navigate('/o/tup/courses/c/question-bank/questions/q/edit', 'Question');
    expect(history.challengeOrigin()?.label).toBe('Course');
    navigate('/o/tup/courses/c/grades/corrections', 'Corrections');
    expect(history.challengeOrigin()?.label).toBe('Question');
  });
});
