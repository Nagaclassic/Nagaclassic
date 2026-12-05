// Credits: NagasakiGG
package server.life;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import server.quest.MapleQuest;

/**
 * Items that every monster from level 10 on drops while an event runs. The event is its quest: the period comes from
 * Quest.wz Check/0, and as every quest drop the items are only for characters who have the quest in progress. The WZ
 * data names the level ("monsters Lv. 10 and above") but no rate; 10 % per item is this server's choice.
 */
public final class EventDrops {

    private static final int MONSTER_LEVEL = 10;
    /** 10 %, out of 1,000,000 as in drop_data. */
    private static final int CHANCE = 100000;
    /** Quest, then its items. */
    private static final int[][] EVENTS = {
        { 500013, 4031147, 4031148, 4031149 }, // Thanksgiving Pumpkin Pie: Pumpkin Piece, Pie Flour, Milk Jug
        { 500016, 4031151 } // The New Journey Begins: Maple Leaf
    };

    private EventDrops() {
    }

    /** The drops of the running events for a monster of this level. */
    public static List<MonsterDropEntry> forLevel(int monsterLevel) throws IOException {
        if (monsterLevel < MONSTER_LEVEL) {
            return Collections.emptyList();
        }
        List<MonsterDropEntry> drops = new ArrayList<>();
        for (int[] event : EVENTS) {
            MapleQuest quest = MapleQuest.getInstance(event[0]);
            if (quest == null || !quest.isInPeriod()) {
                continue;
            }
            for (int i = 1; i < event.length; i++) {
                drops.add(new MonsterDropEntry(event[i], CHANCE, 1, 1, event[0]));
            }
        }
        return drops;
    }
}
