import { resolveClipRoles, shortClipName } from './help-mascot.clips';

describe('help mascot clips', () => {
  it('drops the armature prefix', () => {
    expect(shortClipName('CharacterArmature|Wave')).toBe('Wave');
    expect(shortClipName('Idle')).toBe('Idle');
  });

  it('picks the clips of a ground pet with the usual set (zombie, yeti, ninja...)', () => {
    const names = [
      'CharacterArmature|Death',
      'CharacterArmature|Idle',
      'CharacterArmature|Jump',
      'CharacterArmature|No',
      'CharacterArmature|Run',
      'CharacterArmature|Walk',
      'CharacterArmature|Wave',
      'CharacterArmature|Yes',
    ];

    expect(resolveClipRoles(names)).toEqual({
      idle: 'CharacterArmature|Idle',
      greet: 'CharacterArmature|Wave',
      hop: 'CharacterArmature|Jump',
      cheer: 'CharacterArmature|Yes',
      sig: 'CharacterArmature|Wave',
    });
  });

  it('jumps with the air and landing clips when the jump comes split in three (cactoro...)', () => {
    const names = [
      'CharacterArmature|Idle',
      'CharacterArmature|Jump',
      'CharacterArmature|Jump_Idle',
      'CharacterArmature|Jump_Land',
      'CharacterArmature|Yes',
    ];

    const roles = resolveClipRoles(names);

    // `Jump` alone is only the take-off: it is not used.
    expect(roles.hop).toBeUndefined();
    expect(roles.air).toBe('CharacterArmature|Jump_Idle');
    expect(roles.land).toBe('CharacterArmature|Jump_Land');
  });

  it('picks the clips of a flying pet (ghost, demon, dragon...)', () => {
    const names = [
      'CharacterArmature|Death',
      'CharacterArmature|Fast_Flying',
      'CharacterArmature|Flying_Idle',
      'CharacterArmature|Headbutt',
      'CharacterArmature|No',
      'CharacterArmature|Yes',
    ];

    expect(resolveClipRoles(names)).toEqual({
      idle: 'CharacterArmature|Flying_Idle',
      greet: 'CharacterArmature|Yes',
      hop: 'CharacterArmature|Yes',
      cheer: 'CharacterArmature|Fast_Flying',
      sig: 'CharacterArmature|No',
    });
  });

  it('picks the robot clips, which have their own names', () => {
    const names = [
      'RobotArmature|Robot_Dance',
      'RobotArmature|Robot_Idle',
      'RobotArmature|Robot_Jump',
      'RobotArmature|Robot_ThumbsUp',
      'RobotArmature|Robot_Wave',
    ];

    const roles = resolveClipRoles(names);

    expect(roles.idle).toBe('RobotArmature|Robot_Idle');
    expect(roles.cheer).toBe('RobotArmature|Robot_Dance');
    expect(roles.hop).toBe('RobotArmature|Robot_Jump');
    expect(roles.greet).toBe('RobotArmature|Robot_Wave');
  });

  it('uses only what the model has: the fox jumps and gallops on its legs, it does not wave', () => {
    const names = [
      'Attack',
      'Death',
      'Eating',
      'Gallop',
      'Gallop_Jump',
      'Idle',
      'Idle_2',
      'Jump_ToIdle',
      'Walk',
    ];

    const roles = resolveClipRoles(names);

    expect(roles.idle).toBe('Idle');
    expect(roles.hop).toBe('Jump_ToIdle');
    expect(roles.cheer).toBe('Gallop_Jump');
    expect(roles.sig).toBe('Eating');
    expect(roles.fidget).toBe('Idle_2');
    expect(roles.greet).toBeUndefined();
  });

  it('works with a model that has a single idle-like clip, or none at all', () => {
    expect(resolveClipRoles(['Bat_Attack', 'Bat_Flying', 'Bat_Hit'])).toEqual({
      idle: 'Bat_Flying',
    });
    expect(resolveClipRoles(['jump', 'walk'])).toEqual({ hop: 'jump' });
    expect(resolveClipRoles([])).toEqual({});
  });
});
