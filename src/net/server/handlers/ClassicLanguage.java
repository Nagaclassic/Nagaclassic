// Credits: NagasakiGG
package net.server.handlers;

import java.io.IOException;
import java.nio.ByteBuffer;
import net.PacketSender;
import net.SendOpcode;
import tools.data.input.PacketReader;
import tools.data.output.PacketWriter;

/** Acknowledges changes to the language preference saved by the client. */
public final class ClassicLanguage {
    private ClassicLanguage() {
    }

    public static boolean handle(byte[] packet, PacketSender send) throws IOException {
        ByteBuffer body = PacketReader.body(packet);
        PacketReader.requireRemaining(body, 12);
        long request = PacketReader.u32(body);
        long language = PacketReader.u32(body);
        long followUp = PacketReader.u32(body);
        // The Classic client loads language IDs 0 (EN), 1 (ES) and 2 (KO).
        boolean supported = language <= 2 && followUp <= 1;
        send.packet(new PacketWriter().opcode(SendOpcode.CHANGE_LANGUAGE_RESULT)
                .u32(request).u32(language).u32(supported ? 1 : 0).bytes(), "local_language_result");
        return true;
    }
}
