import { englishI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import { ProblemDetails } from '../../../core/models/problem-details.model';
import {
  githubEmailMismatchMessage,
  githubEmailMismatchOf,
  providerAccountTakenMessage,
  providerAlreadyLinkedMessage,
} from './git-link-errors';

const LABELS = ['GitHub', 'Bitbucket', 'GitLab'] as const;
const es = spanishI18n();
const en = englishI18n();

const complete = {
  provider: 'GITLAB',
  providerUsername: 'ada',
  providerEmail: 'p***@gmail.com',
  accountEmail: 'a***@frc.utn.edu.ar',
};

describe('git link error copy', () => {
  describe('githubEmailMismatchMessage', () => {
    it('keeps naming GitHub by default', () => {
      expect(githubEmailMismatchMessage(es, complete)).toBe(
        'El GitHub @ada tiene el mail p***@gmail.com, pero tu cuenta usa a***@frc.utn.edu.ar. ' +
          'Cambiá el mail principal verificado de tu GitHub (o usá otra cuenta de GitHub) y reintentá.',
      );
    });

    for (const label of LABELS) {
      it(`names ${label} everywhere in the message`, () => {
        const message = githubEmailMismatchMessage(es, complete, label);

        expect(message).toContain(`El ${label} @ada tiene el mail p***@gmail.com`);
        expect(message).toContain(`tu ${label} (o usá otra cuenta de ${label})`);
      });
    }

    it('falls back to the generic message with the provider name when a field is missing', () => {
      const message = githubEmailMismatchMessage(
        es,
        { ...complete, providerEmail: null },
        'Bitbucket',
      );

      expect(message).toBe(
        'El mail de tu Bitbucket no coincide con el de tu cuenta. ' +
          'Cambiá el mail principal verificado de tu Bitbucket (o usá otra cuenta de Bitbucket) y reintentá.',
      );
    });
  });

  describe('in English', () => {
    it('words the mismatch, the already linked and the taken copy in English', () => {
      expect(githubEmailMismatchMessage(en, complete, 'GitLab')).toBe(
        'The GitLab @ada has the email p***@gmail.com, but your account uses a***@frc.utn.edu.ar. ' +
          'Change the verified primary email of your GitLab (or use another GitLab account) and try again.',
      );
      expect(providerAlreadyLinkedMessage(en, 'GitHub')).toBe(
        'You already have a GitHub account linked to this account.',
      );
      expect(providerAccountTakenMessage(en, 'GitHub')).toBe(
        'This GitHub account is already used by another account.',
      );
    });
  });

  describe('githubEmailMismatchOf', () => {
    it('reads the extensions from the problem', () => {
      const problem = {
        ...complete,
        type: 't',
        title: 't',
        status: 409,
      } as unknown as ProblemDetails;

      expect(githubEmailMismatchOf(problem)).toEqual(complete);
    });

    it('degrades to nulls for a missing or blank problem', () => {
      const empty = {
        provider: null,
        providerUsername: null,
        providerEmail: null,
        accountEmail: null,
      };

      expect(githubEmailMismatchOf(null)).toEqual(empty);
      expect(githubEmailMismatchOf(undefined)).toEqual(empty);
      expect(
        githubEmailMismatchOf({ provider: '  ', providerUsername: 7 } as unknown as ProblemDetails),
      ).toEqual(empty);
    });
  });

  describe('conflict messages', () => {
    for (const label of LABELS) {
      it(`names ${label} when it is already linked`, () => {
        expect(providerAlreadyLinkedMessage(es, label)).toBe(
          `Ya tenés una cuenta de ${label} vinculada a esta cuenta.`,
        );
      });

      it(`names ${label} when the account is taken`, () => {
        expect(providerAccountTakenMessage(es, label)).toBe(
          `Este ${label} ya está usado por otra cuenta.`,
        );
      });
    }
  });
});
