import { convertToParamMap, DefaultUrlSerializer } from '@angular/router';

import {
  handsBackSavedContent,
  nodeHandBackState,
  readChallengeAuthoringContext,
  returnsToNode,
} from './challenge-authoring-context.util';

const COHORT_ID = '550e8400-e29b-41d4-a716-446655440000';
const SECTION_ID = '6ba7b810-9dad-41d1-80b4-00c04fd430c8';

describe('readChallengeAuthoringContext', () => {
  it('returns an empty context for a missing param map', () => {
    expect(readChallengeAuthoringContext(null)).toEqual({});
  });

  it('returns an empty context when the URL carries only unrelated params', () => {
    expect(
      readChallengeAuthoringContext(
        convertToParamMap({ type: 'THEORETICAL', challengeId: 'abc', extra: 'value' }),
      ),
    ).toEqual({});
  });

  it('reads the creation language, normalized, and drops anything that is not a language code', () => {
    expect(readChallengeAuthoringContext(convertToParamMap({ language: ' javascript ' }))).toEqual({
      language: 'JAVASCRIPT',
    });
    for (const junk of ['', 'java script', '../x', '1JAVA', 'a'.repeat(40)]) {
      expect(readChallengeAuthoringContext(convertToParamMap({ language: junk }))).toEqual({});
    }
  });

  it('reads the copilot instruction and drops one that is too long', () => {
    expect(
      readChallengeAuthoringContext(
        convertToParamMap({ copilotInstruction: '  Generá el práctico  ' }),
      ),
    ).toEqual({ copilotInstruction: 'Generá el práctico' });
    expect(
      readChallengeAuthoringContext(convertToParamMap({ copilotInstruction: 'a'.repeat(1_001) })),
    ).toEqual({});
  });

  it('reads the course context allowlisted fields', () => {
    expect(
      readChallengeAuthoringContext(
        convertToParamMap({
          origin: 'course',
          courseCohortId: COHORT_ID,
          sectionId: SECTION_ID,
          returnUrl: '/courses/12/sections/34',
        }),
      ),
    ).toEqual({
      origin: 'course',
      courseCohortId: COHORT_ID,
      sectionId: SECTION_ID,
      returnUrl: '/courses/12/sections/34',
    });
  });

  it('reads whether the node uses the AI, and ignores any other value', () => {
    expect(readChallengeAuthoringContext(convertToParamMap({ usesAi: 'true' }))).toEqual({
      usesAi: true,
    });
    expect(readChallengeAuthoringContext(convertToParamMap({ usesAi: ' false ' }))).toEqual({
      usesAi: false,
    });
    expect(readChallengeAuthoringContext(convertToParamMap({ usesAi: 'yes' }))).toEqual({});
  });

  it('reads the roadmap unit that waits for the challenge, dropping unsafe values', () => {
    expect(readChallengeAuthoringContext(convertToParamMap({ nodeUnitId: 'unit-7' }))).toEqual({
      nodeUnitId: 'unit-7',
    });
    expect(readChallengeAuthoringContext(convertToParamMap({ nodeUnitId: '../x?y' }))).toEqual({});
  });

  it('reads the «Contenido» step waiting on the return page, only with a way back', () => {
    expect(
      readChallengeAuthoringContext(
        convertToParamMap({ returnTo: 'content', returnUrl: '/courses/12/general' }),
      ),
    ).toEqual({ returnTo: 'content', returnUrl: '/courses/12/general' });
    expect(readChallengeAuthoringContext(convertToParamMap({ returnTo: 'content' }))).toEqual({});
    expect(
      readChallengeAuthoringContext(
        convertToParamMap({ returnTo: 'review', returnUrl: '/courses/12/general' }),
      ),
    ).toEqual({ returnUrl: '/courses/12/general' });
  });

  it('reads the grades page that opened the recalculation, only with a way back', () => {
    expect(
      readChallengeAuthoringContext(
        convertToParamMap({ returnTo: 'grades', returnUrl: '/courses/c1/grades?challengeId=ch1' }),
      ),
    ).toEqual({ returnTo: 'grades', returnUrl: '/courses/c1/grades?challengeId=ch1' });
    expect(readChallengeAuthoringContext(convertToParamMap({ returnTo: 'grades' }))).toEqual({});
  });

  it('keeps a trimmed challenge title only within the form length limit', () => {
    expect(readChallengeAuthoringContext(convertToParamMap({ title: '  Shared node  ' }))).toEqual({
      title: 'Shared node',
    });
    expect(readChallengeAuthoringContext(convertToParamMap({ title: '   ' }))).toEqual({});
    expect(readChallengeAuthoringContext(convertToParamMap({ title: 'x'.repeat(101) }))).toEqual(
      {},
    );
  });

  it('never returns the modality, which travels outside this context', () => {
    const context = readChallengeAuthoringContext(
      convertToParamMap({ origin: 'course', type: 'THEORETICAL' }),
    );

    expect(Object.keys(context)).not.toContain('type');
    expect(context).toEqual({ origin: 'course' });
  });

  describe('origin', () => {
    it('keeps only the course origin', () => {
      expect(readChallengeAuthoringContext(convertToParamMap({ origin: 'section' }))).toEqual({});
      expect(readChallengeAuthoringContext(convertToParamMap({ origin: 'Course' }))).toEqual({});
      expect(readChallengeAuthoringContext(convertToParamMap({ origin: ' course ' }))).toEqual({
        origin: 'course',
      });
    });

    it('is omitted when the URL does not declare it', () => {
      const context = readChallengeAuthoringContext(
        convertToParamMap({ courseCohortId: COHORT_ID, sectionId: SECTION_ID }),
      );

      expect(context).toEqual({ courseCohortId: COHORT_ID, sectionId: SECTION_ID });
      expect(context.origin).toBeUndefined();
    });
  });

  describe('course identifiers', () => {
    it('trims and keeps canonical UUIDs, whatever their letter case', () => {
      expect(
        readChallengeAuthoringContext(
          convertToParamMap({
            courseCohortId: '  ' + COHORT_ID + '  ',
            sectionId: SECTION_ID.toUpperCase(),
          }),
        ),
      ).toEqual({ courseCohortId: COHORT_ID, sectionId: SECTION_ID.toUpperCase() });
    });

    it('drops values that are not 8-4-4-4-12 hexadecimal UUIDs', () => {
      for (const invalid of [
        'cohort-1',
        '550e8400e29b41d4a716446655440000',
        '550e8400-e29b-41d4-a716-44665544000',
        '550e8400-e29b-41d4-a716-4466554400000',
        '550e8400-e29b-41d4-a716-44665544000g',
        '',
      ]) {
        expect(
          readChallengeAuthoringContext(convertToParamMap({ courseCohortId: invalid })),
        ).toEqual({});
        expect(readChallengeAuthoringContext(convertToParamMap({ sectionId: invalid }))).toEqual(
          {},
        );
      }
    });

    it('keeps the valid identifier even when the other one is invalid', () => {
      const context = readChallengeAuthoringContext(
        convertToParamMap({ courseCohortId: 'not-a-uuid', sectionId: SECTION_ID }),
      );

      expect(context).toEqual({ sectionId: SECTION_ID });
    });
  });

  describe('returnUrl', () => {
    it('keeps a local path with its literal query and fragment', () => {
      expect(
        readChallengeAuthoringContext(
          convertToParamMap({ returnUrl: '/courses/12/sections/34?tab=students#lista' }),
        ),
      ).toEqual({ returnUrl: '/courses/12/sections/34?tab=students#lista' });
    });

    it('preserves a return URL encoded in the entry URL through a router round trip', () => {
      const serializer = new DefaultUrlSerializer();
      const returnUrl = '/courses/12?title=100%25#section';
      const entry = serializer.parse(`/challenges/new?returnUrl=${encodeURIComponent(returnUrl)}`);
      const context = readChallengeAuthoringContext(entry.queryParamMap);

      expect(context.returnUrl).toBe(returnUrl);
      expect(serializer.serialize(serializer.parse(context.returnUrl!))).toBe(returnUrl);
    });

    it('drops malformed return URLs without losing the remaining course context', () => {
      for (const returnUrl of ['/courses/12?title=100%', '/courses/%E0%A4']) {
        expect(
          readChallengeAuthoringContext(convertToParamMap({ origin: 'course', returnUrl })),
        ).toEqual({ origin: 'course' });
      }
    });

    it('drops anything that could leave the application', () => {
      for (const unsafe of [
        'https://evil.example/steal',
        '//evil.example/steal',
        '/\\evil.example/steal',
        'courses/12',
        '',
      ]) {
        expect(readChallengeAuthoringContext(convertToParamMap({ returnUrl: unsafe }))).toEqual({});
      }
    });
  });

  it('omits the return path when the URL does not carry one', () => {
    expect(
      readChallengeAuthoringContext(
        convertToParamMap({ origin: 'course', courseCohortId: COHORT_ID }),
      ),
    ).toEqual({ origin: 'course', courseCohortId: COHORT_ID });
  });
});

