// Credits: NagasakiGG
package net;

/**
 * Carries a checked exception out of MaplePacketHandler.handlePacket, whose MoopleDEV signature
 * declares none. MapleServerHandler unwraps it, so callers see the original exception.
 */
public final class MaplePacketException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public MaplePacketException(Exception cause) {
        super(cause);
    }

    public Exception getOriginal() {
        return (Exception) getCause();
    }
}
