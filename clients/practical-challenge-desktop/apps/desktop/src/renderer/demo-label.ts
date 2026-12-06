/**
 * The label of a demo build (the `container-demo` flavour: a container image built from a demo
 * environment, against a local mock backend). The build defines `__TPI_DEMO_BUILD__` in the renderer
 * bundle; anything else (a missing constant) is not a demo build.
 */
import { t } from './i18n';

declare const __TPI_DEMO_BUILD__: boolean | undefined;

export const demoBuildText = (): string => t('demo.banner');

export function isDemoBuildBundle(): boolean {
  return typeof __TPI_DEMO_BUILD__ === 'boolean' && __TPI_DEMO_BUILD__;
}

export function demoBuildLabel(demo: boolean): string | undefined {
  return demo ? demoBuildText() : undefined;
}

export function windowTitle(demo: boolean): string {
  return demo ? 'TPI Assessment (DEMO)' : 'TPI Assessment';
}
