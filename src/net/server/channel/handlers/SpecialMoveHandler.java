// Credits: NagasakiGG
package net.server.channel.handlers;

import client.GameRuntimeStore;
import client.MapleCharacter;
import client.MapleClient;
import client.Skill;
import client.SkillFactory;
import client.autoban.AutobanFactory;
import client.autoban.AutobanManager;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.MapleStatEffect;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.StatPackets;

/**
 * SPECIAL_MOVE (MoopleDEV SpecialMoveHandler): a skill cast. Order: read the whole request, resolve skill and
 * level from the catalog (the learned level, never only the packet's), check the mechanic, the costs the
 * server can pay and the cooldown, and only then pay (MapleStatEffect.payCost) and apply. Every refusal
 * changes nothing and is answered, like every cast, with the exclusive HP/MP update that releases the
 * client's request latch.
 * <p>
 * A GM book skill of a character without the GM flag is GM_SKILL: refused and reported after the session lock.
 */
public final class SpecialMoveHandler extends AbstractMaplePacketHandler {

    private static final Logger LOG = Logger.getLogger(SpecialMoveHandler.class.getName());
    /** Context lengths already reported once per skill (only the 13-byte context is captured). */
    private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

    /**
     * The fixed request prefix of the structured sender 29B4D67 (serializer 7C6150, reader 7C6200): 5 u32, u8,
     * 3 u32, 2 s16, u8 = 38 bytes. The first two u32 are skill ID and level and the two s16 the caster
     * position in both captures (Blunt Weapon Booster 1201003/20 at 96,215; GM's Haste 8001000/1 at 930,395).
     * The context serializer 8C6D40 follows; both captures carry the same 13 bytes, its other variants are not
     * captured. The server reads only the proven fields and keeps the rest uninterpreted.
     */
    public static final class SkillUse {
        public static final int PREFIX = 38, CAPTURED_CONTEXT = 13;
        public final int skillId, level, x, y, contextLength;

        SkillUse(int skillId, int level, int x, int y, int contextLength) {
            this.skillId = skillId;
            this.level = level;
            this.x = x;
            this.y = y;
            this.contextLength = contextLength;
        }
    }

    /** Reads the request prefix; IOException when it is shorter than 38 bytes or the level is not 1..255. */
    public static SkillUse parseSkillUse(SeekableLittleEndianAccessor slea) throws IOException {
        if (slea.available() < SkillUse.PREFIX) throw new IOException("Truncated SPECIAL_MOVE request");
        int skillId = slea.readInt();
        long level = Integer.toUnsignedLong(slea.readInt());
        if (skillId <= 0 || level < 1 || level > 255) throw new IOException("Invalid SPECIAL_MOVE skill or level");
        // 3 u32, u8, 3 u32: not interpreted.
        slea.skip(25);
        int x = slea.readShort(), y = slea.readShort();
        readBoolean(slea);
        return new SkillUse(skillId, (int) level, x, y, (int) slea.available());
    }

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            AutobanManager.Evidence evidence = null;
            synchronized (s) {
                SkillUse use = parseSkillUse(slea);
                MapleCharacter chr = s.getPlayer();
                if (AutobanFactory.isForbiddenGmSkill(chr, use.skillId) && AutobanFactory.GM_SKILL.isEnabled()) {
                    boolean reject = AutobanFactory.GM_SKILL.rejects(chr);
                    evidence = AutobanManager.Evidence.of(AutobanFactory.GM_SKILL, chr, "skill=" + use.skillId + " level=" + use.level,
                            "gm=false packet=SPECIAL_MOVE", "book=" + AutobanFactory.GM_SKILL_BOOK + " requires gm", reject);
                    if (reject) refuse(s, use, "GM skill");
                }
                if (evidence == null || evidence.action.equals("allowed")) {
                    useSkill(s, chr, use);
                }
            }
            if (evidence != null) {
                // Outside the session lock: a ban writes the account and ends the connection.
                AutobanFactory.GM_SKILL.autoban(s.getPlayer(), evidence);
            }
            return true;
        });
    }

    private static void useSkill(ClassicGameSession s, MapleCharacter chr, SkillUse use) throws Exception {
        if (use.contextLength != SkillUse.CAPTURED_CONTEXT && REPORTED.add(use.skillId + "/" + use.contextLength)) {
            LOG.info("SPECIAL_MOVE context of " + use.contextLength + " bytes for skill " + use.skillId + " (only "
                    + SkillUse.CAPTURED_CONTEXT + " captured); prefix read, context not interpreted");
        }
        if (s.isInCashShop()) {
            refuse(s, use, "cash shop");
            return;
        }
        Skill skill = SkillFactory.getSkill(use.skillId);
        if (skill == null) {
            refuse(s, use, "not in the skill catalog");
            return;
        }
        int level = chr.getUsableSkillLevel(skill, use.level);
        MapleStatEffect effect = level == 0 ? null : skill.getEffect(level);
        String refusal = effect == null ? "level not learned"
                : !effect.isResolved() ? "unresolved WZ values " + effect.getUnresolved()
                : skill.getMechanic() != Skill.Mechanic.BUFF && skill.getMechanic() != Skill.Mechanic.MOVEMENT
                        && skill.getMechanic() != Skill.Mechanic.HEAL ? "mechanic " + skill.getMechanic() + " not supported as a cast"
                : skill.getMechanic() == Skill.Mechanic.BUFF && !effect.isBuff() ? "level has no timed stats"
                : chr.skillIsCooling(skill.getId()) && !chr.getRecord().runtime.noCooldown ? "cooling down"
                : null;
        if (refusal != null) {
            refuse(s, use, refusal);
            return;
        }
        boolean paid = skill.getMechanic() == Skill.Mechanic.HEAL && chr.takeHealPayment();
        MapleStatEffect.Cost cost = paid ? MapleStatEffect.Cost.PAID : effect.payCost(chr, true);
        if (cost != MapleStatEffect.Cost.PAID) {
            refuse(s, use, cost == MapleStatEffect.Cost.CANNOT_PAY ? "not enough HP/MP" : "level not learned");
            return;
        }
        chr.addCooldown(skill.getId(), effect.getCooldown());
        chr.recordExpActivity();
        if (skill.getMechanic() == Skill.Mechanic.BUFF) {
            effect.applyBuff(chr);
        } else if (skill.getMechanic() == Skill.Mechanic.HEAL) {
            effect.applyHeal(chr);
            // The attack of the same cast paid, so nothing has released the client's request latch yet.
            if (paid) s.getSend().packet(StatPackets.recovery(GameRuntimeStore.read(chr.getId()), true), "local_skill_heal");
        }
        // MOVEMENT: the client moves the caster itself; the new position arrives with MOVE_PLAYER.
    }

    private static void refuse(ClassicGameSession s, SkillUse use, String reason) throws Exception {
        LOG.info("SPECIAL_MOVE refused: skill=" + use.skillId + " level=" + use.level + " (" + reason + ")");
        s.getSend().packet(StatPackets.recovery(GameRuntimeStore.read(s.currentCharacter().id), true), "local_skill_rejected");
    }
}
