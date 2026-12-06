# Podium animation assets

These are animation-only clips adapted from the user's local Mixamo FBX files
for the existing Rig_Medium avatars. Original characters and meshes are not shipped.
Each `.source.json` records the source filename, SHA-256 fingerprint and mapped bones.

The **Emotes** catalog is shared by My character and the ranking. It includes
dances, actions and poses:

| Catalog id          | Animation                      |
| ------------------- | ------------------------------ |
| `samba`             | `winner-samba.json`            |
| `thriller`          | `silver-thriller.json`         |
| `breakdance`        | `winner-breakdance.json`       |
| `thriller-3`        | `emote-thriller-3.json`        |
| `thriller-4`        | `emote-thriller-4.json`        |
| `salsa`             | `emote-salsa.json`             |
| `swing`             | `emote-swing.json`             |
| `headspin`          | `emote-headspin.json`          |
| `breakdance-ending` | `emote-breakdance-ending.json` |
| `chapa-giratoria`   | `emote-chapa-giratoria.json`   |
| `taunt`             | `emote-taunt.json`             |
| `pain-gesture`      | `emote-pain-gesture.json`      |
| `guitar`            | `emote-guitar.json`            |
| `strut`             | `emote-strut.json`             |
| `fishing`           | `emote-fishing.json`           |
| `shooting`          | `emote-shooting.json`          |
| `goalkeeper-kick`   | `emote-goalkeeper-kick.json`   |
| `soccer-header`     | `emote-soccer-header.json`     |
| `hit-backwards`     | `emote-hit-backwards.json`     |
| `flip-kick`         | `emote-flip-kick.json`         |

The equipped `danceId` is saved with the student's global modular avatar. The ranking
receives only the public `celebration_dance` id for other podium holders, without their
private avatar configuration or identity. The client uses `thriller` when the equipped
emote is missing or retired.
The personal menu changes only the own avatar; Celebrate plays each holder's equipped
clip. The existing tier-specific poses remain:

| Step   | Legacy clip fallback     | Initial and final pose |
| ------ | ------------------------ | ---------------------- |
| Gold   | `winner-samba.json`      | —                      |
| Silver | `silver-thriller.json`   | —                      |
| Bronze | `winner-breakdance.json` | —                      |

The shared Celebrate button starts/stops the loaded characters. Each dance runs once
and blends back to its own pose. Static poses hold still; animated idle clips loop.
Reduced motion skips dancing and holds a settled pose. No dance starts automatically.

## Regeneration

From the frontend root, run the converter with the source FBX and output stem:

    node src/assets/ranking/animations/retarget-breakdance.mjs "C:\Users\LAPTOP\Downloads\Samba Dancing.fbx" winner-samba
    node src/assets/ranking/animations/retarget-breakdance.mjs "C:\Users\LAPTOP\Downloads\Thriller Part 2.fbx" silver-thriller

The converter uses the Knight Rig_Medium bind hierarchy, maps Mixamo world-space
rotation deltas into the target bind pose, samples at 30 fps, removes horizontal
hip travel and grounds the actual deformed body surface. Source contact points retain
airtime during jumps, while the complete target skin prevents the larger head, hands
or body sinking during spins and falls. Accessories such as cape and helmet do not
define the body contact plane. `contactVersion: 2` records this conversion.
The JSON contains only
bone keyframes. Clips are loaded on demand and cached; failed loads can be retried.

The loader holds single-frame poses for three seconds so their blend-in and preview
are visible. Emotes run once, finish their full movement before the return blend,
and can be stopped or replaced at any time. Walking is
performed in place to keep the avatar on the podium. Action clips contain body
motion only, without a guitar, fishing rod, ball or other extra prop. The existing
`danceId`/`dance_id` and `celebration_dance` names remain for saved-data compatibility.

`emote-belgrano-pirata.json` is authored, not retargeted: `create-belgrano-pirata.mjs`
keys the gesture of the supporters, one hand covering one eye, with two-bone IK for feet
and hands. Regenerate with:

    node src/assets/ranking/animations/create-belgrano-pirata.mjs

Run asset validation from the frontend root:

    npx vitest run scripts/tests/avatar-emote-assets.spec.mjs --environment node --maxWorkers=1
    npx vitest run scripts/tests/avatar-emote-contact.spec.mjs --environment node --maxWorkers=1

The contact regression checks the full skinned surface at times between baked frames
for every clip, plus airborne kicks and supported headspins. The runtime loaders use
an animation revision in asset URLs so old cached clips cannot mask a corrected bake.
All contact calculations run offline; they add no skinning/contact work per browser frame.

Validate contacts and clothing visually on customized avatars before publishing;
head and clothing proportions vary. Pose filenames do not select or infer gender.
