import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CourseEvaluatorSkillsService, ESTIMATE_MODEL } from './evaluator-skills-api';
import {
  ContextEstimate,
  estimateTone,
  EvaluatorSkill,
  latestSkills,
  skillSelectionKey,
  SkillCatalogEntry,
  SkillVersion,
  withCourseState,
} from './evaluator-skills.models';

const estimate = (used: number, limit = 1000, within = used <= limit): ContextEstimate => ({
  model: ESTIMATE_MODEL,
  estimated_tokens: used,
  limit_tokens: limit,
  components: {},
  exact_tokenizer: false,
  within_limit: within,
});

describe('evaluator skills rules', () => {
  it('warns past 80 % of the limit and marks what goes over it', () => {
    expect(estimateTone(estimate(800))).toBe('success');
    expect(estimateTone(estimate(801))).toBe('warning');
    expect(estimateTone(estimate(1001))).toBe('danger');
    expect(estimateTone(estimate(10, 1000, false))).toBe('danger');
  });

  it('compares selections whatever their order', () => {
    expect(skillSelectionKey(['b', 'a', 'b'])).toBe(skillSelectionKey(new Set(['a', 'b'])));
  });
});

const entry = (key: string, version: number, id = `${key}-${version}`): SkillCatalogEntry => ({
  skill_version_id: id,
  artifact_id: `artifact-${key}`,
  skill_key: key,
  name: key.toUpperCase(),
  description: null,
  visibility: 'PUBLIC',
  state: 'AVAILABLE',
  execution_order: 0,
  tags: [],
  version,
});

const attachedVersion = (key: string, version: number): SkillVersion => ({
  skill_version_id: `${key}-${version}`,
  artifact_id: `artifact-${key}`,
  skill_key: key,
  name: key.toUpperCase(),
  version,
  state: 'AVAILABLE',
  content_hash: 'h'.repeat(64),
});

describe('versioned skills rules', () => {
  it('keeps the latest version of each skill and no description as empty text', () => {
    const skills = latestSkills([entry('a', 1), entry('b', 1), entry('a', 3), entry('a', 2)]);

    expect(skills.map(skill => [skill.skill_key, skill.version])).toEqual([
      ['a', 3],
      ['b', 1],
    ]);
    expect(skills.every(skill => !skill.is_active && skill.description === '')).toBe(true);
  });

  it('marks the skills the course has on and runs the version it has pinned', () => {
    const catalog = latestSkills([entry('a', 2), entry('b', 1)]);

    const merged = withCourseState(catalog, [attachedVersion('a', 1)]);

    expect(merged.find(skill => skill.skill_key === 'a')).toMatchObject({
      is_active: true,
      skill_version_id: 'a-1',
      version: 1,
    });
    expect(merged.find(skill => skill.skill_key === 'b')?.is_active).toBe(false);
  });

  it('keeps a skill the course has on even when the catalog no longer lists it', () => {
    const merged = withCourseState(latestSkills([entry('b', 1)]), [attachedVersion('gone', 4)]);

    expect(merged.map(skill => skill.skill_key)).toEqual(['gone', 'b']);
    expect(merged[0]).toMatchObject({ is_active: true, skill_version_id: 'gone-4' });
  });

  it('keeps the server order of attached skills', () => {
    const catalog = latestSkills([entry('a', 1), entry('b', 1), entry('c', 1)]);
    const merged = withCourseState(catalog, [attachedVersion('b', 1), attachedVersion('a', 1)]);
    expect(merged.map(skill => skill.skill_key)).toEqual(['b', 'a', 'c']);
  });
});

describe('CourseEvaluatorSkillsService (wire contract)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  const skill = (key: string): EvaluatorSkill => ({
    skill_key: key,
    skill_version_id: `${key}-1`,
    name: key,
    description: '',
    is_active: true,
  });

  it('replaces the active skills of the course with their exact versions in snake_case', () => {
    TestBed.inject(CourseEvaluatorSkillsService)
      .saveCourseSkills('c1', [skill('rigor'), skill('estilo')])
      .subscribe();

    const request = http.expectOne('/api/llm/courses/c1/evaluator-skill-attachments');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ skill_version_ids: ['rigor-1', 'estilo-1'] });
    // The panel explains a failed save itself: no global toast on top.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush([]);
  });

  it('can leave the course without skills', () => {
    TestBed.inject(CourseEvaluatorSkillsService).saveCourseSkills('c1', []).subscribe();

    const request = http.expectOne('/api/llm/courses/c1/evaluator-skill-attachments');
    expect(request.request.body).toEqual({ skill_version_ids: [] });
    request.flush([]);
  });

  it('reads a skill instruction by its version and leaves the answer untouched', () => {
    let instruction = '';
    TestBed.inject(CourseEvaluatorSkillsService)
      .content({ skill_version_id: 'a b' })
      .subscribe(content => (instruction = content.system_instruction));

    http.expectOne('/api/llm/evaluator-skill-versions/a%20b/content').flush({
      skill_version_id: 'a b',
      artifact_id: 'x',
      skill_key: 'a',
      name: 'A',
      version: 1,
      state: 'AVAILABLE',
      content_hash: 'h',
      content_markdown: 'Sé estricto',
    });
    expect(instruction).toBe('Sé estricto');
  });

  it('asks for the estimate with the components by name and the model as a query', () => {
    let result: ContextEstimate | undefined;
    TestBed.inject(CourseEvaluatorSkillsService)
      .estimate({ golden_set_cases: 'STUDENT: hola', skill_rigor: 'Sé estricto' })
      .subscribe(value => (result = value));

    const request = http.expectOne(req => req.url === '/api/llm/evaluator-skill-context/estimate');
    expect(request.request.method).toBe('POST');
    expect(request.request.params.get('model')).toBe(ESTIMATE_MODEL);
    // The panel explains a failed estimate itself: no global toast on top.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({
      golden_set_cases: 'STUDENT: hola',
      skill_rigor: 'Sé estricto',
    });
    request.flush(estimate(12));
    expect(result?.estimated_tokens).toBe(12);
    expect(result?.within_limit).toBe(true);
  });
});
