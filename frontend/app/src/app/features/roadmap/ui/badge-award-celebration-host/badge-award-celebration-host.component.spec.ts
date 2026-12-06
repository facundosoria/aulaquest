import { signal, type WritableSignal } from '@angular/core';
import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { type Observable, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { BadgeAwardAnnouncer } from '../../data-access/badges/badge-award-announcer';
import { BadgeSpotlight } from '../../data-access/badges/badge-spotlight';
import { newlyEarned, readSeen, seenKey } from '../../data-access/badges/badge-celebration';
import { BadgesDataPort } from '../../data-access/badges/badges-data.port';
import type { StudentBadge, StudentBadges } from '../../data-access/badges/badges.models';
import { RoadmapDataPort } from '../../data-access/roadmap/roadmap-data.port';
import { SyncChannelService } from '../../data-access/roadmap/sync-channel.service';
import { BadgeAwardCelebrationHostComponent } from './badge-award-celebration-host.component';

interface HostInternals {
  queue: () => { courseId: string; badges: { badgeId: string }[] }[];
  viewBadges: () => void;
}

const badge = (badgeId: string, grantedIn: string): StudentBadge => ({
  badgeId,
  code: 'GENERIC_STAR',
  name: badgeId,
  description: '',
  type: 'CROSS_CUTTING',
  grantedIn,
});

describe('BadgeAwardCelebrationHostComponent', () => {
  let fixture: ComponentFixture<BadgeAwardCelebrationHostComponent>;
  let earnedOf: Record<string, StudentBadge[]>;
  let reads: number;
  let sessionRole: WritableSignal<'student' | 'teacher'>;
  let announcer: BadgeAwardAnnouncer;

  beforeEach(() => {
    vi.useFakeTimers();
    localStorage.clear();
    earnedOf = {};
    reads = 0;
    sessionRole = signal<'student' | 'teacher'>('student');
    TestBed.configureTestingModule({
      providers: [
        provideSystemSettingsTesting(),
        provideSpanishI18n(),
        provideRouter([{ path: '**', children: [] }]),
        {
          provide: AuthService,
          useValue: { currentUser: signal({ id: 'student-1' }), roles: sessionRole },
        },
      ],
    });
    TestBed.overrideComponent(BadgeAwardCelebrationHostComponent, {
      set: {
        providers: [
          {
            provide: BadgesDataPort,
            useValue: {
              getStudentBadges: (courseId: string): Observable<StudentBadges> => {
                reads++;
                return of<StudentBadges>({ earned: earnedOf[courseId] ?? [], pending: [] });
              },
            },
          },
          {
            provide: RoadmapDataPort,
            useValue: { getRoadmap: (): Observable<{ sections: never[] }> => of({ sections: [] }) },
          },
        ],
      },
    });
    announcer = TestBed.inject(BadgeAwardAnnouncer);
    fixture = TestBed.createComponent(BadgeAwardCelebrationHostComponent);
    fixture.detectChanges();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  const internals = (): HostInternals => fixture.componentInstance as unknown as HostInternals;

  it('announces a badge Kafka already granted by the first answer, with no history in the browser', () => {
    // A student who never visited «Mis insignias» finishes a challenge and wins a first badge:
    // the very first reading after the result already has it.
    const announce = vi.spyOn(announcer, 'announce');
    earnedOf['course-1'] = [badge('first', new Date().toISOString())];
    announcer.setActiveCourse('course-1');

    TestBed.inject(SyncChannelService).broadcast({ type: 'roadmap_updated' });
    vi.advanceTimersByTime(0);

    expect(announce).toHaveBeenCalledWith('course-1', ['first']);
  });

  it('still finds a badge that reaches the roadmap a while after the challenge', () => {
    // The result goes through Kafka and the grading can take a while: the watch lasts long enough.
    const announce = vi.spyOn(announcer, 'announce');
    announcer.setActiveCourse('course-1');
    TestBed.inject(SyncChannelService).broadcast({ type: 'roadmap_updated' });
    vi.advanceTimersByTime(45_000);
    expect(announce).not.toHaveBeenCalled();

    earnedOf['course-1'] = [badge('late', new Date().toISOString())];
    vi.advanceTimersByTime(30_000);

    expect(announce).toHaveBeenCalledWith('course-1', ['late']);
  });

  it('does not announce the badges the student had long before', () => {
    const announce = vi.spyOn(announcer, 'announce');
    earnedOf['course-1'] = [badge('old', '2026-01-01T10:00:00Z')];
    announcer.setActiveCourse('course-1');

    TestBed.inject(SyncChannelService).broadcast({ type: 'roadmap_updated' });
    vi.advanceTimersByTime(30_000);

    expect(announce).not.toHaveBeenCalled();
  });

  it('keeps the badges of each course with their own course', () => {
    const now = new Date().toISOString();
    earnedOf['course-A'] = [badge('a', now)];
    earnedOf['course-B'] = [badge('b', now)];

    announcer.announce('course-A', ['a']);
    fixture.detectChanges();
    announcer.announce('course-B', ['b']);
    fixture.detectChanges();

    expect(internals().queue()).toMatchObject([
      { courseId: 'course-A', badges: [{ badgeId: 'a' }] },
      { courseId: 'course-B', badges: [{ badgeId: 'b' }] },
    ]);
  });

  it('does not turn the old badges into new ones for a student with no history', () => {
    // «Mis insignias» tells new from old by the list the celebration leaves: with no list before,
    // it must hold everything already earned, not only the badge just celebrated.
    const now = new Date().toISOString();
    earnedOf['course-1'] = [
      badge('old-1', '2026-01-01T10:00:00Z'),
      badge('old-2', '2026-01-02T10:00:00Z'),
      badge('just-won', now),
    ];

    announcer.announce('course-1', ['just-won']);
    fixture.detectChanges();

    const seen = readSeen(localStorage, seenKey('course-1', 'student-1'));
    expect(seen).toEqual(new Set(['old-1', 'old-2', 'just-won']));
    expect(newlyEarned(earnedOf['course-1'], seen)).toEqual([]);
  });

  it('keeps what the student had seen and adds the badge just celebrated', () => {
    const now = new Date().toISOString();
    localStorage.setItem(seenKey('course-1', 'student-1'), JSON.stringify(['old-1']));
    earnedOf['course-1'] = [badge('old-1', '2026-01-01T10:00:00Z'), badge('new', now)];

    announcer.announce('course-1', ['new']);
    fixture.detectChanges();

    expect(readSeen(localStorage, seenKey('course-1', 'student-1'))).toEqual(
      new Set(['old-1', 'new']),
    );
  });

  it('celebrates a system badge again in a second course, which has the same id', () => {
    const now = new Date().toISOString();
    earnedOf['course-a'] = [badge('system-first-steps', now)];
    earnedOf['course-b'] = [badge('system-first-steps', now)];

    announcer.announce('course-a', ['system-first-steps']);
    fixture.detectChanges();
    announcer.announce('course-b', ['system-first-steps']);
    fixture.detectChanges();

    expect(
      internals()
        .queue()
        .map(item => item.courseId),
    ).toEqual(['course-a', 'course-b']);
  });

  it('finds a system badge by polling in the second course too', () => {
    const announce = vi.spyOn(announcer, 'announce');
    const now = new Date().toISOString();
    earnedOf['course-a'] = [badge('system-first-steps', now)];
    earnedOf['course-b'] = [badge('system-first-steps', now)];
    announcer.announce('course-a', ['system-first-steps']);
    announce.mockClear();

    announcer.setActiveCourse('course-b');
    TestBed.inject(SyncChannelService).broadcast({ type: 'roadmap_updated' });
    vi.advanceTimersByTime(0);

    expect(announce).toHaveBeenCalledWith('course-b', ['system-first-steps']);
  });

  it('does not ask for badges when the session is not a student', () => {
    // A teacher has an active course too, but is not enrolled in it: nothing to ask the back end.
    sessionRole.set('teacher');
    announcer.setActiveCourse('course-1');

    TestBed.inject(SyncChannelService).broadcast({ type: 'roadmap_updated' });
    vi.advanceTimersByTime(60_000);
    void TestBed.inject(Router).navigateByUrl('/courses/course-1');
    vi.advanceTimersByTime(60_000);

    expect(reads).toBe(0);
  });

  it('still asks for badges when the session is a student', () => {
    announcer.setActiveCourse('course-1');

    TestBed.inject(SyncChannelService).broadcast({ type: 'roadmap_updated' });
    vi.advanceTimersByTime(0);

    expect(reads).toBeGreaterThan(0);
  });

  it('takes the student to the course of the celebration on screen, with only its badges', () => {
    const now = new Date().toISOString();
    earnedOf['course-A'] = [badge('a', now)];
    earnedOf['course-B'] = [badge('b', now)];
    const show = vi.spyOn(TestBed.inject(BadgeSpotlight), 'show');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    announcer.announce('course-A', ['a']);
    fixture.detectChanges();
    announcer.announce('course-B', ['b']);
    fixture.detectChanges();

    internals().viewBadges();

    expect(show).toHaveBeenCalledWith('course-A', ['a']);
    expect(String(navigate.mock.calls[0][0])).toContain('/roadmap/badges/course-A');
    // the other course's celebration is still waiting for its turn
    expect(internals().queue()).toMatchObject([{ courseId: 'course-B' }]);
  });
});