describe('nodeHandBackState', () => {
  it('hands the challenge back only when a node editor opened the flow with a way back', () => {
    expect(nodeHandBackState({ nodeUnitId: 'u1', returnUrl: '/courses/1' }, 'c1')).toEqual({
      createdChallengeForNode: { nodeUnitId: 'u1', challengeId: 'c1' },
    });
    expect(nodeHandBackState({ returnUrl: '/courses/1' }, 'c1')).toBeUndefined();
    expect(nodeHandBackState({ nodeUnitId: 'u1' }, 'c1')).toBeUndefined();
    expect(
      nodeHandBackState({ nodeUnitId: 'u1', returnUrl: '/courses/1' }, undefined),
    ).toBeUndefined();
  });

  it('says the content was saved only when the editor saved it before leaving', () => {
    const context = { nodeUnitId: 'u1', returnUrl: '/courses/1' };
    const saved = nodeHandBackState(context, 'c1', true);

    expect(saved).toEqual({
      createdChallengeForNode: { nodeUnitId: 'u1', challengeId: 'c1', contentSaved: true },
    });
    expect(handsBackSavedContent(saved, 'c1')).toBe(true);
    expect(handsBackSavedContent(saved, 'c2')).toBe(false);
    expect(handsBackSavedContent(nodeHandBackState(context, 'c1'), 'c1')).toBe(false);
    expect(handsBackSavedContent(null, 'c1')).toBe(false);
    expect(handsBackSavedContent({ navigationId: 3 }, 'c1')).toBe(false);
  });

  it('carries the node already created for the challenge and whether it shows once published', () => {
    const context = readChallengeAuthoringContext(
      convertToParamMap({
        nodeUnitId: 'u1',
        nodeId: 'node-1',
        publishVisible: 'false',
        returnUrl: '/courses/1',
      }),
    );

    expect(nodeHandBackState(context, 'c1')).toEqual({
      createdChallengeForNode: {
        nodeUnitId: 'u1',
        challengeId: 'c1',
        nodeId: 'node-1',
        publishVisible: false,
      },
    });
  });

  it('ignores a node id or a visibility the URL does not write as expected', () => {
    expect(
      readChallengeAuthoringContext(convertToParamMap({ nodeId: 'a b', publishVisible: 'yes' })),
    ).toEqual({});
  });
});

describe('returnsToNode', () => {
  it('goes back to the node when a node opened the flow with a way back', () => {
    expect(returnsToNode({ nodeUnitId: 'u1', returnUrl: '/courses/1/general' })).toBe(true);
  });

  it('names the course without a node, and «Contenido» when that step waits', () => {
    expect(returnsToNode({ returnUrl: '/courses/1/general' })).toBe(false);
    expect(returnsToNode({ nodeUnitId: 'u1' })).toBe(false);
    expect(
      returnsToNode({ nodeUnitId: 'u1', returnUrl: '/courses/1/general', returnTo: 'content' }),
    ).toBe(false);
  });
});
