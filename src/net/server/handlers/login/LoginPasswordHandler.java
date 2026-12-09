// Credits: NagasakiGG
package net.server.handlers.login;

import client.AccountStore;
import client.GameMasters;
import client.MapleClient;
import java.io.IOException;
import java.util.Arrays;
import net.AbstractMaplePacketHandler;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.LoginPackets;

/**
 * LOGIN_PASSWORD: authenticates the account and sends the world list. A banned or temp-blocked account with the right
 * password gets the ban dialog (LoginPackets.getPermBan / getTempBan) and stays logged out.
 */
public final class LoginPasswordHandler extends AbstractMaplePacketHandler {

    @Override
    public boolean validateState(MapleClient c) {
        return !c.isLoggedIn();
    }

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            byte[] plain = packet(slea);
            if (!c.isStartupComplete()) {
                throw new IOException("Unexpected login state");
            }
            try (ClassicLogin.Request request = ClassicLogin.parse(plain)) {
                // Asymmetric real capture confirms password first, username second.
                char[] password = request.first.toCharArray();
                AccountStore.LoginResult result;
                try {
                    result = AccountStore.authenticate(request.second, password);
                } finally {
                    Arrays.fill(password, '\0');
                }
                if (result.ban != null) {
                    // Banned or temp-blocked, right password: the native ban dialog; not logged in, no world list, no migration.
                    // The connection stays open so that the client can show the dialog.
                    byte[] banPacket = result.ban.permanent
                            ? LoginPackets.getPermBan(result.ban.reasonCode, result.ban.publicMessage)
                            : LoginPackets.getTempBan(result.ban.untilMillis, result.ban.reasonCode, result.ban.publicMessage);
                    c.announce(banPacket, "local_login_banned");
                    return true;
                }
                c.announce(LoginPackets.result(result.status, result.id, result.name, result.status == 0 && GameMasters.enabled(result.id)), "local_login_result_" + result.status);
                if (result.status == 0) {
                    c.setLoggedIn(true);
                    c.setAccID(result.id);
                    c.setAccountName(result.name);
                    LoginPackets.sendWorldList(c);
                }
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
            return true;
        });
    }
}
