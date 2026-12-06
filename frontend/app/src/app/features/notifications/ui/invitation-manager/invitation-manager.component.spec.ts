import { signal } from '@angular/core';
import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { ActivatedRoute, convertToParamMap, type ParamMap } from '@angular/router';

import { type Observable, of } from 'rxjs';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CoursesService } from '../../../courses/data-access/courses.service';
import type { ManagedCourse } from '../../data-access/models/external-invitations.model';
import { ExternalInvitationsService } from '../../data-access/services/external-invitations.service';
import { ExternalGroupsService } from '../../data-access/services/external-groups.service';
import { InvitationManagerComponent } from './invitation-manager.component';

function course(id: string, name: string, telegram: string | null): ManagedCourse {
  return {
    course_id: id,
    course_name: name,
    groups: {
      telegram_join_url: telegram,
      discord_join_url: null,
      telegram_ready: telegram !== null,
      discord_ready: false,
      status: 'ACTIVE',
    },
  };
}

describe('InvitationManagerComponent', () => {
  let fixture: ComponentFixture<InvitationManagerComponent>;
  const courses = signal<ManagedCourse[]>([]);
  const coursesFailure = signal<unknown>(undefined);
  let queryParamsMap = convertToParamMap({});

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    queryParamsMap = convertToParamMap({});
    courses.set([course('c1', 'Programación II', 'https://t.me/+a'), course('c2', 'Inglés', null)]);
    coursesFailure.set(undefined);
    TestBed.configureTestingModule({
      imports: [InvitationManagerComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              get queryParamMap(): ParamMap {
                return queryParamsMap;
              },
            },
          },
        },
        {
          provide: ExternalInvitationsService,
          useValue: {
            // Like an Angular resource: reading the value of one that failed throws.
            managedCourses: (): Record<string, unknown> => ({
              value: (): ManagedCourse[] => {
                if (coursesFailure()) throw new Error('The resource is in error');
                return courses();
              },
              hasValue: (): boolean => !coursesFailure(),
              isLoading: (): boolean => false,
              error: coursesFailure,
              reload: (): void => undefined,
            }),
          },
        },
        {
          provide: CoursesService,
          useValue: {
            getMyCohortsResource: (): Record<string, unknown> => ({
              hasValue: (): boolean => true,
              value: (): { content: { id: string; courseBaseName: string }[] } => ({
                content: [
                  { id: 'c1', courseBaseName: 'Programación II' },
                  { id: 'cohort-ingles', courseBaseName: 'Inglés Técnico' },
                ],
              }),
            }),
          },
        },
        {
          provide: ExternalGroupsService,
          useValue: {
            watch: (): Record<string, unknown> => ({
              hasValue: (): boolean => false,
              value: (): undefined => undefined,
              isLoading: (): boolean => false,
              error: (): undefined => undefined,
              reload: (): void => undefined,
            }),
            save: (): Observable<unknown> => of({}),
            createBindCode: (): Observable<unknown> => of({}),
            issueDiscordInvite: (): Observable<unknown> => of({}),
            confirmDiscordInvite: (): Observable<unknown> => of({}),
            listDiscordChannels: (): Observable<unknown> => of({ channels: [] }),
            closeCampaign: (): Observable<unknown> => of({}),
            reopenCampaign: (): Observable<unknown> => of({}),
            purge: (): Observable<unknown> => of({}),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(InvitationManagerComponent);
    fixture.detectChanges();
  });

  it('lists the courses the professor teaches and configures the first one', () => {
    const items = host().querySelectorAll('.course');
    expect(items.length).toBe(2);
    expect(items[0].getAttribute('aria-current')).toBe('true');
    expect(host().querySelector('.panel-title')?.textContent).toContain('Programación II');
    expect(host().querySelector('app-external-groups-panel')).not.toBeNull();
  });

  it('shows the load error with a retry when the courses cannot be read', () => {
    coursesFailure.set(new Error('down'));
    fixture.detectChanges();

    expect(host().querySelector('generic-callout')).not.toBeNull();
    expect(host().querySelectorAll('.course').length).toBe(0);
  });

  it('switches the configured course when another one is picked', () => {
    host().querySelectorAll<HTMLButtonElement>('.course')[1].click();
    fixture.detectChanges();

    expect(fixture.componentInstance.selectedId()).toBe('c2');
    expect(host().querySelector('.panel-title')?.textContent).toContain('Inglés');
  });

  it('uses the course the professor teaches when the invitation has no name', () => {
    courses.set([
      {
        course_id: 'cohort-ingles',
        course_name: null,
        groups: {
          telegram_join_url: null,
          discord_join_url: null,
          telegram_ready: false,
          discord_ready: false,
          status: 'ACTIVE',
        },
      },
    ]);
    fixture.detectChanges();

    expect(host().querySelector('.course-name')?.textContent).toContain('Inglés Técnico');
    expect(host().querySelector('.panel-title')?.textContent).toContain('Inglés Técnico');
    expect(host().textContent).not.toContain('Tu curso');
  });

  it('maps snake_case course_id and course_name from the backend', () => {
    courses.set([
      {
        course_id: 'snake-c1',
        course_name: 'Física I',
        groups: {
          telegramJoinUrl: null,
          discordJoinUrl: null,
          telegramReady: false,
          discordReady: false,
          status: 'ACTIVE',
        },
      } as unknown as ManagedCourse,
    ]);
    fixture.detectChanges();

    expect(fixture.componentInstance.selectedId()).toBe('snake-c1');
    expect(host().querySelector('.panel-title')?.textContent).toContain('Física I');
  });

  it('says so when the professor teaches no active course', () => {
    courses.set([]);
    fixture.detectChanges();

    expect(host().textContent).toContain('No tenés cursos activos a cargo');
  });
});
