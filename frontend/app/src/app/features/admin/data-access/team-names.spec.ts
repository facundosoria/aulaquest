import { TEAM_NAMES, knownTeamName, teamName } from './team-names';

describe('team-names', () => {
  it('teamName_knownCode_returnsItsName', () => {
    expect(teamName('T03')).toBe('Desafíos');
    expect(teamName('T07')).toBe('Evaluación con IA');
  });

  it('teamName_unknownCode_keepsTheCode', () => {
    expect(teamName('T99')).toBe('T99');
  });

  it('knownTeamName_codeNamedLikeAPrototypeMember_hasNoName', () => {
    expect(knownTeamName('toString')).toBeUndefined();
    expect(teamName('toString')).toBe('toString');
  });

  it('knownTeamName_translatorWithEntry_returnsTheTranslation', () => {
    expect(knownTeamName('T03', key => (key === 'admin.teamNames.T03' ? 'Challenges' : key))).toBe(
      'Challenges',
    );
  });

  it('knownTeamName_translatorEchoesTheKey_fallsBackToTheSpanishNameNeverTheKey', () => {
    expect(knownTeamName('T03', key => key)).toBe('Desafíos');
    expect(teamName('T03', key => key)).toBe('Desafíos');
    expect(knownTeamName('T03', () => '')).toBe('Desafíos');
  });

  it('TEAM_NAMES_everyTheBackofficeReadsFrom_hasAName', () => {
    // The teams whose events or metrics the Backoffice reads, and the Backoffice itself.
    for (const code of ['T01', 'T02', 'T03', 'T05', 'T07', 'T08', 'T10', 'T12']) {
      expect(TEAM_NAMES[code]).toBeTruthy();
    }
  });
});
