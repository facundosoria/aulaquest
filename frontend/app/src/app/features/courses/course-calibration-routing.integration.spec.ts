import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Route, Router, RouterOutlet } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../core/i18n/i18n-testing';
import { BreadcrumbService } from '../../core/layout/breadcrumb/breadcrumb.service';
import { PermissionsService } from '../../core/services/permissions.service';
import { TokenStoreService } from '../../core/services/token-store.service';
import { COURSES_ROUTES } from './courses.routes';

@Component({ imports: [RouterOutlet], template: '<router-outlet />' })
class CourseShellStub {}
@Component({ template: '' })
class PageStub {}
@Component({ template: '' })
class EditorStub {
  resolveLeave: ((allow: boolean) => void) | undefined;
  canLeave(): Promise<boolean> {
    return new Promise(resolve => {
      this.resolveLeave = resolve;
    });
  }
}

function calibrationForTest(): Route {
  const original = COURSES_ROUTES.find(route => route.path === ':cohortId')!.children!.find(
    route => route.path === 'ai-consumption/calibration',
  )!;
  const group = original.children![0];
  const page = (path: string, component: typeof PageStub | typeof EditorStub): Route => {
    const originalPage = group.children!.find(route => route.path === path)!;
    return { ...originalPage, canActivate: [], loadComponent: undefined, component };
  };
  return {
    ...original,
    canActivate: [],
    children: [
      {
        ...group,
        children: [page('', PageStub), page('history', PageStub), page('create', EditorStub)],
      },
    ],
  };
}

function setup(): void {
  TestBed.configureTestingModule({
    providers: [
      provideSpanishI18n(),
      provideRouter([
        {
          path: 'courses/:cohortId',
          component: CourseShellStub,
          children: [
            { path: 'ai-consumption/providers', component: PageStub },
            calibrationForTest(),
          ],
        },
      ]),
      { provide: PermissionsService, useValue: { can: (): boolean => true } },
      { provide: TokenStoreService, useValue: { roles: (): string[] => ['PROFESSOR'] } },
    ],
  });
}

describe('calibration routing', () => {
  it('builds working AI and calibration breadcrumbs for a detail page', async () => {
    setup();
    const service = TestBed.inject(BreadcrumbService);
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/courses/c1/ai-consumption/calibration/history');
    const items = service.items();
    expect(items.slice(-3).map(item => item.label)).toEqual([
      'IA',
      'Calibración del evaluador',
      'Historial de calibración',
    ]);
    expect(service.parent()).toEqual({
      label: 'Calibración del evaluador',
      path: '/courses/c1/ai-consumption/calibration',
    });
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    service.go(items[items.length - 3]);
    expect(navigate).toHaveBeenCalledWith('/courses/c1/ai-consumption/providers');
    service.go(items[items.length - 2]);
    expect(navigate).toHaveBeenLastCalledWith('/courses/c1/ai-consumption/calibration');
  });

  it('keeps an editor navigation pending until its existing leave guard resolves', async () => {
    setup();
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/courses/c1/ai-consumption/calibration/create');
    const editor = harness.routeDebugElement!.query(By.directive(EditorStub))
      .componentInstance as EditorStub;
    const router = TestBed.inject(Router);
    let settled = false;
    const navigation = router.navigateByUrl('/courses/c1/ai-consumption/providers').then(result => {
      settled = true;
      return result;
    });
    await new Promise(resolve => setTimeout(resolve, 0));
    expect(settled).toBe(false);
    editor.resolveLeave!(false);
    expect(await navigation).toBe(false);
    expect(router.url).toBe('/courses/c1/ai-consumption/calibration/create');
  });
});
