import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { EMPTY, Observable, expand, map, reduce } from 'rxjs';

import { HttpGenericService, skipErrorToast, SKIP_ERROR_TOAST } from '../../../../../core/http';
import { skipCaseConversion } from '../../../../../core/interceptors/case-converter.interceptor';
import { OrganizationScopedStorageService } from '../../../../../core/organization/organization-scoped-storage.service';
import { MAX_PAGE_SIZE } from '../../../../../core/pagination';

import {
  GlobalParameter,
  ParameterOrigin,
  ParameterReadiness,
  ParameterClassification,
  isDynamicParameterKey,
} from './global-parameter.model';
import {
  ParameterDefinitionRequest,
  ParameterDefinitionResponse,
  MicroserviceCapabilitiesResponse,
} from './parameter-definition-creation.models';
import { ParameterFileFormat } from './parameter-export';

/** Endpoint of the parameters registry owned by the Backoffice (HU01). */
export const PARAMETERS_ENDPOINT = '/backoffice/parameters';

/** Endpoint that builds one tab of the registry as a PDF or Excel file. */
export const PARAMETERS_EXPORT_ENDPOINT = `${PARAMETERS_ENDPOINT}/export`;

/**
 * A parameter as Backoffice `ParameterResponseDto` sends it, read without the case converter.
 * Every field is camelCase except `value_type` and `updated_at`: a new snake_case field of the
 * DTO must be added here and mapped in `toGlobalParameter`, or it is dropped.
 */
type WireParameter = Omit<
  GlobalParameter,
  'valueType' | 'updatedAt' | 'ownerMicroservice' | 'parameterType'
> & {
  value_type?: string;
  updated_at?: string;
  owner_microservice?: string;
  parameter_type?: ParameterClassification;
  parameterType?: ParameterClassification;
  dynamic?: boolean;
  origin?: ParameterOrigin;
  readiness?: ParameterReadiness;
  drift?: boolean;
};

/** Column the catalog asks the Backoffice to sort by, and in which direction. */
export interface ParameterCatalogSort {
  column: 'key' | 'name';
  direction: 'asc' | 'desc';
}

/**
 * One page of one tab of the catalog, as the table asks for it. The filters apply to the whole
 * catalog on the Backoffice, so the total counts every matching parameter and not only this page.
 */
export interface ParameterCatalogQuery {
  type: ParameterClassification;
  /** ACTIVE leaves the deprecated out, INACTIVE keeps only them; absent lists every status. */
  status?: 'ACTIVE' | 'INACTIVE';
  /** Text searched in the key, the name and the description; absent searches nothing. */
  search?: string;
  /** Absent keeps the order by key. */
  sort?: ParameterCatalogSort;
  page: number;
  size: number;
}

/** A page of the catalog and how many parameters match its query across every page. */
export interface ParameterCatalogPage {
  items: GlobalParameter[];
  total: number;
}

/** Query string of a catalog page: page and size always, every filter only when it applies. */
function catalogParams(query: ParameterCatalogQuery): Record<string, string | number> {
  return {
    page: query.page,
    size: query.size,
    type: query.type,
    ...(query.status ? { status: query.status } : {}),
    ...(query.search ? { q: query.search } : {}),
    ...(query.sort ? { sort: `${query.sort.column},${query.sort.direction}` } : {}),
  };
}

/**
 * Reads the page envelope (`content`, `total_elements`, read without the case converter). A body
 * that is not an envelope reads as an empty page, like an empty registry.
 */
function toCatalogPage(raw: unknown): ParameterCatalogPage {
  const envelope = (raw ?? {}) as { content?: unknown; total_elements?: unknown };
  const items = Array.isArray(envelope.content)
    ? (envelope.content as WireParameter[]).map(toGlobalParameter)
    : [];
  const total =
    typeof envelope.total_elements === 'number' ? envelope.total_elements : items.length;
  return { items, total };
}

function toGlobalParameter({
  value_type,
  updated_at,
  owner_microservice,
  parameter_type,
  parameterType,
  dynamic,
  ...param
}: WireParameter): GlobalParameter {
  const computedDynamic = dynamic ?? (isDynamicParameterKey(param.key) ? true : undefined);
  const resolvedType = parameter_type ?? parameterType;
  return {
    ...param,
    ...(resolvedType !== undefined ? { parameterType: resolvedType } : {}),
    ...(computedDynamic !== undefined ? { dynamic: computedDynamic } : {}),
    ...(value_type === undefined ? {} : { valueType: value_type }),
    ...(updated_at === undefined ? {} : { updatedAt: updated_at }),
    ...(owner_microservice === undefined ? {} : { ownerMicroservice: owner_microservice }),
  };
}

/**
 * Data-access service for the global parameters catalog (Slice 01, HU01).
 *
 * The list answers a plain JSON array without `page` and `size`, and the page envelope
 * (`content`, `total_elements`) with them; neither comes in an `ApiResponse` envelope.
 * Resources must be created from an injection context (e.g. a component
 * field initializer).
 */
@Injectable({ providedIn: 'root' })
export class ParametersService {
  private readonly httpService = inject(HttpGenericService);
  private readonly scope = inject(OrganizationScopedStorageService).scope;

