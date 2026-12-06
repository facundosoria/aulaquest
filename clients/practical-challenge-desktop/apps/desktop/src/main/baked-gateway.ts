/**
 * Validates the gateway URL which is inlined into a packaged desktop bundle.
 * It intentionally accepts no development exception: a distributed app must
 * only contact the platform through HTTPS.
 */
export function packagedGatewayUrlForBuild(raw: string | undefined): string {
  const value = raw?.trim() ?? '';
  if (value === '') {
    throw new Error('API_GATEWAY_URL is required for a packaged desktop build.');
  }

  let url: URL;
  try {
    url = new URL(value);
  } catch {
    throw new Error('API_GATEWAY_URL must be an absolute https URL for a packaged desktop build.');
  }
  if (url.protocol !== 'https:' || url.username !== '' || url.password !== '') {
    throw new Error('API_GATEWAY_URL must be an absolute https URL for a packaged desktop build.');
  }
  return value.replace(/\/+$/, '');
}

declare const __TPI_API_GATEWAY_URL__: unknown;

/** The gateway URL inlined into a packaged non-container desktop bundle. */
export function bakedPackagedGatewayUrl(): string | undefined {
  return typeof __TPI_API_GATEWAY_URL__ === 'string' ? __TPI_API_GATEWAY_URL__ : undefined;
}

/**
 * Validates the web app URL inlined into a packaged desktop bundle. A student opens the app from a link,
 * so there is no environment to read it from: it travels with the build, like the gateway URL.
 */
export function packagedWebAppUrlForBuild(raw: string | undefined): string {
  const value = raw?.trim() ?? '';
  if (value === '') {
    throw new Error('WEB_APP_URL is required for a packaged desktop build.');
  }
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    throw new Error('WEB_APP_URL must be an absolute https URL for a packaged desktop build.');
  }
  if (url.protocol !== 'https:' || url.username !== '' || url.password !== '') {
    throw new Error('WEB_APP_URL must be an absolute https URL for a packaged desktop build.');
  }
  return value.replace(/\/+$/, '');
}

declare const __TPI_WEB_APP_URL__: unknown;

/** The web app URL inlined into a packaged non-container desktop bundle. */
export function bakedPackagedWebAppUrl(): string | undefined {
  return typeof __TPI_WEB_APP_URL__ === 'string' ? __TPI_WEB_APP_URL__ : undefined;
}
