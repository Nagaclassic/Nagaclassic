// Credits: NagasakiGG
package client.status;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/** One application of statuses to a monster (MoopleDEV MonsterStatusEffect): values, skill, caster and end. */
public final class MonsterStatusEffect {

    public final Map<MonsterStatus, Integer> stati;
    public final int skillId;
    public final long characterId, endsAt;

    public MonsterStatusEffect(Map<MonsterStatus, Integer> stati, int skillId, long characterId, long endsAt) {
        this.stati = Collections.unmodifiableMap(stati.isEmpty() ? new EnumMap<>(MonsterStatus.class) : new EnumMap<>(stati));
        this.skillId = skillId;
        this.characterId = characterId;
        this.endsAt = endsAt;
    }
}
