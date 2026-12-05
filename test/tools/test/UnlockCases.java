// Credits: NagasakiGG
package tools.test;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Refused item requests must release the client's exclusive-request flag (empty INVENTORY_CHANGED,
 * 2E11B4C): the profession kit request 0x02F2 as captured, and malformed USE_ITEM requests.
 */
final class UnlockCases {

    private UnlockCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        // Layout as captured 2026-11-22 (f2 02 | 0d 00 00 00 slot 13 | 59 8c 1e 00 Tailoring Kit), here with a
        // non-kit item (2000000), which is refused and still unlocks the client.
        c.put("unlock.craftingKit", () -> run(net.RecvOpcode.USE_CRAFTING_KIT, "0d00000080841e00"));
        c.put("unlock.useItemMalformed", () -> run(net.RecvOpcode.USE_ITEM, "eea5ad1e0a0058de1e0002000000"));
    }

    private static byte[] run(net.RecvOpcode opcode, String bodyHex) throws Exception {
        StringBuilder out = new StringBuilder();
        client.MapleClient client = new client.MapleClient((body, reason) -> out.append(reason).append(' ').append(tools.PacketIO.hex(body)).append('\n'),
                message -> { }, 0, 0, 0);
        client.MapleCharacter player = new client.MapleCharacter(client, (client.CharacterStore.Stored) PacketCases.stored(42L));
        net.server.channel.ClassicGameSession session = new net.server.channel.ClassicGameSession(player, 0, client.getSender()::packet);
        client.setGameSession(session);
        client.setLoggedIn(true);
        boolean handled = new net.MapleServerHandler(0, 0).messageReceived(client,
                new tools.data.output.PacketWriter().opcode(opcode).raw(tools.PacketIO.unhex(bodyHex)).bytes());
        out.append("handled=").append(handled).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }
}
