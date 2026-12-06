import { DesktopOnlyOutletComponent } from '../../core/ui/desktop-gate/desktop-only-outlet.component';
import { HARBOR_ROUTES } from './harbor.routes';
import { HarborPageComponent } from './pages/harbor-page/harbor-page.component';

describe('HARBOR_ROUTES', () => {
  it('keeps the harbor behind the desktop-only outlet', () => {
    expect(HARBOR_ROUTES.length).toBe(1);
    expect(HARBOR_ROUTES[0].component).toBe(DesktopOnlyOutletComponent);
  });

  it('exposes the harbor page at the root and cohort paths', () => {
    const children = HARBOR_ROUTES[0].children ?? [];

    expect(children.length).toBe(2);
    expect(children[0].path).toBe('');
    expect(children[0].component).toBe(HarborPageComponent);
    expect(children[1].path).toBe(':cohortId');
    expect(children[1].component).toBe(HarborPageComponent);
  });
});
