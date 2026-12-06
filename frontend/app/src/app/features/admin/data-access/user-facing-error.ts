import { HttpErrorResponse } from '@angular/common/http';
import { I18nPort } from '../../../core/i18n';
import {
  ApiError,
  ERROR_MESSAGES,
  ErrorTypeSlug,
  problemSlug,
  toProblemDetails,
  translatedAgreedMessage,
} from '../../../core/models/problem-details.model';

/** i18n keys of the texts a screen picks for the failures of one action. */
export interface ErrorCopy {
  /** The screen's own key per problem type slug (`last-admin`, `user-not-found`, ...). */
  readonly bySlug?: Readonly<Record<string, string>>;
  /** Key of the text for a failure with no known type (network, 5xx, unknown body): it may invite a retry. */
  readonly fallback: string;
}

/**
 * Problem type slug of a failed request, read from the application's `ApiError` or from a direct
 * `HttpClient` problem response. `null` when the failure carries no problem type.
 */
export function errorSlug(error: unknown): ErrorTypeSlug | null {
  if (error instanceof ApiError) return error.slug;
  if (error instanceof HttpErrorResponse) return problemSlug(toProblemDetails(error.error));
  return null;
}

/**
 * Text to show for a failed request. It branches on the problem type, as the gateway contract
 * asks, and never returns the backend `detail` or `message`: that free text may carry technical
 * identifiers. Order: the screen's own text for the type, the agreed platform message for it, and
 * otherwise the screen's fallback.
 */
export function userFacingErrorMessage(error: unknown, copy: ErrorCopy, i18n: I18nPort): string {
  const slug = errorSlug(error);
  if (slug === null) return i18n.t(copy.fallback);
  if (copy.bySlug && Object.hasOwn(copy.bySlug, slug)) return i18n.t(copy.bySlug[slug]);
  // Own keys only: `hasAgreedMessage` uses `in`, which also matches prototype names like `toString`.
  if (Object.hasOwn(ERROR_MESSAGES, slug)) {
    // Translated in the user's language first; `ApiError.message` and the Spanish constant
    // only cover a dictionary that is not loaded yet.
    return (
      translatedAgreedMessage(i18n, slug) ??
      (error instanceof ApiError ? error.message : ERROR_MESSAGES[slug]) ??
      i18n.t(copy.fallback)
    );
  }
  return i18n.t(copy.fallback);
}
