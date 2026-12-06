/**
 * The build-time lock of every development path (design `environment-setup`, findings): the local
 * `docker build` image source, plain http to a loopback backend, the `TPI_DEV_*` variables, the fixture
 * repository provisioner and the development egress exception.
 *
 * `app.isPackaged` alone is a RUNTIME property of the Electron binary: running a production bundle with
 * an unpackaged Electron would open all of them. The second lock is `__TPI_DEV_BUILD__`, a constant that
 * `electron-vite` inlines into the main bundle: `true` only for `electron-vite dev` or a build made with
 * `TPI_DEV_BUILD=1`. Anything else (including a missing constant, as in unit tests) is NOT a dev build.
 */
declare const __TPI_DEV_BUILD__: boolean | undefined;

/** The bundle was built as a development build. Fails closed when the constant is not defined. */
export function isDevBuild(): boolean {
  return typeof __TPI_DEV_BUILD__ === 'boolean' && __TPI_DEV_BUILD__;
}

/**
 * Whether the production rules apply: a packaged app, or any build that is not a development build.
 * Development paths open only when the app is unpackaged AND the bundle is a development build.
 */
export function resolveEffectivePackaged(
  appIsPackaged: boolean,
  devBuild: boolean = isDevBuild(),
): boolean {
  return appIsPackaged || !devBuild;
}
