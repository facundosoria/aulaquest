import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { map, Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { skipCaseConversion } from '../../../../../core/interceptors/case-converter.interceptor';
import { snakeToCamel, transformKeys } from '../../../../../core/utils/case-converter.util';
import { CapabilityLimitsInput, CapabilityLimitsSnapshot } from './capability-limits.models';
import {
  ConnectionTest,
  LlmScope,
  ModelKind,
  NewProvider,
  ProviderCard,
  ProviderModel,
  ProviderProtocol,
  SecretStoreStatus,
} from './llm-provider.models';

/** Platform-wide providers API. */
export const LLM_ADMIN_BASE = '/llm/admin';

/** The calling teacher's own keys ("Mis claves"). */
export const LLM_MINE_BASE = '/llm/me';

/** A list response of llm-service: `{ items: [...] }`. */
interface Page<T> {
  readonly items: readonly T[];
}

/**
 * Requests whose body carries maps keyed by data (`configuration.baseUrl`, `secrets.apiKey`): the
 * global case converter would rename those keys, so the body goes in snake_case by hand and the
 * response is camelCased here.
 */
const keepKeysOptions = (): { context: HttpContext } => ({
  context: skipCaseConversion().set(SKIP_ERROR_TOAST, true),
});

/** The provider panel presents these read failures in its own safe states. */
const quiet = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/**
 * llm-service providers API, through the Gateway (`/api/llm/...`). The same calls serve the
 * platform (`/llm/admin/...`), a course (`/llm/courses/{courseId}/...`) and the calling teacher's
 * own keys (`/llm/me/...`), ADR-027.
 */
@Injectable({ providedIn: 'root' })
export class LlmProvidersService {
  private readonly http = inject(HttpGenericService);

  /**
   * @param scope platform or course
   * @returns base path of the scope's providers API
   */
  static basePath(scope: LlmScope): string {
    switch (scope.kind) {
      case 'global':
        return LLM_ADMIN_BASE;
      case 'mine':
        return LLM_MINE_BASE;
      default:
        return `/llm/courses/${encodeURIComponent(scope.courseId)}`;
    }
  }

  /**
   * @param scope platform or course (a teacher cannot read the platform routes)
   * @returns the installed protocols with the fields each one asks for
   */
  protocolsResource(
    scope: () => LlmScope | undefined,
  ): HttpResourceRef<readonly ProviderProtocol[]> {
    return this.http.resource<readonly ProviderProtocol[]>(
      () => {
        const current = scope();
        return current
          ? { url: `${LlmProvidersService.basePath(current)}/providers`, context: quiet() }
          : undefined;
      },
      { defaultValue: [], parse: (raw: unknown) => (raw as Page<ProviderProtocol>).items ?? [] },
    ) as HttpResourceRef<readonly ProviderProtocol[]>;
  }

  /**
   * @param scope platform or course; re-fetches when it changes
   * @returns the scope's provider cards
   */
  cardsResource(scope: () => LlmScope | undefined): HttpResourceRef<readonly ProviderCard[]> {
    return this.http.resource<readonly ProviderCard[]>(
      () => {
        const current = scope();
        return current
          ? {
              url: `${LlmProvidersService.basePath(current)}/provider-credentials`,
              context: quiet(),
            }
          : undefined;
      },
      {
        defaultValue: [],
        // "Quitar proveedor" only disables it, and the list still returns it: hide it here.
        parse: (raw: unknown) =>
          ((raw as Page<ProviderCard>).items ?? []).filter(card => card.state !== 'DISABLED'),
      },
    ) as HttpResourceRef<readonly ProviderCard[]>;
  }

  /**
   * @param scope platform or course
   * @returns where keys are stored and whether the Vault answers
   */
  statusResource(
    scope: () => LlmScope | undefined,
  ): HttpResourceRef<SecretStoreStatus | undefined> {
    return this.http.resource<SecretStoreStatus>(() => {
      const current = scope();
      return current
        ? { url: `${LlmProvidersService.basePath(current)}/secret-store/status`, context: quiet() }
        : undefined;
    });
  }

  /**
   * "Probar conexión" before saving: nothing is stored.
   *
   * @param scope platform or course
   * @param provider protocol, configuration and secrets to try
   * @returns latency and the models the provider offers
   */
  testNew(scope: LlmScope, provider: Omit<NewProvider, 'displayName'>): Observable<ConnectionTest> {
    return this.http
      .post<unknown>(
        `${LlmProvidersService.basePath(scope)}/provider-credentials/connection-test`,
        {
          provider_key: provider.providerKey,
          configuration: provider.configuration,
          secrets: provider.secrets,
        },
        keepKeysOptions(),
      )
      .pipe(map(camel<ConnectionTest>));
  }

  /**
   * "Agregar proveedor": the key goes to the Vault; only its mask comes back.
   *
   * @param scope platform or course
   * @param provider the new provider
   * @returns the new card
   */
  create(scope: LlmScope, provider: NewProvider): Observable<ProviderCard> {
    return this.http
      .post<unknown>(
        `${LlmProvidersService.basePath(scope)}/provider-credentials`,
        {
          provider_key: provider.providerKey,
          display_name: provider.displayName,
          configuration: provider.configuration,
          secrets: provider.secrets,
        },
        keepKeysOptions(),
      )
      .pipe(map(camel<ProviderCard>));
  }

  /**
   * Menu → "Probar conexión", with the key stored in the Vault.
   *
   * @param scope platform or course
   * @param id provider
   * @param options `quiet`: the caller handles failures locally, so suppress the global toast
   * @returns latency and models
   */
  testExisting(
    scope: LlmScope,
    id: string,
    options: { readonly quiet?: boolean } = {},
  ): Observable<ConnectionTest> {
    return this.http.post<ConnectionTest>(
      `${LlmProvidersService.basePath(scope)}/provider-credentials/${encodeURIComponent(id)}/connection-test`,
      {},
      options.quiet ? { context: new HttpContext().set(SKIP_ERROR_TOAST, true) } : undefined,
    );
  }

  /**
   * Menu → "Editar": name and configuration; the key is not touched.
   *
   * @param scope platform or course
   * @param id provider
   * @param changes new name and/or configuration
   * @returns the updated card
   */
  update(
    scope: LlmScope,
    id: string,
    changes: {
      readonly displayName?: string;
      readonly configuration?: Readonly<Record<string, string>>;
    },
  ): Observable<ProviderCard> {
    return this.http
      .patch<unknown>(
        `${LlmProvidersService.basePath(scope)}/provider-credentials/${encodeURIComponent(id)}`,
        { display_name: changes.displayName, configuration: changes.configuration },
        keepKeysOptions(),
      )
      .pipe(map(camel<ProviderCard>));
  }

  /**
   * Menu → "Probar y rotar": if the provider rejects the new key (422), the current one stays.
   *
   * @param scope platform or course
   * @param id provider
   * @param secrets the new key fields
   * @returns the card with the new mask and rotation date
   */
  rotate(
    scope: LlmScope,
    id: string,
    secrets: Readonly<Record<string, string>>,
  ): Observable<ProviderCard> {
    return this.http
      .put<unknown>(
        `${LlmProvidersService.basePath(scope)}/provider-credentials/${encodeURIComponent(id)}/secret`,
        { secrets },
        keepKeysOptions(),
      )
      .pipe(map(camel<ProviderCard>));
  }

  /**
   * Menu → "Quitar proveedor": 409 `credential_in_use` while a function uses it.
   *
   * @param scope platform or course
   * @param id provider
   * @returns completes when removed
   */
  remove(scope: LlmScope, id: string): Observable<void> {
    return this.http.delete<void>(
      `${LlmProvidersService.basePath(scope)}/provider-credentials/${encodeURIComponent(id)}`,
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /**
   * Registers a model of the provider so a function can use it.
   *
   * @param scope platform or course
   * @param id provider
   * @param modelId the provider's model id
   * @param kind chat or embedding; inferred from the name when absent
   * @returns the registered model (the same one if it already was)
   */
  registerModel(
    scope: LlmScope,
    id: string,
    modelId: string,
    kind?: ModelKind,
  ): Observable<ProviderModel> {
    return this.http.post<ProviderModel>(
      `${LlmProvidersService.basePath(scope)}/provider-credentials/${encodeURIComponent(id)}/models`,
      { modelId, kind },
      { context: quiet() },
    );
  }

  /**
   * Removes a registered model no function uses (409 otherwise).
   *
   * @param scope platform or course
   * @param deploymentId registered model
   * @returns completes when removed
   */
  removeModel(scope: LlmScope, deploymentId: string): Observable<void> {
    return this.http.delete<void>(
      `${LlmProvidersService.basePath(scope)}/model-deployments/${encodeURIComponent(deploymentId)}`,
    );
  }

  /**
   * Loads the limits of a model the provider does not publish (administrator only). 409 when the
   * provider already publishes the context window.
   *
   * @param id provider credential
   * @param deploymentId registered model
   * @param limits context window, tokenizer and reason
   * @returns the stored snapshot (source MANUAL)
   */
  setCapabilityLimits(
    id: string,
    deploymentId: string,
    limits: CapabilityLimitsInput,
  ): Observable<CapabilityLimitsSnapshot> {
    return this.http.put<CapabilityLimitsSnapshot>(
      LlmProvidersService.limitsPath(id, deploymentId),
      limits,
      { context: quiet() },
    );
  }

  /**
   * Removes the limits loaded by hand: the model goes back to "no certified limits".
   *
   * @param id provider credential
   * @param deploymentId registered model
   * @returns completes when removed
   */
  clearCapabilityLimits(id: string, deploymentId: string): Observable<void> {
    return this.http.delete<void>(LlmProvidersService.limitsPath(id, deploymentId), {
      context: quiet(),
    });
  }

  private static limitsPath(id: string, deploymentId: string): string {
    return `${LLM_ADMIN_BASE}/provider-credentials/${encodeURIComponent(id)}/deployments/${encodeURIComponent(deploymentId)}/capability-limits`;
  }
}

function camel<T>(raw: unknown): T {
  return transformKeys(raw, snakeToCamel) as T;
}
