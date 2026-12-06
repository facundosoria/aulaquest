import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../core/http';
import {
  StudentKeyCatalog,
  StudentKeyCatalogModel,
  StudentKeyCatalogModelRequest,
  StudentKeyCatalogProvider,
  StudentKeyCatalogProviderRequest,
  StudentKeyPolicy,
  StudentKeyPolicyRequest,
  StudentKeyProviderImpact,
  StudentKeysReport,
} from './student-key-policy.models';

const policyUrl = (courseId: string): string =>
  `/llm/courses/${encodeURIComponent(courseId)}/student-key-policy`;

const catalogUrl = (courseId: string): string =>
  `/llm/courses/${encodeURIComponent(courseId)}/student-key-catalog`;

/**
 * llm-service API of the course policy for the students' own keys. `courseId` is the cohort id.
 * The screen tells every failure, so the requests skip the global toast.
 */
@Injectable({ providedIn: 'root' })
export class StudentKeyPolicyService {
  private readonly http = inject(HttpGenericService);

  policy(courseId: string): Observable<StudentKeyPolicy> {
    return this.http.get<StudentKeyPolicy>(policyUrl(courseId), { context: skipErrorToast() });
  }

  save(courseId: string, request: StudentKeyPolicyRequest): Observable<StudentKeyPolicy> {
    return this.http.put<StudentKeyPolicy>(policyUrl(courseId), request, {
      context: skipErrorToast(),
    });
  }

  /** Back to the platform key. */
  reset(courseId: string): Observable<void> {
    return this.http.delete<void>(policyUrl(courseId), { context: skipErrorToast() });
  }

  /** How many students of the course keep the provider as primary and as backup key. */
  providerImpact(courseId: string, provider: string): Observable<StudentKeyProviderImpact> {
    return this.http.get<StudentKeyProviderImpact>(`${policyUrl(courseId)}/provider-impact`, {
      params: { provider },
      context: skipErrorToast(),
    });
  }

  /** Key status of the course roster: the server lists the students, no ids are sent. */
  studentKeys(courseId: string): Observable<StudentKeysReport> {
    return this.http.get<StudentKeysReport>(
      `/llm/courses/${encodeURIComponent(courseId)}/student-keys`,
      { context: skipErrorToast() },
    );
  }

  catalog(courseId: string): Observable<StudentKeyCatalog> {
    return this.http.get<StudentKeyCatalog>(catalogUrl(courseId), { context: skipErrorToast() });
  }

  addCatalogProvider(
    courseId: string,
    request: StudentKeyCatalogProviderRequest,
  ): Observable<StudentKeyCatalogProvider> {
    return this.http.post<StudentKeyCatalogProvider>(`${catalogUrl(courseId)}/providers`, request, {
      context: skipErrorToast(),
    });
  }

  removeCatalogProvider(courseId: string, providerId: string): Observable<void> {
    return this.http.delete<void>(
      `${catalogUrl(courseId)}/providers/${encodeURIComponent(providerId)}`,
      { context: skipErrorToast() },
    );
  }

  addCatalogModel(
    courseId: string,
    request: StudentKeyCatalogModelRequest,
  ): Observable<StudentKeyCatalogModel> {
    return this.http.post<StudentKeyCatalogModel>(`${catalogUrl(courseId)}/models`, request, {
      context: skipErrorToast(),
    });
  }

  removeCatalogModel(courseId: string, deploymentId: string): Observable<void> {
    return this.http.delete<void>(
      `${catalogUrl(courseId)}/models/${encodeURIComponent(deploymentId)}`,
      { context: skipErrorToast() },
    );
  }
}
