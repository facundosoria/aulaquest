import { DOCUMENT } from '@angular/common';
import {
  ApplicationConfig,
  ErrorHandler,
  inject,
  provideAppInitializer,
  provideZonelessChangeDetection,
} from '@angular/core';
import {
  TitleStrategy,
  provideRouter,
  withComponentInputBinding,
  withNavigationErrorHandler,
  withPreloading,
  withViewTransitions,
} from '@angular/router';
import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { provideAnimationsAsync } from '@angular/platform-browser/animations/async';

import { firstValueFrom } from 'rxjs';

import { AccentService, AppearanceService, ThemeService } from '@2026-p4-fe/ui';
import { limitViewTransition } from './core/layout/launch-view-transition';
import { VisionService } from './core/a11y/vision.service';
import { DyslexiaModeService } from './core/a11y/dyslexia-mode.service';
import { FaviconService } from './core/services/favicon.service';

import { routes } from './app.routes';
import { loggingInterceptor } from './core/interceptors/logging.interceptor';
import { authInterceptor } from './core/interceptors/auth.interceptor';
import { authOrganizationInterceptor } from './core/interceptors/auth-organization.interceptor';
import { sessionNamespaceInterceptor } from './core/interceptors/session-namespace.interceptor';
import { organizationScopeInterceptor } from './core/interceptors/organization-scope.interceptor';
import { capabilitiesRefreshInterceptor } from './core/interceptors/capabilities-refresh.interceptor';
import { inFlightGetDedupeInterceptor } from './core/interceptors/in-flight-get-dedupe.interceptor';
import { caseConverterInterceptor } from './core/interceptors/case-converter.interceptor';
import { acceptLanguageInterceptor } from './core/interceptors/accept-language.interceptor';
import { requestConcurrencyInterceptor } from './core/interceptors/request-concurrency.interceptor';
import { GlobalErrorHandler } from './core/error-handling/global-error-handler';
import { AuthService } from './core/auth/auth.service';
import {
  consumeChunkReloadMarker,
  recoverFromChunkLoadError,
} from './core/routing/chunk-load-recovery';
import { ShellPreloadStrategy } from './core/routing/shell-preload.strategy';
import { LocalizedTitleStrategy } from './core/i18n/localized-title.strategy';
import { provideI18n } from './core/i18n';
import { provideSystemLanguage } from './core/config/system-settings';

import { adminErrorInterceptor } from './features/admin';
import { ASSISTANT_HELP_OFFER } from './core/ui/assistant-chat/assistant-chat-help';
import { HelpAssistantStore } from './features/help/pages/help-assistant/help-assistant.store';
import { SoberAccentService } from './core/accent/sober-accent.service';

/**
 * Main application configuration.
 */
export const appConfig: ApplicationConfig = {
  providers: [
    provideZonelessChangeDetection(),
    // The help bot is also a destination of the course agent's panel.
    { provide: ASSISTANT_HELP_OFFER, useExisting: HelpAssistantStore },
    provideRouter(
      routes,
      withComponentInputBinding(),
      // The destinations of the sidebar load in the background right after the app does.
      withPreloading(ShellPreloadStrategy),
      // Only the introduction -> launch wizard -> attempt navigations animate (see `launch-view-transition.ts`).
      withViewTransitions({
        skipInitialTransition: true,
        onViewTransitionCreated: limitViewTransition,
      }),
      // A tab left open across a deploy points to chunks that are gone: reload at the target.
      withNavigationErrorHandler(recoverFromChunkLoadError),
    ),
    provideHttpClient(
      withFetch(),
      withInterceptors([
        adminErrorInterceptor,
        loggingInterceptor,
        authInterceptor,
        authOrganizationInterceptor,
        sessionNamespaceInterceptor,
        organizationScopeInterceptor,
        capabilitiesRefreshInterceptor,
        caseConverterInterceptor,
        acceptLanguageInterceptor,
        // Before the concurrency limiter, so a repeated read does not take a place in its queue.
        inFlightGetDedupeInterceptor,
        requestConcurrencyInterceptor,
      ]),
    ),
    provideAnimationsAsync(),
    provideI18n(),
    // Creates SystemSettingsService at boot (it injects it), so SYS-01..08 are requested as soon as
    // the session is restored and every date uses them; it does not wait for them.
    provideSystemLanguage(),
    { provide: TitleStrategy, useExisting: LocalizedTitleStrategy },
    { provide: ErrorHandler, useClass: GlobalErrorHandler },
    // Removes the reload marker a chunk-load recovery left in the address, before the first navigation.
    provideAppInitializer(() => consumeChunkReloadMarker(inject(DOCUMENT).defaultView)),
    provideAppInitializer(() => firstValueFrom(inject(AuthService).restoreSessionOnBoot())),
    // Forces the ui-kit's ThemeService and AppearanceService to instantiate (and
    // apply their default theme/appearance to <html>) on every route. Without this
    // they're only created as a side effect of <generic-navbar>, which never renders
    // on public routes (login, register, ...) — they'd be stuck without data-theme
    // and data-appearance attributes.
    provideAppInitializer(() => {
      inject(ThemeService);
      inject(AppearanceService);
      inject(AccentService);
      inject(SoberAccentService);
      inject(VisionService);
      inject(DyslexiaModeService);
      inject(FaviconService);
    }),
  ],
};
