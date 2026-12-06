import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Route, Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { provideSpanishI18n } from '../../core/i18n/i18n-testing';
import { IA_GOVERNANCE_ROUTES } from './ia-governance.routes';

@Component({ template: '' })
class AlertsStub {}

/** The console mounted the way the shell does, at the root and inside an organization. */
async function navigate(url: string): Promise<string> {
  TestBed.configureTestingModule({
    providers: [
      provideSpanishI18n(),
      provideRouter([
        { path: 'admin/ia-governance', children: IA_GOVERNANCE_ROUTES },
        { path: 'admin/alerts', component: AlertsStub },
        {
          path: 'o/:slug',
          children: [
            { path: 'admin/ia-governance', children: IA_GOVERNANCE_ROUTES },
            { path: 'admin/alerts', component: AlertsStub },
          ],
        },
      ]),
    ],
  });
  await RouterTestingHarness.create(url);
  return TestBed.inject(Router).url;
}

/** Screens of the console, with the title they inherit from the routes above them. */
function screens(routes: readonly Route[], inherited = false): Route[] {
  return routes.flatMap(route => {
    const titled = inherited || route.title !== undefined;
    return [
      ...(route.loadComponent ? [{ ...route, data: { titled } }] : []),
      ...screens(route.children ?? [], titled),
    ];
  });
}

describe('IA_GOVERNANCE_ROUTES', () => {
  it('gives every screen a breadcrumb, so the top bar is never empty', () => {
    const found = screens(IA_GOVERNANCE_ROUTES);

    expect(found.map(route => route.path)).toEqual(['calibration/:courseId']);
    expect(found.every(route => route.data?.['titled'] === true)).toBe(true);
  });

  it('keeps the paths notifications-service stamps into alerts', () => {
    const paths = (IA_GOVERNANCE_ROUTES[0].children ?? []).map(route => route.path);

    expect(paths).toContain('alerts');
    expect(paths).toContain('calibration/:courseId');
  });

  it('sends the removed alerts screen to the alerts screen, keeping the query', async () => {
    expect(await navigate('/admin/ia-governance/alerts?tab=open')).toBe('/admin/alerts?tab=open');
  });

  it('sends the console root to the alerts screen', async () => {
    expect(await navigate('/admin/ia-governance')).toBe('/admin/alerts');
  });

  it('stays inside the organization of the person when it redirects', async () => {
    expect(await navigate('/o/tup/admin/ia-governance/alerts')).toBe('/o/tup/admin/alerts');
    TestBed.resetTestingModule();
    expect(await navigate('/o/tup/admin/ia-governance')).toBe('/o/tup/admin/alerts');
  });
});
