import { inject } from '@angular/core';
import { AccentService, AppearanceService, ThemeService as UiThemeService } from '@2026-p4-fe/ui';

import { VisionService } from '../../../../core/a11y/vision.service';
import { ThemeService as RoadmapThemeService } from '../../data-access/theme/theme.service';

/**
 * Gives the key that `insignia3dImageOf` uses to know when the drawn badge images are stale.
 * The images take their colors from the page, so the key holds every setting that changes
 * them: light or dark theme, appearance (the sober style keeps its own palette), accent,
 * vision mode and roadmap environment. Every screen that draws badges reads it from here, so
 * they all agree on the key and do not clear each other's images. Call it in an injection
 * context; the returned function reads signals, so a `computed` that calls it follows them.
 */
export function injectInsigniaThemeKey(): () => string {
  const uiTheme = inject(UiThemeService);
  const appearance = inject(AppearanceService);
  const accent = inject(AccentService);
  const vision = inject(VisionService);
  const roadmapTheme = inject(RoadmapThemeService);
  return () =>
    [
      uiTheme.theme(),
      appearance.appearance(),
      accent.active(),
      vision.mode(),
      roadmapTheme.environment(),
    ].join('|');
}
