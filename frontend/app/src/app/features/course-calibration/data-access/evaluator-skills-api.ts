import { computed, inject, Injectable } from '@angular/core';
import { map, Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { CalibrationResource, coursePath, QUIET_WIRE, safe } from './course-calibration-api';
import {
  ContextEstimate,
  EvaluatorSkill,
  EvaluatorSkillContent,
  latestSkills,
  SkillCatalogEntry,
  SkillVersion,
  withCourseState,
} from './evaluator-skills.models';

/**
 * Model name the estimate is asked for. A teacher cannot read which model the course evaluator
 * uses (that endpoint is admin only), and the server only changes how it counts: an exact
 * tokenizer for GPT-like names, about four characters per token for anything else. The screen
 * says the count is approximate when `exact_tokenizer` comes back false.
 */
export const ESTIMATE_MODEL = 'course-evaluator';

/** Path of the catalog of versioned skills. */
const CATALOG_PATH = '/llm/evaluator-skill-catalog';

/** @param courseId a course cohort @returns where its attached skill versions live */
const attachmentsPath = (courseId: string): string =>
  `${coursePath(courseId)}/evaluator-skill-attachments`;

/**
 * The evaluator skills of a course and the context they add to a calibration, over the versioned
 * catalog. The panel that uses them explains every failure, so none of them raises the global
 * error toast.
 */
@Injectable({ providedIn: 'root' })
export class CourseEvaluatorSkillsService {
  private readonly http = inject(HttpGenericService);

  /**
   * @param courseId course cohort, or undefined to stay idle
   * @returns every skill the teacher may pick (latest version), with `is_active` for the ones the
   *   course has on and the version it has pinned
   */
  courseSkillsResource(courseId: () => string | undefined): CalibrationResource<EvaluatorSkill[]> {
    const catalog = this.catalogResource(() => courseId() !== undefined);
    const attached = safe(
      this.http.resource<SkillVersion[]>(() => {
        const id = courseId();
        return id ? { url: attachmentsPath(id), context: QUIET_WIRE.context } : undefined;
      }),
    );
    return {
      value: computed((): EvaluatorSkill[] | undefined => {
        const skills = catalog.value();
        const versions = attached.value();
        return skills && versions ? withCourseState(skills, versions) : undefined;
      }),
      isLoading: computed(() => catalog.isLoading() || attached.isLoading()),
      error: computed(() => catalog.error() ?? attached.error()),
      reload: (): boolean => {
        const reloadedCatalog = catalog.reload();
        const reloadedAttached = attached.reload();
        return reloadedCatalog || reloadedAttached;
      },
    };
  }

  /** @param when whether to read now @returns the skills catalog the teacher may pick from */
  catalogResource(when: () => boolean): CalibrationResource<EvaluatorSkill[]> {
    return safe(
      this.http.resource<EvaluatorSkill[]>(
        () =>
          when()
            ? {
                url: CATALOG_PATH,
                params: { include_own: true },
                context: QUIET_WIRE.context,
              }
            : undefined,
        { parse: raw => latestSkills(raw as SkillCatalogEntry[]) },
      ),
    );
  }

  /**
   * Replaces the active skills of the course: the next calibration uses exactly these versions.
   * A version the server does not know answers 404, one that cannot be attached answers 409.
   *
   * @param courseId course cohort
   * @param skills the skills that stay on, each with the version to run
   */
  saveCourseSkills(
    courseId: string,
    skills: readonly EvaluatorSkill[],
  ): Observable<SkillVersion[]> {
    return this.http.put<SkillVersion[]>(
      attachmentsPath(courseId),
      { skill_version_ids: skills.map(skill => skill.skill_version_id) },
      QUIET_WIRE,
    );
  }

  /** @param skill a skill @returns the text its version adds to the evaluator prompt */
  content(skill: Pick<EvaluatorSkill, 'skill_version_id'>): Observable<EvaluatorSkillContent> {
    return this.http
      .get<SkillVersion>(
        `/llm/evaluator-skill-versions/${encodeURIComponent(skill.skill_version_id)}/content`,
        QUIET_WIRE,
      )
      .pipe(
        map(version => ({
          skill_key: version.skill_key,
          name: version.name,
          system_instruction: version.content_markdown ?? '',
          version: version.version,
          content_hash: version.content_hash,
        })),
      );
  }

  /**
   * @param components each part of the context by name (its text)
   * @returns the tokens of each part, the total and the server's limit
   */
  estimate(components: Readonly<Record<string, string>>): Observable<ContextEstimate> {
    return this.http.post<ContextEstimate>('/llm/evaluator-skill-context/estimate', components, {
      ...QUIET_WIRE,
      params: { model: ESTIMATE_MODEL },
    });
  }
}
