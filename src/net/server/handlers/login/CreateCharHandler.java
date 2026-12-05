// Credits: NagasakiGG
package net.server.handlers.login;

import client.CharacterStore;
import client.MapleClient;
import java.io.IOException;
import java.util.Arrays;
import net.AbstractMaplePacketHandler;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.LoginPackets;

/**
 * CREATE_CHAR: creates a character with the name checked before.
 */
public final class CreateCharHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            byte[] plain = packet(slea);
            if (c.getChannel() < 0 || !c.isCreationOpen()) {
                throw new IOException("Unexpected character creation state");
            }
            try {
                ClassicCharacters.Creation request = ClassicCharacters.parseCreation(plain);
                if (!request.name.equals(c.getCheckedName())) {
                    throw new IOException("Character name was not checked in this session");
                }
                try {
                    CharacterStore.Stored created = CharacterStore.create(c.getAccID(), c.getWorld(), request.name, request.gender, request.skin, request.face, request.hair, request.equipment, request.strength, request.dexterity, request.intelligence, request.luck);
                    c.setCreationOpen(false);
                    c.setCheckedName("");
                    // Reload the selection after creation. The client can discard the
                    // single-character result when its local context differs from the request.
                    c.sendCharList(c.getWorld(), c.getChannel(), "local_created_character_list");
                    c.record("created_character_id=" + created.id + " selected_channel=" + c.getChannel());
                } catch (CharacterStore.StoreException failure) {
                    if (failure.reason == CharacterStore.Failure.NAME_TAKEN) {
                        c.setCheckedName("");
                        c.announce(LoginPackets.nameResult(request.name, true), "local_character_name_taken");
                    } else if (failure.reason == CharacterStore.Failure.NO_SLOTS) {
                        c.announce(LoginPackets.creationFailure(9), "local_character_slots_full");
                    } else {
                        throw new IOException("Account no longer enabled for character creation");
                    }
                }
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
            return true;
        });
    }
}
