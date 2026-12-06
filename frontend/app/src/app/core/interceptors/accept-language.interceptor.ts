import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';

import { I18nPort } from '../i18n';

const PRACTICAL_SUBMIT_PATH = /\/practical-challenge\/attempts\/[^/]+(?:\/answer)?\/submit(?:$|\?)/;

function shouldAttachAcceptLanguage(url: string): boolean {
  return (
    url.includes('/tutor/') || url.includes('/notifications') || PRACTICAL_SUBMIT_PATH.test(url)
  );
}

/**
 * Attaches the platform's active language code ('es' | 'en' | 'pt') in the Accept-Language
 * header for Tutor AI (/tutor/), notifications (/notifications), and practical attempt submit
 * requests that freeze an attempt for grading.
 */
export const acceptLanguageInterceptor: HttpInterceptorFn = (req, next) => {
  if (!shouldAttachAcceptLanguage(req.url)) {
    return next(req);
  }
  const lang = inject(I18nPort).lang();
  return next(req.clone({ setHeaders: { 'Accept-Language': lang } }));
};
