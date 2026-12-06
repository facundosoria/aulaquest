import { HttpContext, HttpContextToken } from '@angular/common/http';
import { Injectable, computed, inject } from '@angular/core';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { TokenStoreService } from '../../../../core/services/token-store.service';

import { LanguageDescriptor, LanguageDefinition, languageDefinition } from './language-registry';
import { TechnologyOption, parseTechnologyOptions } from './technology-selection.models';

const CATALOG_SESSION = new HttpContextToken<string | null>(() => null);

/** The only `catalog_version` this client understands; anything else is an invalid catalog. */
const SUPPORTED_CATALOG_VERSION = 1;

/** A technology the catalog lists but the platform cannot author with right now. */
export interface UnavailableLanguage {
  readonly code: string;
  readonly name: string;
  /** Free text published by the backend while the technology is unavailable. */
  readonly reason: string | null;
}

export interface TechnologyCatalog {
  /** Standalone languages with a toolchain, in backend order. */
  readonly languages: readonly LanguageDescriptor[];
  /** Standalone languages the backend lists without a toolchain. */
  readonly unavailable: readonly UnavailableLanguage[];
  /** Every entry the catalog lists (languages and frameworks, available or not), in backend order. */
  readonly options: readonly TechnologyOption[];
}

/** `loading` covers the first request and a session switch; `error` covers a failed or invalid read. */
export type LanguageCatalogState = 'loading' | 'ready' | 'error';

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isStringArray(value: unknown): value is readonly string[] {
  return Array.isArray(value) && value.every((item: unknown) => typeof item === 'string');
}

function normalizeFrontendKinds(raw: unknown): readonly string[] {
  if (!isStringArray(raw)) {
    return ['none'];
  }
  const unique = Array.from(new Set(raw));
  if (!unique.includes('none')) {
    return ['none', ...unique];
  }
  return unique;
}

function optionalString(value: unknown): string | null {
  return typeof value === 'string' ? value : null;
}

function invalid(detail: string): never {
  throw new Error(`Invalid technology catalog: ${detail}`);
}

function parseEvaluation(value: unknown): LanguageDescriptor['refactoring'] {
  if (
    !isRecord(value) ||
    !isStringArray(value['applicableDimensions']) ||
    !isStringArray(value['availableStyleChecks']) ||
    !isStringArray(value['defaultStyleChecks'])
  ) {
    return undefined;
  }
  return {
    applicableDimensions: value[
      'applicableDimensions'
    ] as unknown as LanguageDescriptor['applicableDimensions'],
    availableStyleChecks: value[
      'availableStyleChecks'
    ] as unknown as LanguageDescriptor['availableStyleChecks'],
    defaultStyleChecks: value[
      'defaultStyleChecks'
    ] as unknown as LanguageDescriptor['defaultStyleChecks'],
  };
}

function parseAvailableLanguage(
  record: Record<string, unknown>,
  code: string,
  name: string,
): LanguageDescriptor {
  const evaluation = record['evaluation'];
  if (
    !isStringArray(record['extensions']) ||
    typeof record['defaultFile'] !== 'string' ||
    !isRecord(evaluation) ||
    !isStringArray(evaluation['applicableDimensions']) ||
    !isStringArray(evaluation['availableStyleChecks']) ||
    !isStringArray(evaluation['defaultStyleChecks'])
  ) {
    return invalid(`entry ${code} lacks authoring metadata`);
  }
  return {
    code,
    name,
    extensions: record['extensions'],
    defaultFile: record['defaultFile'],
    applicableDimensions: evaluation[
      'applicableDimensions'
    ] as unknown as LanguageDescriptor['applicableDimensions'],
    availableStyleChecks: evaluation[
      'availableStyleChecks'
    ] as unknown as LanguageDescriptor['availableStyleChecks'],
    defaultStyleChecks: evaluation[
      'defaultStyleChecks'
    ] as unknown as LanguageDescriptor['defaultStyleChecks'],
    availableFrontendKinds: normalizeFrontendKinds(record['availableFrontendKinds']),
    refactoring: parseEvaluation(evaluation['refactoring']),
  };
}

