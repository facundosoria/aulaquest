# Mannequin torso and handheld weapons

The shared avatar is consumed by Roadmap through its engine re-export.
Develop already includes commit 6120502e6f, which synthesizes missing handslots
for the Mannequin rig and orients handheld accessories.

## Evidence

The authorized student preview was used to select the Mannequin torso and a
one-handed sword. The weapon appeared detached. The browser console reported
missing handslotr and handslotl animation targets. The original Knight torso
and gaming mouse were restored after inspection.

The deployed revision was not identified. These observations do not establish
that the current develop implementation fails. Confirm the deployed frontend
contains 6120502e6f before adding another attachment implementation.

## Regression coverage

The service tests cover synthesis on both hands and accessory orientation.
Additional cases verify slot reuse after reequip, world-space attachment while
the hand moves and rotates, and preservation of native grip transforms.

## Deployment QA

1. Confirm the frontend revision includes the existing attachment fix.
2. In the student preview, select Mannequin torso and one-handed sword.
3. Repeat with the two-handed sword and the opposite hand.
4. Exercise idle and movement animations, checking that the weapon follows the hand.
5. Return to the original equipment.
6. Record the revision and check for missing handslot animation targets.

Automated tests and this deployment QA are separate evidence. The current
deployment discrepancy remains unresolved until its version is established.
