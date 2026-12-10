// Credits: NagasakiGG
package server;

import constants.ItemConstants;
import client.CharacterStore;
import client.MesoStore;
import client.SkillStore;
import client.inventory.ClassicEquipment;
import client.inventory.InventoryStore;
import client.inventory.ItemStore;
import client.inventory.MapleInventoryType;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One crafting step, as MoopleDEV's MakerProcessor: checks the profession level, takes the ingredients,
 * the meso and the optional catalyst, gives the result and the crafting EXP, all in the caller's
 * transaction. Nothing is written when a check fails.
 */
public final class Crafting {

    private Crafting() {
    }

    /** Why a craft was refused; the client shows its message for the code (CraftResult 0x039B). */
    public static final class Refused extends Exception {

        Refused(String reason) {
            super(reason);
        }
    }

    /** What a successful craft changed, for the client packets. */
    public static final class Result {

        public final List<ItemStore.Change> items;
        /** Bag slot of a crafted piece of equipment, or 0. */
        public final int equipmentSlot, equipmentItemId;
        /** The character's meso afterwards, or -1 when the recipe costs none. */
        public final long meso;
        public final int skillId, skillValue;

        Result(List<ItemStore.Change> items, int equipmentSlot, int equipmentItemId, long meso, int skillId, int skillValue) {
            this.items = Collections.unmodifiableList(items);
            this.equipmentSlot = equipmentSlot;
            this.equipmentItemId = equipmentItemId;
            this.meso = meso;
            this.skillId = skillId;
            this.skillValue = skillValue;
        }
    }

    /** The checks a craft start needs (level, ingredients, catalyst, meso), without writing anything. */
    public static void check(Connection connection, CharacterStore.Stored character, CraftingFactory.Recipe recipe, boolean additive)
            throws SQLException, Refused {
        int value = SkillStore.skillValue(connection, character.id, recipe.skillId);
        if (CraftingFactory.level(value) < Math.max(1, recipe.reqSkillLevel)) {
            throw new Refused("profession level");
        }
        for (CraftingFactory.Ingredient part : recipe.ingredients) {
            if (owned(connection, character.id, part.itemId) < part.count) {
                throw new Refused("ingredient " + part.itemId);
            }
        }
        if (additive && recipe.additiveItemId > 0 && ItemStore.count(connection, character.id, recipe.additiveItemId) < recipe.additiveCount) {
            throw new Refused("catalyst " + recipe.additiveItemId);
        }
        if (MesoStore.meso(connection, character.id) < recipe.meso) {
            throw new Refused("meso");
        }
    }

    /** Applies one craft inside the caller's transaction. */
    public static Result craft(Connection connection, CharacterStore.Stored character, CraftingFactory.Recipe recipe, boolean additive)
            throws SQLException, IOException, Refused {
        return craft(connection, character, recipe, additive, 100);
    }

    /** As {@link #craft}, with the crafting EXP in percent (a profession kit gives 110). */
    public static Result craft(Connection connection, CharacterStore.Stored character, CraftingFactory.Recipe recipe, boolean additive, int expPercent)
            throws SQLException, IOException, Refused {
        if (connection.getAutoCommit()) {
            throw new SQLException("Crafting requires an explicit transaction");
        }
        check(connection, character, recipe, additive);
        Savepoint point = connection.setSavepoint();
        try {
            Result result = apply(connection, character, recipe, additive, expPercent);
            connection.releaseSavepoint(point);
            return result;
        } catch (Refused | SQLException | IOException | RuntimeException failure) {
            connection.rollback(point);
            connection.releaseSavepoint(point);
            throw failure;
        }
    }

    private static Result apply(Connection connection, CharacterStore.Stored character, CraftingFactory.Recipe recipe, boolean additive, int expPercent)
            throws SQLException, IOException, Refused {
        List<ItemStore.Change> changes = new ArrayList<>();
        for (CraftingFactory.Ingredient part : recipe.ingredients) {
            if (ItemConstants.isEquip(part.itemId)) {
                for (int i = 0; i < part.count; i++) {
                    changes.add(removeEquipment(connection, character.id, part.itemId));
                }
            } else {
                List<ItemStore.Change> taken = ItemStore.remove(connection, character.id, part.itemId, part.count);
                if (taken == null) {
                    throw new Refused("ingredient " + part.itemId);
                }
                changes.addAll(taken);
            }
        }
        if (additive && recipe.additiveItemId > 0 && recipe.additiveCount > 0) {
            List<ItemStore.Change> taken = ItemStore.remove(connection, character.id, recipe.additiveItemId, recipe.additiveCount);
            if (taken == null) {
                throw new Refused("catalyst " + recipe.additiveItemId);
            }
            changes.addAll(taken);
        }
        long meso = -1;
        if (recipe.meso > 0) {
            meso = MesoStore.gainMeso(connection, character.id, -recipe.meso);
            if (meso < 0) {
                throw new Refused("meso");
            }
        }
        int equipmentSlot = 0, equipmentItemId = 0;
        if (ItemConstants.isEquip(recipe.resultItemId)) {
            int slot = ClassicEquipment.slotFor(recipe.resultItemId);
            ClassicEquipment.encode(slot, recipe.resultItemId);
            equipmentSlot = InventoryStore.firstFreeBag(InventoryStore.equipment(connection, character.id, true));
            if (equipmentSlot == 0) {
                throw new Refused("equipment bag full");
            }
            InventoryStore.insertEquipment(connection, character.accountId, character.id, equipmentSlot, recipe.resultItemId, slot);
            equipmentItemId = recipe.resultItemId;
        } else {
            try {
                changes.addAll(ItemStore.add(connection, character.accountId, character.id, recipe.resultItemId, recipe.resultCount, MapleInventoryManipulator.RULES));
            } catch (ItemStore.FullInventoryException full) {
                throw new Refused("inventory full");
            }
        }
        int before = SkillStore.skillValue(connection, character.id, recipe.skillId);
        int after = CraftingFactory.addExp(before, recipe.exp * expPercent / 100, character.runtime.level);
        if (after != before) {
            SkillStore.setSkillValue(connection, character.id, recipe.skillId, after);
        }
        return new Result(changes, equipmentSlot, equipmentItemId, meso, recipe.skillId, after);
    }

    /** Stackable count, or the number of bag (not worn) pieces of an equipment item. */
    private static int owned(Connection connection, long characterId, int itemId) throws SQLException {
        if (!ItemConstants.isEquip(itemId)) {
            return ItemStore.count(connection, characterId, itemId);
        }
        int count = 0;
        for (InventoryStore.Equipment equipment : InventoryStore.equipment(connection, characterId, false)) {
            if (equipment.itemId == itemId && equipment.position() > 0) {
                count++;
            }
        }
        return count;
    }

    private static ItemStore.Change removeEquipment(Connection connection, long characterId, int itemId) throws SQLException, Refused {
        for (InventoryStore.Equipment equipment : InventoryStore.equipment(connection, characterId, true)) {
            if (equipment.itemId == itemId && equipment.position() > 0) {
                InventoryStore.deleteEquipment(connection, characterId, equipment.id);
                return ItemStore.Change.removed(MapleInventoryType.EQUIP, equipment.position(), itemId);
            }
        }
        throw new Refused("ingredient " + itemId);
    }
}