/**
 * Reads the camel-cased `GET /technology-catalog` payload (the shared interceptor converts the keys).
 * A technology is a standalone language when it carries a `language` and no `framework`; the `id` is
 * never read as a language (`sql-query` is the SQL technology). A malformed envelope or entry rejects
 * the whole catalog so callers never act on a partial one.
 */
export function parseTechnologyCatalog(value: unknown): TechnologyCatalog {
  if (!isRecord(value) || !Array.isArray(value['technologies'])) {
    return invalid('missing technologies');
  }
  if (value['catalogVersion'] !== SUPPORTED_CATALOG_VERSION) {
    return invalid('unsupported catalog version');
  }
  const languages: LanguageDescriptor[] = [];
  const unavailable: UnavailableLanguage[] = [];
  const seen = new Set<string>();
  for (const entry of value['technologies'] as unknown[]) {
    if (
      !isRecord(entry) ||
      typeof entry['id'] !== 'string' ||
      typeof entry['available'] !== 'boolean'
    ) {
      return invalid('malformed entry');
    }
    const code = entry['language'];
    if (code === undefined || code === null || entry['framework']) {
      continue;
    }
    if (typeof code !== 'string' || code === '' || typeof entry['displayName'] !== 'string') {
      return invalid(`entry ${entry['id']} has no language code or display name`);
    }
    if (seen.has(code)) {
      return invalid(`duplicate language ${code}`);
    }
    seen.add(code);
    if (entry['available']) {
      languages.push(parseAvailableLanguage(entry, code, entry['displayName']));
    } else {
      unavailable.push({
        code,
        name: entry['displayName'],
        reason: optionalString(entry['availabilityReason']),
      });
    }
  }
  return { languages, unavailable, options: parseTechnologyOptions(value['technologies']) };
}

/**
 * A root resource shares one request across the authenticated app session. While it is loading or
 * failed there are no languages: consumers show the state instead of assuming one.
 */
@Injectable({ providedIn: 'root' })
export class LanguageCatalogService {
  private readonly http = inject(HttpGenericService);
  private readonly session = inject(TokenStoreService);
  private readonly catalog = this.http.resource<TechnologyCatalog>(
    () =>
      this.session.userId()
        ? {
            url: '/practical-challenge/technology-catalog',
            context: new HttpContext()
              .set(SKIP_ERROR_TOAST, true)
              .set(CATALOG_SESSION, this.session.userId()),
            // Reading the identity invalidates the session cache when another account signs in.
          }
        : undefined,
    { parse: parseTechnologyCatalog },
  );
  readonly state = computed<LanguageCatalogState>(() => {
    if (this.catalog.hasValue()) return 'ready';
    return this.catalog.error() ? 'error' : 'loading';
  });
  readonly ready = computed(() => this.state() === 'ready');
  readonly failed = computed(() => this.state() === 'error');
  readonly loading = computed(() => this.state() === 'loading');
  /** Languages that can be authored with; empty until the catalog is ready. */
  readonly languages = computed<readonly LanguageDescriptor[]>(() =>
    this.catalog.hasValue() ? this.catalog.value().languages : [],
  );
  /** Listed languages that cannot be authored with right now, with the backend's reason. */
  readonly unavailable = computed<readonly UnavailableLanguage[]>(() =>
    this.catalog.hasValue() ? this.catalog.value().unavailable : [],
  );
  /** Technologies offered by the composition selector, with their capability and availability. */
  readonly options = computed<readonly TechnologyOption[]>(() =>
    this.catalog.hasValue() ? this.catalog.value().options : [],
  );
  /** Authoring metadata; undefined for an unavailable or unknown language. */
  descriptor(code: string): LanguageDescriptor | undefined {
    return this.languages().find(language => language.code === code);
  }
  /** Editor layout for a code. An unavailable language keeps its display name, never its metadata. */
  definition(code: string): LanguageDefinition {
    const listed = this.unavailable().find(language => language.code === code);
    return languageDefinition(
      code,
      this.descriptor(code) ??
        (listed
          ? {
              code,
              name: listed.name,
              extensions: [],
              defaultFile: '',
              applicableDimensions: [],
              availableStyleChecks: [],
              defaultStyleChecks: [],
              availableFrontendKinds: ['none'],
            }
          : undefined),
    );
  }
  reload(): void {
    this.catalog.reload();
  }
}
