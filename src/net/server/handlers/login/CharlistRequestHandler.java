// Credits: NagasakiGG
package net.server.handlers.login;

import client.AccountStore;
import client.GameMasters;
import client.MapleClient;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import net.AbstractMaplePacketHandler;
import net.server.LoginTransition;
import tools.PacketIO;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.LoginPackets;

/**
 * CHARLIST_REQUEST (Classic channel selection): sends the characters of the selected world/channel.
 * After logout the client sends it without a password login (type 1, captured 2026-11-23): the string
 * RETURN_TO_LOGIN carried follows at offset 10; it must match the login transition of this address, which
 * names the account and the world and channel the character left.
 */
public final class CharlistRequestHandler extends AbstractMaplePacketHandler {

    private static final int TOKEN_OFFSET = 10, MAX_TOKEN = 64;

    @Override
    public boolean validateState(MapleClient c) {
        return c.isLoggedIn() || c.isTransitionPending();
    }

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            byte[] plain = packet(slea);
            try {
                if (!c.isLoggedIn()) {
                    returnFromChannel(c, plain);
                    return true;
                }
                if (!c.isWorldChecked()) {
                    throw new IOException("Unexpected channel selection state");
                }
                ClassicLogin.Selection selected = ClassicLogin.parseSelection(plain);
                // The world is the one the world check (SERVERSTATUS_REQUEST) accepted.
                int world = c.getWorld();
                c.record("selected_world=" + world + " selected_channel=" + selected.channel + " display_channel=" + (selected.channel + 1));
                c.sendCharList(world, selected.channel, "local_selected_channel_characters");
                c.setChannel(selected.channel);
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
            return true;
        });
    }

    private static void returnFromChannel(MapleClient c, byte[] plain) throws Exception {
        c.setTransitionPending(false);
        if (plain.length < TOKEN_OFFSET + 2) {
            throw new IOException("Truncated return-to-login selection");
        }
        int length = PacketIO.u16(plain, TOKEN_OFFSET);
        if (length < 1 || length > MAX_TOKEN || plain.length < TOKEN_OFFSET + 2 + length) {
            throw new IOException("Return-to-login selection without token");
        }
        String token = new String(plain, TOKEN_OFFSET + 2, length, StandardCharsets.US_ASCII);
        LoginTransition.Binding binding;
        try {
            binding = LoginTransition.consume(c.getRemoteAddress(), token);
        } catch (LoginTransition.Rejected rejected) {
            throw new IOException("Login transition rejected: " + rejected.reason.name());
        }
        String name = AccountStore.activeName(binding.accountId);
        if (name == null || binding.world >= constants.ServerConstants.WORLD_CLIENT_IDS.length || binding.channel >= ClassicLogin.channelCount()) {
            throw new IOException("Login transition for an unusable account, world or channel");
        }
        c.setLoggedIn(true);
        c.setAccID(binding.accountId);
        c.setAccountName(name);
        c.setWorld(binding.world);
        c.setWorldChecked(true);
        c.record("login_transition_consumed account_id=" + binding.accountId + " selected_world=" + binding.world + " selected_channel=" + binding.channel);
        // Without LOGIN_STATUS the client has no account ID (PLAYER_LOGGEDIN then carried 0, captured
        // 2026-11-24). WORLD_ACCOUNT sets it (18.11 handler 1B3CE30 stores it via 2CCE920, the setter
        // LOGIN_STATUS uses) and is the account packet that checks the return-to-login string (2D07E60).
        c.announce(LoginPackets.worldAccount(binding.accountId, name, GameMasters.enabled(binding.accountId)), "local_account_refresh");
        c.sendCharList(binding.world, binding.channel, "local_selected_channel_characters");
        c.setChannel(binding.channel);
    }
}
