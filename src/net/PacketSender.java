// Credits: NagasakiGG
package net;

import java.io.IOException;

/**
 * Transport-independent output used by login, channel and script services.
 */
@FunctionalInterface
public interface PacketSender {

    void packet(byte[] body, String reason) throws IOException;
}
