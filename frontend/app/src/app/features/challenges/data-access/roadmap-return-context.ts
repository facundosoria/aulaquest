import { Injectable, computed, inject } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, NavigationEnd, Params, Router, UrlTree } from '@angular/router';
import { catchError, filter, map, of } from 'rxjs';

import { I18nPort } from '../../../core/i18n';
import type { PageCrumb } from '../../../core/layout/breadcrumb/breadcrumb.service';
import { organizationPathPrefix } from '../../../core/organization/organization-route.util';
import { CoursesService } from '../../courses/data-access/courses.service';
import { cohortDisplayName } from '../../courses/data-access/cohort-settings.models';

/** Origin a screen came from: the 3D roadmap or a course page. */
export type ReturnKind = 'world' | 'course';

/** The place `returnUrl` names, already validated against the current organization. */
export interface ReturnTarget {
  /** The address to navigate back to, as it arrived (query and fragment included). */
  readonly url: string;
  readonly tree: UrlTree;
  readonly kind: ReturnKind;
  readonly courseId: string;
  /** Unit the world was opened on; absent when the origin is a course page. */
  readonly sectionId?: string;
  /** Worlds of the course, the parent of a world; absent for a course page. */
  readonly worldsUrl?: string;
}

/**
 * Reads the place a screen was opened from, from `returnUrl`. Only an address of this application,
 * inside the current organization, and of a known kind is accepted: a world (`/roadmap/play/…`) or
 * a course page (`/courses/…`). Anything else (another host, a protocol-relative address, an
 * unknown route) is refused, so the parameter can never become an open redirect.
 *
 * @param router parses the address
 * @param currentUrl URL of the screen, whose organization the origin has to match
 * @param returnUrl the address the entry point left in the query
 * @returns the target, or `null` when it is absent or not acceptable
 */
export function roadmapReturnTarget(
  router: Router,
  currentUrl: string,
  returnUrl: string | null,
): ReturnTarget | null {
  if (
    !returnUrl ||
    returnUrl.length > RETURN_URL_MAX_LENGTH ||
    !returnUrl.startsWith('/') ||
    returnUrl.startsWith('//') ||
    returnUrl.includes('\\')
  )
    return null;
  try {
    const tree = router.parseUrl(returnUrl);
    const prefix = organizationPathPrefix(currentUrl);
    const path = returnUrl.split(/[?#]/, 1)[0];
    const world = /^((?:\/o\/[^/]+)?)\/roadmap\/play\/([^/;()]+)\/([^/;()]+)$/.exec(path ?? '');
    if (world?.[1] === prefix) {
      const worlds = router.parseUrl(`${prefix}/roadmap/play/${world[2]}`);
      if (typeof tree.queryParams['roadmap'] === 'string') {
        worlds.queryParams = { roadmap: tree.queryParams['roadmap'] };
      }
      return {
        url: router.serializeUrl(tree),
        tree,
        kind: 'world',
        courseId: decodeURIComponent(world[2]),
        sectionId: decodeURIComponent(world[3]),
        worldsUrl: router.serializeUrl(worlds),
      };
    }
    const course = /^((?:\/o\/[^/]+)?)\/courses\/([^/;()]+)(?:\/.*)?$/.exec(path ?? '');
    if (course?.[1] === prefix) {
      return {
        url: router.serializeUrl(tree),
        tree,
        kind: 'course',
        courseId: decodeURIComponent(course[2]),
      };
    }
    return null;
  } catch {
    return null;
  }
}

/** Longest accepted `returnUrl`: an address of this app is far shorter, and a huge one is noise. */
const RETURN_URL_MAX_LENGTH = 2048;

/** Page-scoped context shared by the attempts list and theoretical review. */
@Injectable()
export class RoadmapReturnContext {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly courses = inject(CoursesService);
  private readonly query = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });
  private readonly currentUrl = toSignal(
    this.router.events.pipe(
      filter((event): event is NavigationEnd => event instanceof NavigationEnd),
      map(event => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );
  readonly target = computed(() =>
    roadmapReturnTarget(this.router, this.currentUrl(), this.query().get('returnUrl')),
  );
  private readonly course = rxResource({
    params: () => this.target()?.courseId,
    stream: ({ params }) =>
      this.courses.getCohortById(params).pipe(catchError(() => of(undefined))),
  });

  readonly parents = computed<readonly PageCrumb[] | null>(() => {
    const target = this.target();
    if (!target) return null;
    const prefix = organizationPathPrefix(this.currentUrl());
    const course = this.course.hasValue() ? this.course.value() : undefined;
    const crumbs: PageCrumb[] = [
      { label: this.i18n.t('navbar.items.courses'), path: `${prefix}/courses` },
    ];
    if (course) {
      crumbs.push({
        label: cohortDisplayName(course),
        path: `${prefix}/courses/${encodeURIComponent(target.courseId)}/general`,
      });
    }
    // A course page is already the parent when the screen was opened from the list: only a world
    // adds the roadmap and its units above it.
    if (target.kind === 'world' && target.worldsUrl) {
      crumbs.push({ label: this.i18n.t('navbar.items.roadmap'), path: target.worldsUrl });
      const sections = this.sections();
      for (const section of sections) {
        const url = this.router.parseUrl(target.worldsUrl);
        const worldPath = target.worldsUrl.split('?')[0];
        const link = this.router.parseUrl(`${worldPath}/${encodeURIComponent(section.id)}`);
        link.queryParams = url.queryParams;
        crumbs.push({
          label: section.name,
          path: section.id === target.sectionId ? target.url : this.router.serializeUrl(link),
        });
      }
      if (!sections.length) {
        crumbs.push({ label: this.i18n.t('hexWorld.contents'), path: target.url });
      }
    }
    if (this.query().get('returnViaAttempts') === 'true') {
      const list = this.router.parseUrl(`${prefix}/attempts`);
      list.queryParams = this.originQuery();
      crumbs.push({ label: this.i18n.t('myAttempts.title'), path: this.router.serializeUrl(list) });
    }
    return crumbs;
  });

  private sections(): { id: string; name: string }[] {
    try {
      const sections: unknown = JSON.parse(this.query().get('returnSections') ?? '[]');
      if (!Array.isArray(sections) || sections.length > 50) return [];
      const valid = sections.every(
        (section: unknown): section is { id: string; name: string } =>
          typeof section === 'object' &&
          section !== null &&
          'id' in section &&
          typeof section.id === 'string' &&
          section.id.length > 0 &&
          'name' in section &&
          typeof section.name === 'string' &&
          section.name.trim().length > 0,
      );
      return valid && sections.at(-1)?.id === this.target()?.sectionId ? sections : [];
    } catch {
      return [];
    }
  }

  private originQuery(): Params {
    return {
      returnUrl: this.target()?.url,
      returnSections: this.query().get('returnSections'),
    };
  }

  /** Keep the origin when a row opens a review or the list's filters change. */
  actionQuery(challengeId: string | null, courseId: string | null = null): Params | null {
    const target = this.target();
    const params: Params = {
      ...(challengeId ? { challengeId } : {}),
      ...(courseId ? { courseId } : {}),
    };
    if (target) {
      Object.assign(params, this.originQuery(), { returnViaAttempts: 'true' });
    }
    return Object.keys(params).length ? params : null;
  }
}
