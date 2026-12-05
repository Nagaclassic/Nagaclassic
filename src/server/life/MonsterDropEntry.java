// Credits: NagasakiGG
package server.life;

import java.time.LocalDate;

/**
 * One drop_data row, as in MoopleDEV: chance out of 1,000,000; questid 0 for an ordinary drop; itemId 0
 * drops minimum..maximum mesos. validFrom and validUntil are the first and the last day it drops; null is no limit.
 */
public final class MonsterDropEntry {

    public final int itemId, chance, minimum, maximum, questId;
    public final LocalDate validFrom, validUntil;

    public MonsterDropEntry(int itemId, int chance, int minimum, int maximum, int questId) {
        this(itemId, chance, minimum, maximum, questId, null, null);
    }

    public MonsterDropEntry(int itemId, int chance, int minimum, int maximum, int questId, LocalDate validFrom, LocalDate validUntil) {
        this.itemId = itemId;
        this.chance = chance;
        this.minimum = minimum;
        this.maximum = maximum;
        this.questId = questId;
        this.validFrom = validFrom;
        this.validUntil = validUntil;
    }

    public boolean isValid(LocalDate day) {
        return (validFrom == null || !day.isBefore(validFrom)) && (validUntil == null || !day.isAfter(validUntil));
    }
}