  /**
   * Reactive query for every parameter stored in the Backoffice registry.
   *
   * Skips the case converter like the update does: the value is free JSON whose keys
   * (e.g. PAR-12 `initial_lives`) must reach the edit form, and go back, exactly as stored.
   * A body that is not an array (empty, `null`, an envelope) reads as no parameters, so the
   * catalog still shows the static ones. The catalog tells a failure itself, so no global toast
   * repeats it.
   */
  parametersResource(): HttpResourceRef<GlobalParameter[] | undefined> {
    return this.httpService.resource<GlobalParameter[]>(
      () => ({
        // The registry is the organization's own: a new scope fetches it again instead of keeping
        // the previous organization's list.
        url: this.inScope(PARAMETERS_ENDPOINT),
        context: skipCaseConversion().set(SKIP_ERROR_TOAST, true),
      }),
      { parse: raw => (Array.isArray(raw) ? (raw as WireParameter[]).map(toGlobalParameter) : []) },
    );
  }

  /**
   * Reactive query for one page of one tab of the catalog. The Backoffice filters, sorts and
   * slices the whole catalog, so the browser never downloads more than the page it shows. Like
   * the whole list, it skips the case converter and the global toast.
   *
   * @param query page, size, tab, filters and order; a change asks the Backoffice again.
   */
  catalogPageResource(
    query: () => ParameterCatalogQuery,
  ): HttpResourceRef<ParameterCatalogPage | undefined> {
    return this.httpService.resource<ParameterCatalogPage>(
      () => ({
        url: this.inScope(PARAMETERS_ENDPOINT),
        params: catalogParams(query()),
        context: skipCaseConversion().set(SKIP_ERROR_TOAST, true),
      }),
      { parse: toCatalogPage },
    );
  }

  /**
   * Every parameter of one tab, whatever its status, for a JSON or CSV download. It reads the
   * biggest pages the Backoffice gives, one after another, only when the admin asks for the file.
   * The page words any failure in its own toast, so the global one is skipped.
   *
   * @param type tab of the catalog: SYSTEM or COURSE parameters.
   * @returns an Observable emitting the parameters of the tab once every page arrived.
   */
  catalogTab(type: ParameterClassification): Observable<GlobalParameter[]> {
    const pageOf = (page: number): Observable<ParameterCatalogPage & { page: number }> =>
      this.httpService
        .get<unknown>(PARAMETERS_ENDPOINT, {
          params: catalogParams({ type, page, size: MAX_PAGE_SIZE }),
          context: skipErrorToast(skipCaseConversion()),
        })
        .pipe(map(raw => ({ page, ...toCatalogPage(raw) })));
    return pageOf(0).pipe(
      expand(current =>
        current.items.length > 0 && (current.page + 1) * MAX_PAGE_SIZE < current.total
          ? pageOf(current.page + 1)
          : EMPTY,
      ),
      reduce((all: GlobalParameter[], current) => [...all, ...current.items], []),
    );
  }

  /**
   * Queries capabilities declared by a microservice via Backoffice (Phase 2, Issue #1055).
   *
   * @param ownerMicroservice function returning the selected microservice key.
   */
  capabilitiesResource(
    ownerMicroservice: () => string | undefined,
  ): HttpResourceRef<MicroserviceCapabilitiesResponse | undefined> {
    return this.httpService.resource<MicroserviceCapabilitiesResponse>(() => {
      const owner = ownerMicroservice();
      if (!owner) {
        return undefined;
      }
      return {
        url: this.inScope(`${PARAMETERS_ENDPOINT}/capabilities?owner=${encodeURIComponent(owner)}`),
        context: skipCaseConversion().set(SKIP_ERROR_TOAST, true),
      };
    });
  }

  /**
   * Registers a new dynamic parameter definition in the Backoffice registry (HU18, S3-03/S3-07).
   *
   * @param payload Request payload declaring key, name, microservice, type, data type and rules.
   * @returns Observable emitting the created definition response.
   */
  createParameter(payload: ParameterDefinitionRequest): Observable<ParameterDefinitionResponse> {
    return this.httpService.post<ParameterDefinitionResponse, ParameterDefinitionRequest>(
      PARAMETERS_ENDPOINT,
      payload,
      // Both forms that create a parameter show the failure under it (createError).
      { context: skipErrorToast(skipCaseConversion()) },
    );
  }

  /**
   * Downloads one tab of the registry as a file the Backoffice builds. The file holds every
   * parameter of the tab for the active organization, whatever the screen filters. The page
   * words any failure in its own toast, so the global one is skipped.
   *
   * @param type tab of the catalog: SYSTEM or COURSE parameters.
   * @param format file format the Backoffice builds.
   * @returns an Observable emitting the file as a Blob.
   */
  downloadParametersExport(
    type: ParameterClassification,
    format: ParameterFileFormat,
  ): Observable<Blob> {
    return this.httpService.getBlob(PARAMETERS_EXPORT_ENDPOINT, {
      params: { type, format },
      context: skipErrorToast(),
    });
  }

  /**
   * Reads the active scope so a resource that calls this inside its request refetches when the
   * organization or account changes. The URL is returned untouched: the organization travels in
   * the session, never in the query.
   */
  private inScope(url: string): string {
    this.scope();
    return url;
  }
}
