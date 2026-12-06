import type { MachineSkin } from '../arcade-mechanics/machine-skin';

/** Where the art of the arcade mode lives, one folder per scene (see its CREDITS.md). */
export const ART = 'assets/theoretical-challenges/arcade';

/** One animated sheet: square frames side by side, played in a loop. */
export interface SpriteSheet {
  image: string;
  frames: number;
  /** Optional duration of each frame in seconds. */
  frameSeconds?: number;
}

/** One parallax layer: the ground moves with the world, what is behind it slower. */
export interface BackgroundLayer {
  image: string;
  depth: number;
}

/** One character that asks a question: how it stands and how it looks in the dialog. */
export interface SceneCharacter {
  idle: SpriteSheet;
  portrait: string;
  /** Whether this sheet faces right instead of toward the player. */
  facesRight?: boolean;
  /** Visual size correction for art with different transparent margins. */
  scale?: number;
}

/**
 * Everything a walkway needs to draw one scene. Sizes are in `cqh`, a share of
 * the scene height, so the art scales with the screen.
 */
export interface SceneArt {
  /** The world the scene belongs to: its name is `arcadeAssets.scene.<key>` in the dictionaries. */
  key: string;
  /**
   * The case of the typewriter and the calculator in this world (`MachineSkin`); without
   * one they are the classic ones. The calculator's case is `calculatorCasing(machineSkin)`.
   */
  machineSkin?: MachineSkin;
  /** Fill behind the layers, for the edges the art does not cover. */
  backdrop: string;
  layers: readonly BackgroundLayer[];
  /** Characters take turns: question 5 of a scene with 4 is drawn as the first one. */
  characters: readonly SceneCharacter[];
  /** Optional character reserved for the last question. */
  finalCharacter?: SceneCharacter;
  /** Whether the character sheets look right, so they are flipped to face the player. */
  charactersFaceRight: boolean;
  player: { idle: SpriteSheet; walk: SpriteSheet };
  /** Height of one frame on screen. */
  spriteSize: number;
  /**
   * Height of a pet's 48 px frame on screen. Pets are 16 px art doubled, so a
   * pet pixel is 2 frame pixels: this size makes one pet pixel exactly as big
   * as a whole number of background pixels, so the pet shares the scene's
   * pixel grid and stands about three quarters as tall as its characters.
   */
  petSize: number;
  /** Height of the floor the actors stand on. */
  floor: number;
  /** The door picture; without one the walkway draws a wooden door. */
  door: string | null;
  /** The sign that falls when the quiz is over, in the scene's style. */
  sign: SceneSign;
  /** Visible height of the matching pedestal artwork, in prop pixels. */
  matchingBaseHeight?: number;
  /** The art of the mechanics, when the scene has its own; without it they are drawn in CSS. */
  props?: SceneProps;
  /** The heights of the walkway; without it the walkway is flat. */
  terrain?: SceneTerrain;
  /** What stands at the end instead of the door (the pirate ship): the player submits there. */
  finale?: SceneFinale;
}

/**
 * The sign of the end of the quiz: a pixel board in the colors of its scene, with a
 * dark outline on the texts. Every pair keeps a contrast of at least 3:1, the one for big text.
 */
export interface SceneSign {
  /** Fill of the board. */
  board: string;
  /** Its border and the outline of the texts. */
  edge: string;
  /** Color of the score and the grade. */
  ink: string;
  /**
   * Outline of the score and the grade over the sign art, when the border color does
   * not contrast with `ink` (a neon border, or dark ink on a light board).
   */
  outline?: string;
  /** Color of the title and of the button. */
  accent: string;
  /** Text of the button, over the accent. */
  accentInk: string;
  /** The scene's own art, drawn with 9-slice instead of the colored board. */
  art?: SignArt;
}

