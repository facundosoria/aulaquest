package ar.edu.utn.frc.tup.p4.models.chests;

import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;

/**
 * Result of a chest draw (US #12004, Task #12017; DEC-032). With the chest,
 * it holds everything the order stores: the drawn prize carries its id,
 * value and copied configuration.
 *
 * @param prize drawn prize, never modified by the draw
 * @param rarity drawn rarity, equal to the rarity of the prize
 */
public record ChestDrawResult(ChestRewardEntity prize, ChestRarity rarity) {
}
