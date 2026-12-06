import { Routes } from '@angular/router';

import { DesktopOnlyOutletComponent } from '../../core/ui/desktop-gate/desktop-only-outlet.component';
import { HarborPageComponent } from './pages/harbor-page/harbor-page.component';

/** Harbor world: fullscreen 3D stage and student courses dock, only on a desktop. */
export const HARBOR_ROUTES: Routes = [
  {
    path: '',
    component: DesktopOnlyOutletComponent,
    children: [
      { path: '', component: HarborPageComponent },
      { path: ':cohortId', component: HarborPageComponent },
    ],
  },
];