/** A board and a title ribbon of pixel art, stretched from their edges (`border-image`). */
export interface SignArt {
  board: string;
  /** Optional reading panel, distinct from the results board. */
  question?: string;
  /** A dedicated question header when results retain a different banner. */
  questionRibbon?: string;
  /** Results can use their own ceremonial frame without changing the delivery panel. */
  resultsBoard?: string;
  resultsRibbon?: string;
  /** How many pixels of each side of `board` are its frame. */
  boardSlice: number;
  ribbon: string;
  /** How many pixels of each end of `ribbon` are its tails. */
  ribbonSlice: number;
  /** The ink of a title written on the ribbon, readable on its colors. */
  ribbonInk: string;
  /** The outline of that title, the opposite of the ink, for the ribbon's mixed colors. */
  ribbonOutline: string;
}

/** The art of the mechanics, when the scene has its own; without it they are drawn in CSS. */
export interface SceneProps {
  /** One background pixel, in cqh, to size every prop by its pixels. */
  pixel: number;
  chestClosed: string;
  chestOpen: string;
  plank: string;
  bottle: string;
  anchor: string;
  box: string;
  barrel: string;
}

/** Heights of the walkway: each question stands on a platform of `pattern[i % length]` levels. */
export interface SceneTerrain {
  pattern: readonly number[];
  /** Height of one level, in cqh. */
  levelStep: number;
  /** The tiles of a platform: its grass top and its fill, then its corners and its side walls. */
  platformTop: string;
  platformFill: string;
  platformTopLeft: string;
  platformTopRight: string;
  platformLeft: string;
  platformRight: string;
  /** The ladder tile, repeated upwards. */
  ladder: string;
  /** Width of the ladder tile, in background pixels. */
  ladderWidth: number;
  /** What fills the drops: the bridge's pit and the water under a floating finale. */
  pit?: ScenePit;
}

/**
 * What stands at the end of the walkway instead of the door, like the pirate ship: a
 * square picture the player walks onto, and submits at its `helmAt`. A finale with
 * `deckLevel` 0 stands on the ground, like a big door; one with `water` floats on the
 * scene's pit art, with a pier from the last ground to its deck.
 */
export interface SceneFinale {
  image: string;
  /** The same picture lit, shown once the quiz is handed in (a mailbox whose slot glows). */
  imageLit?: string;
  /** Width and height of `image` on screen, in cqh (it is square). */
  size: number;
  /** How far the image goes below the floor line, in cqh (a hull sits in the water). */
  sink: number;
  /** Height of the deck over the floor, in levels (it can be a fraction; 0 is the ground). */
  deckLevel: number;
  /** Where the deck starts and where the player submits, as a share of the image width. */
  deckFrom: number;
  helmAt: number;
  /** Whether it floats on the pit art (`SceneTerrain.pit`), from the last ground on. */
  water?: boolean;
  /** Drawn where the player submits (the ship's helm), and shown in the exit dialog. */
  helm?: string;
  /** The envelope the player posts into the finale's slot, instead of walking through it. */
  envelope?: SceneEnvelope;
  /** One seal per question over the finale, lit when answered; dots without it. */
  seal?: string;
}

/**
 * The envelope of a delivery to a mailbox: it leaves the player, arcs into the slot and is gone,
 * and then the finale lights up (`SceneFinale.imageLit`).
 */
export interface SceneEnvelope {
  image: string;
  /** Width of the picture on screen, in cqh. */
  width: number;
  /** Where the slot is, as a share of the finale picture: from its left and from its bottom. */
  slotX: number;
  slotY: number;
}

/**
 * What fills a drop of the scene: the bottom of the bridge's pit and the water under a
 * floating finale. Without it a pit is a dark gradient in the scene's backdrop.
 */
export interface ScenePit {
  /** The animated surface: 4 frames of 96 x 32 background pixels, stacked, played in place. */
  surface: string;
  /** Glints over the surface: 4 frames of 300 x 16 background pixels, stacked. */
  sparkle?: string;
  /** The gradient under the surface, from top to bottom. */
  top: string;
  bottom: string;
  /** What shows in a pit above the surface, between the walkway and the bottom. */
  above: string;
}
