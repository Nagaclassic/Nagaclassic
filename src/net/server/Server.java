/*
This file is part of the OdinMS Maple Story Server
Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
Matthias Butz <matze@odinms.de>
Jan Christian Meyer <vimes@odinms.de>

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as
published by the Free Software Foundation version 3 as published by
the Free Software Foundation. You may not use, modify or distribute
this program under any other version of the GNU Affero General Public
License.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License
along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
package net.server;

import client.AccountStore;
import client.GameMasters;
import constants.ServerConstants;
import constants.DebuggOptions;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import net.RecvOpcode;
import net.SendOpcode;
import net.codec.ClassicMode1Codec;
import net.codec.ClassicSimpleCodec;
import net.server.channel.ClassicGameSession;
import net.server.channel.ClassicMigration;
import client.MapleClient;
import net.MapleServerHandler;
import tools.DatabaseConnection;
import tools.PacketIO;
import tools.packets.LoginPackets;

/**
 * Local Classic server transport for login and authenticated channel sessions.
 */
public final class Server implements AutoCloseable {

    public static void main(String[] args) throws Exception {
        ServerConstants.load();
        if (args.length == 0) {
            startAll();
            return;
        }
        String mode = args[0];
        switch (mode) {
            case "db-check":
                DatabaseConnection.check();
                return;
            case "create-account":
                AccountStore.createAccount(args.length > 1 ? args[1] : null);
                return;
            case "create-gm-account":
                GameMasters.provision(args.length > 1 ? args[1] : null);
                return;
            case "login":
            case "channel":
                start(mode);
                return;
            case "server":
                if (args.length > 1 && !args[1].isEmpty()) {
                    start(args[1]);
                } else {
                    startAll();
                }
                return;
            default:
                throw new IllegalArgumentException("Modes: server [login|channel], db-check, create-account <name>, create-gm-account" + " <name>");
        }
    }

    private static void start(String role) throws Exception {
        Properties config = ServerConstants.getServerConfig(role);
        try (Server server = new Server(config)) {
            if ("local-experimental".equals(config.getProperty("classic.login.response")) || "authenticate-only".equals(config.getProperty("classic.channel.response"))) {
                // Establish JDBC before accepting interactive requests.
                try (java.sql.Connection connection = DatabaseConnection.getConnection()) {
                    if (!connection.isValid(2)) {
                        throw new IOException("Local database is unavailable");
                    }
                }
            }
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                       try {
                           server.close();
                       } catch (IOException ignored) {
                       }
                   }, "server-shutdown"));
            server.run();
        }
    }

    private static void startAll() throws Exception {
        try (Server login = new Server(ServerConstants.getServerConfig("login"));
            Server channel = new Server(ServerConstants.getServerConfig("channel"))) {
            try (java.sql.Connection connection = DatabaseConnection.getConnection()) {
                if (!connection.isValid(2)) {
                    throw new IOException("Local database is unavailable");
                }
            }
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                       try {
                           login.close();
                       } catch (IOException ignored) {
                       }
                       try {
                           channel.close();
                       } catch (IOException ignored) {
                       }
                   }, "server-shutdown"));
            Thread channelThread = new Thread(() -> {
                try {
                    channel.run();
                } catch (IOException failure) {
                    failure.printStackTrace();
                } finally {
                    try {
                        login.close();
                    } catch (IOException ignored) {
                    }
                }
            }, "channel-server");
            channelThread.start();
            System.out.println("NagaClassic v" + ServerConstants.VERSION + " locale=" + ServerConstants.LOCALE + " world=" + ServerConstants.WORLD_NAMES[0] + " channels=" + ServerConstants.CHANNELS);
            login.run();
        }
    }

    public static final int LOCAL_CHARACTER_SELECT = RecvOpcode.CHAR_SELECT.getValue();
    private final Properties config;
    private final String profile, handshakeMode;
    private final int timeout, maxPacketBytes, heartbeatInterval;
    private final boolean startupResponse;
    private final boolean packetDebug, packetCapture;
    private final boolean localLoginMode;
    private final boolean loginResponse;
    private final int localSelectPort;
    private final boolean channelResponse;
    private final boolean fieldResponse;
    private final boolean logoutResponse;
    private final ServerSocket listener;
    private final ThreadPoolExecutor workers;
    private final Set<Socket> clients = Collections.newSetFromMap(new ConcurrentHashMap<Socket, Boolean>());
    private final AtomicLong counter = new AtomicLong();
    private final Path captureDirectory;

    public Server(Properties config) throws Exception {
        ServerConstants.load();
        for (RecvOpcode opcode : RecvOpcode.values()) {
            opcode.getValue();
        }
        for (SendOpcode opcode : SendOpcode.values()) {
            opcode.getValue();
        }
        this.config = config;
        profile = config.getProperty("protocol.profile", "classic-unverified");
        if (!profile.equals("classic-unverified") && !profile.equals("classic-static-experimental") && !profile.equals("classic-alternate-experimental")) {
            throw new IllegalArgumentException("Unknown protocol.profile");
        }
        handshakeMode = config.getProperty("classic.handshake.mode", "normal");
        if (!handshakeMode.equals("normal") && !handshakeMode.equals("alternate")) {
            throw new IllegalArgumentException("Unknown classic.handshake.mode");
        }
        if (profile.equals("classic-alternate-experimental") && !handshakeMode.equals("alternate")) {
            throw new IllegalArgumentException("Alternate profile requires explicit alternate handshake mode");
        }
        String response = config.getProperty("classic.startup.response", "none");
        if (!response.equals("none") && !response.equals("no-update")) {
            throw new IllegalArgumentException("Unknown classic.startup.response");
        }
        startupResponse = response.equals("no-update");
        String debug = config.getProperty("packet.debug", "false");
        if (!debug.equals("true") && !debug.equals("false")) {
            throw new IllegalArgumentException("packet.debug must be true or false");
        }
        packetDebug = Boolean.parseBoolean(debug);
        packetCapture = DebuggOptions.PACKET_CAPTURE;
        String loginMode = config.getProperty("classic.login.mode", "unchanged");
        if (!loginMode.equals("unchanged") && !loginMode.equals("local")) {
            throw new IllegalArgumentException("Unknown classic.login.mode");
        }
        localLoginMode = loginMode.equals("local");
        String auth = config.getProperty("classic.login.response", "none");
        if (!auth.equals("none") && !auth.equals("local-experimental")) {
            throw new IllegalArgumentException("Unknown classic.login.response");
        }
        loginResponse = auth.equals("local-experimental");
        if (loginResponse && !localLoginMode) {
            throw new IllegalArgumentException("Login responses require native local mode");
        }
        String channel = config.getProperty("classic.channel.response", "none");
        if (!channel.equals("none") && !channel.equals("authenticate-only")) {
            throw new IllegalArgumentException("Unknown classic.channel.response");
        }
        channelResponse = channel.equals("authenticate-only");
        String field = config.getProperty("classic.channel.field.response", "none");
        if (!field.equals("none") && !field.equals("basic-experimental")) {
            throw new IllegalArgumentException("Unknown classic.channel.field.response");
        }
        fieldResponse = field.equals("basic-experimental");
        if (fieldResponse && !channelResponse) {
            throw new IllegalArgumentException("Field response requires authenticated channel mode");
        }
        String logout = config.getProperty("classic.channel.logout.response", "none");
        if (!logout.equals("none") && !logout.equals("return-to-login-experimental")) {
            throw new IllegalArgumentException("Unknown classic.channel.logout.response");
        }
        logoutResponse = logout.equals("return-to-login-experimental");
        if (logoutResponse && !fieldResponse) {
            throw new IllegalArgumentException("Logout response requires an authenticated field session");
        }
        if (channelResponse) {
            ClassicMigration.requireLocalScope(config);
            if (!profile.equals("classic-static-experimental") || !handshakeMode.equals("normal") || startupResponse || loginResponse || localLoginMode) {
                throw new IllegalArgumentException("Channel authentication requires the observed normal hello without login" + " responses");
            }
        }
        heartbeatInterval = bounded(config, "classic.heartbeat.interval.ms", 0, 0, 60000);
        if (heartbeatInterval > 0 && heartbeatInterval < 100) {
            throw new IllegalArgumentException("Heartbeat interval must be zero or at least 100ms");
        }
        if (heartbeatInterval > 0 && !startupResponse && !channelResponse) {
            throw new IllegalArgumentException("Heartbeat requires an observed startup or channel profile");
        }
        if (localLoginMode && !startupResponse) {
            throw new IllegalArgumentException("Local login mode requires the observed startup profile");
        }
        if (startupResponse && (!profile.equals("classic-alternate-experimental") || !handshakeMode.equals("alternate") || bounded(config, "classic.version.flags", 1, 0, 65535) != 1 || bounded(config, "classic.connection.type.candidate", 1, 0, 255) != 1)) {
            throw new IllegalArgumentException("Startup response requires the observed alternate mode-1 profile");
        }
        InetAddress bind = InetAddress.getByName(config.getProperty("bind", "127.0.0.1"));
        if (!bind.isLoopbackAddress()) {
            throw new IllegalArgumentException("Classic server must bind to loopback");
        }
        localSelectPort = bounded(config, "classic.local.select.channel.port", 0, 0, 65535);
        if (localSelectPort != 0 && (!loginResponse || !"127.0.0.1".equals(bind.getHostAddress()))) {
            throw new IllegalArgumentException("Local character selection requires IPv4 loopback login");
        }
        int port = bounded(config, "port", 8484, 0, 65535);
        timeout = bounded(config, "socket.timeout.ms", 10000, 100, 600000);
        maxPacketBytes = bounded(config, "max.packet.bytes", 65536, 16, 1048576);
        int connections = bounded(config, "max.connections", 16, 1, 64);
        captureDirectory = Paths.get(config.getProperty("capture.directory", "logs/captures"));
        if (packetCapture) Files.createDirectories(captureDirectory);
        workers = new ThreadPoolExecutor(connections, connections, 30, TimeUnit.SECONDS, new SynchronousQueue<Runnable>());
        listener = new ServerSocket();
        listener.setReuseAddress(true);
        listener.bind(new InetSocketAddress(bind, port), connections);
    }

    static int bounded(Properties p, String key, int fallback, int min, int max) {
        int value = Integer.parseInt(p.getProperty(key, String.valueOf(fallback)));
        if (value < min || value > max) {
            throw new IllegalArgumentException("Out-of-range " + key);
        }
        return value;
    }

    public int port() {
        return listener.getLocalPort();
    }

    public void run() throws IOException {
        if (channelResponse) {
            // MoopleDEV loads its providers at start; the first login must not wait for the data.
            server.DataWarmup.run();
        }
        System.out.println("Server listening on " + listener.getLocalSocketAddress() + " profile=" + profile);
        while (!listener.isClosed()) {
            try {
                final Socket socket = listener.accept();
                clients.add(socket);
                try {
                    workers.execute(() -> serve(socket));
                } catch (RejectedExecutionException e) {
                    clients.remove(socket);
                    socket.close();
                }
            } catch (SocketException e) {
                if (!listener.isClosed()) {
                    throw e;
                }
            }
        }
    }

    private void serve(Socket socket) {
        String id = Instant.now().toString().replace(':', '-') + "-" + counter.incrementAndGet();
        Path meta = packetCapture ? captureDirectory.resolve(id + ".txt") : null;
        Path rawPath = packetCapture ? captureDirectory.resolve(id + ".rx.bin") : null;
        Path txPath = packetCapture ? captureDirectory.resolve(id + ".tx.bin") : null;
        Path events = packetCapture ? captureDirectory.resolve(id + ".events.log") : null;
        StringBuilder log = new StringBuilder("profile=" + profile + "\nstarted=" + Instant.now() + "\npeer=" + socket.getRemoteSocketAddress() + "\n");
        try (Socket owned = socket;
            OutputStream raw = packetCapture ? Files.newOutputStream(rawPath) : null) {
            socket.setSoTimeout(timeout);
            InputStream in = socket.getInputStream();
            if (profile.equals("classic-static-experimental") || profile.equals("classic-alternate-experimental")) {
                byte[] receiveIv = new byte[4], sendIv = new byte[4];
                SecureRandom rng = new SecureRandom();
                rng.nextBytes(receiveIv);
                rng.nextBytes(sendIv);
                byte[] hello = PacketIO.classicExperimentalHello(bounded(config, "classic.version.flags", 1, 0, 65535), Long.parseLong(config.getProperty("classic.extra", "1")), config.getProperty("classic.subversion", "0"), receiveIv, sendIv, bounded(config, "classic.locale.candidate", 1, 0, 255), bounded(config, "classic.connection.type.candidate", 1, 0, 255));
                if (handshakeMode.equals("alternate")) {
                    hello = PacketIO.classicExperimentalAlternateHello(bounded(config, "classic.version.flags", 1, 0, 65535), Long.parseLong(config.getProperty("classic.extra", "1")), config.getProperty("classic.subversion", "0"), receiveIv, sendIv, bounded(config, "classic.locale.candidate", 1, 0, 255), bounded(config, "classic.connection.type.candidate", 1, 0, 255), Long.parseLong(config.getProperty("classic.alternate.minimum.version", "100")), Long.parseLong(config.getProperty("classic.alternate.maximum.version", "100")), Long.parseLong(config.getProperty("classic.alternate.temporary.version", "100")), bounded(config, "classic.alternate.unused.flag", 0, 0, 255), bounded(config, "classic.alternate.app.setting.candidate", 0, 0, 255));
                }
                if (packetCapture) Files.write(txPath, hello);
                socket.getOutputStream().write(hello);
                socket.getOutputStream().flush();
                log.append("hello_sent=true\n");
                log.append("handshake_mode=").append(handshakeMode).append('\n');
                if (startupResponse) {
                    serveClassicStartup(socket, in, raw, txPath, receiveIv, sendIv, log, events);
                    return;
                }
                if (channelResponse) {
                    serveClassicChannel(socket, in, raw, txPath, receiveIv, sendIv, log, events);
                    return;
                }
            }
            // Maple handshakes are usually server-first; passive silence is intentional until
            // verified.
            byte[] bytes = new byte[4096];
            int n;
            while ((n = in.read(bytes)) >= 0) {
                if (raw != null) raw.write(bytes, 0, n);
            }
        } catch (SocketTimeoutException e) {
            log.append("ended=read_timeout\n");
        } catch (EOFException e) {
            log.append("ended=peer_closed_or_partial_frame\n");
        } catch (Exception e) {
            log.append("ended=").append(e.getClass().getSimpleName()).append(": ").append(e.getMessage()).append('\n');
        } finally {
            clients.remove(socket);
            log.append("finished=").append(Instant.now()).append('\n');
            if (packetCapture) {
                try {
                    log.append("received_bytes=").append(Files.size(rawPath)).append('\n');
                } catch (IOException e) {
                    log.append("received_bytes=unknown\n");
                }
                try {
                    publishMetadata(meta, log.toString());
                } catch (IOException e) {
                    System.err.println("Could not save capture metadata: " + e);
                }
            } else {
                System.out.print("session=" + id + "\n" + log);
            }
        }
    }

    /**
     * Validates observed C2S 7D and owns an optional field session.
     */
    private void serveClassicChannel(Socket socket, InputStream in, OutputStream raw, Path txPath, byte[] clientSendIv, byte[] clientReceiveIv, StringBuilder log, Path events) throws Exception {
        boolean logoutSent = false;
        String logoutToken = null;
        ScheduledExecutorService heartbeat = null;
        final ClassicTransmit outgoing = new ClassicTransmit(socket, txPath, clientReceiveIv, log, events);
        // One listener serves every channel; the bound channel is set by PLAYER_LOGGEDIN.
        final MapleClient client = new MapleClient(outgoing::send, message -> recordPacket(log, events, message), 0, -1, 0);
        client.setFieldEntryEnabled(fieldResponse);
        client.setRemoteAddress(socket.getInetAddress().getHostAddress());
        // MapleClient.disconnect (autoban): closing the socket ends the read below; finally cleans up.
        client.setDisconnector(() -> {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Already closed.
            }
            try {
                recordPacket(log, events, "channel_disconnect=server_initiated");
            } catch (IOException ignored) {
                // Capture metadata only.
            }
        });
        final MapleServerHandler handler = new MapleServerHandler(0, 0);
        try {
            while (!socket.isClosed() && !client.isDisconnected()) {
                byte[] plain = readClassicFrame(in, raw, clientSendIv, "Classic channel frame exceeds max.packet.bytes or lacks opcode");
                clientSendIv = ClassicSimpleCodec.nextIv(clientSendIv);
                int length = plain.length;
                try {
                    int opcode = PacketIO.u16(plain, 0);
                    recordPacket(log, events, String.format("classic_client_opcode=0x%04x length=%d", opcode, length));
                    if (opcode == RecvOpcode.PLAYER_LOGGEDIN.getValue()) {
                        handler.messageReceived(client, plain);
                        if (heartbeatInterval > 0) {
                            heartbeat = startHeartbeat(socket, outgoing, "classic-channel-heartbeat", "channel_heartbeat", null);
                        }
                    } else if (!client.isLoggedIn() && opcode != RecvOpcode.CHANNEL_STARTUP.getValue()) {
                        throw new IOException("Unexpected channel opcode/state");
                    } else if (client.isLoggedIn() && opcode == RecvOpcode.PONG.getValue()) {
                        handler.messageReceived(client, plain);
                    } else if (client.isLoggedIn() && opcode != RecvOpcode.CHANNEL_STARTUP.getValue()) {
                        ClassicGameSession game = client.getGameSession();
                        boolean handled = false;
                        if (game != null && logoutResponse && opcode == RecvOpcode.LOGOUT_REQUEST.getValue()) {
                            handled = true;
                            if (length != 2) {
                                recordPacket(log, events, "channel_logout_rejected=unexpected_length");
                            } else if (!logoutSent) {
                                // Client returns to login only on nonempty token; sent back in CHARLIST_REQUEST type 1.
                                logoutToken = LoginTransition.newToken();
                                outgoing.send(LoginPackets.returnToLogin(logoutToken), "local_return_to_login");
                                logoutSent = true;
                            }
                        } else if (game != null) {
                            try {
                                handled = handler.messageReceived(client, plain);
                            } catch (IOException | IllegalArgumentException | ArithmeticException | java.sql.SQLException rejected) {
                                recordPacket(log, events, String.format("channel_request_rejected opcode=0x%04x reason=%s%s", opcode, rejected.getClass().getSimpleName(),
                                        !(rejected instanceof IOException) || rejected.getMessage() == null ? "" : " detail=" + rejected.getMessage().replaceAll("[\r\n]+", " ")));
                                if (packetDebug) rejected.printStackTrace();
                                handled = true;
                            }
                        }
                        if (!handled) {
                            recordPacket(log, events, "channel_request_handler=pending_native_analysis");
                        }
                    }
                } finally {
                    Arrays.fill(plain, (byte) 0);
                }
            }
        } finally {
            ClassicGameSession game = client.getGameSession();
            if (game != null) {
                game.close();
                if (logoutSent) {
                    try {
                        LoginTransition.issue(client.getAccID(), client.getWorld(), client.getChannel(), logoutToken, client.getRemoteAddress());
                        recordPacket(log, events, "login_transition_issued account_id=" + client.getAccID());
                    } catch (IOException | IllegalArgumentException failure) {
                        recordPacket(log, events, "login_transition_failed reason=" + failure.getClass().getSimpleName());
                    }
                }
            }
            stopHeartbeat(heartbeat, socket);
        }
    }

    /**
     * Observed C2S 0xA1 request and recovered S2C 0x31 zero/no-data completion. Also supports
     * opt-in experimental DB login responses and world advertisement.
     */
    private void serveClassicStartup(Socket socket, InputStream in, OutputStream raw, Path txPath, byte[] clientSendIv, byte[] clientReceiveIv, StringBuilder log, Path events) throws Exception {
        boolean replied = false;
        final ClassicTransmit outgoing = new ClassicTransmit(socket, txPath, clientReceiveIv, log, events);
        MapleClient login = loginResponse ? new MapleClient(outgoing::send, message -> recordPacket(log, events, message), -1, -1, localSelectPort) : null;
        if (login != null) {
            login.setRemoteAddress(socket.getInetAddress().getHostAddress());
        }
        MapleServerHandler handler = new MapleServerHandler();
        ScheduledExecutorService heartbeat = null;
        try {
            while (!socket.isClosed()) {
                byte[] plain = readClassicFrame(in, raw, clientSendIv, "Classic frame exceeds max.packet.bytes or lacks opcode");
                clientSendIv = ClassicSimpleCodec.nextIv(clientSendIv);
                int length = plain.length;
                int opcode = PacketIO.u16(plain, 0);
                recordPacket(log, events, String.format("classic_client_opcode=0x%04x length=%d", opcode, length));
                if (login != null) {
                    handler.messageReceived(login, plain);
                }
                if (opcode == RecvOpcode.STARTUP_UPDATE_CHECK.getValue() && !replied) {
                    if (length != 6) {
                        throw new IOException("Unexpected startup request size");
                    }
                    // RVA1677810: signed-varint zero branch completes startup with no data chunks.
                    outgoing.send(LoginPackets.startupUpdateComplete(), "startup_no_update");
                    replied = true;
                    if (login != null) {
                        login.setStartupComplete(true);
                    }
                    if (localLoginMode) {
                        // Socket dispatcher 1667BC0 -> 166CB80: selects the client's existing credential path.
                        outgoing.send(LoginPackets.localLoginMode(), "local_login_mode");
                    }
                    if (heartbeatInterval > 0) {
                        heartbeat = startHeartbeat(socket, outgoing, "classic-heartbeat", "heartbeat", log);
                    }
                }
            }
        } finally {
            stopHeartbeat(heartbeat, socket);
        }
    }

    private byte[] readClassicFrame(InputStream in, OutputStream raw, byte[] clientSendIv, String errorMessage) throws IOException {
        byte[] header = readAndCapture(in, raw, 4);
        if (ClassicSimpleCodec.headerLength(header) == 8) {
            byte[] suffix = readAndCapture(in, raw, 4);
            header = Arrays.copyOf(header, 8);
            System.arraycopy(suffix, 0, header, 4, 4);
        }
        int length = ClassicSimpleCodec.bodyLength(header, clientSendIv, ServerConstants.RECV_HEADER_VERSION);
        if (length < 2 || length > maxPacketBytes - header.length) {
            throw new IOException(errorMessage);
        }
        byte[] body = readAndCapture(in, raw, length);
        return ClassicMode1Codec.decodeBody(body, clientSendIv);
    }

    private ScheduledExecutorService startHeartbeat(Socket socket, ClassicTransmit outgoing, String threadName, String eventName, StringBuilder log) {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, threadName);
            t.setDaemon(true);
            return t;
        });
        executor.scheduleWithFixedDelay(() -> {
            try {
                outgoing.send(LoginPackets.getPing(), eventName);
            } catch (IOException failure) {
                if (log != null) {
                    synchronized (log) {
                        log.append("heartbeat_error=").append(failure.getClass().getSimpleName())
                           .append(": ").append(failure.getMessage()).append('\n');
                    }
                }
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }, heartbeatInterval, heartbeatInterval, TimeUnit.MILLISECONDS);
        return executor;
    }

    private static void stopHeartbeat(ScheduledExecutorService heartbeat, Socket socket) throws IOException {
        if (heartbeat == null) {
            return;
        }
        heartbeat.shutdownNow();
        try {
            if (!heartbeat.awaitTermination(2, TimeUnit.SECONDS)) {
                socket.close();
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * All outgoing frames share one lock and directional IV, including timer sends.
     */
    private final class ClassicTransmit {

        private final Socket socket;
        private final Path tx, events;
        private final StringBuilder log;
        private byte[] iv;

        ClassicTransmit(Socket socket, Path tx, byte[] iv, StringBuilder log, Path events) {
            this.socket = socket;
            this.tx = tx;
            this.iv = iv.clone();
            this.log = log;
            this.events = events;
        }

        synchronized void send(byte[] plain, String reason) throws IOException {
            // Native16650F0 selects receive-mode2 for the normal channel
            // socket, mode1 for the alternate login socket. Client-to-server
            // traffic remains AES in both observed paths.
            byte[] frame = channelResponse ? ClassicSimpleCodec.encodeFrame(plain, iv, ServerConstants.SEND_HEADER_VERSION) : ClassicMode1Codec.encodeFrame(plain, iv, ServerConstants.SEND_HEADER_VERSION);
            if (frame.length > maxPacketBytes) throw new IOException("Outgoing frame exceeds max.packet.bytes");
            if (packetCapture) Files.write(tx, frame, StandardOpenOption.APPEND);
            socket.getOutputStream().write(frame);
            socket.getOutputStream().flush();
            iv = ClassicSimpleCodec.nextIv(iv);
            recordPacket(log, events, String.format("classic_server_opcode=0x%04x length=%d reason=%s", PacketIO.u16(plain, 0), plain.length, reason));
        }
    }

    /**
     * Immediate metadata only: never print decrypted packet bodies or credentials.
     */
    private void recordPacket(StringBuilder log, Path events, String message) throws IOException {
        if (packetCapture) {
            synchronized (log) {
                try {
                    Files.write(events, (Instant.now() + " " + message + "\n").getBytes(StandardCharsets.UTF_8),
                            StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                } catch (IOException unavailable) {
                    System.err.println("Packet capture metadata unavailable: " + unavailable.getClass().getSimpleName());
                }
            }
        }
        if (packetDebug && (message.startsWith("classic_client_opcode=") || message.startsWith("classic_server_opcode="))) {
            int reason = message.indexOf(" reason=");
            System.out.println(reason < 0 ? message : message.substring(0, reason));
        } else if (message.startsWith("channel_request_rejected") || message.startsWith("channel_logout_rejected")) {
            System.err.println(message);
        }
    }

    private static void publishMetadata(Path destination, String text) throws IOException {
        Path temporary = destination.resolveSibling(destination.getFileName().toString() + ".tmp");
        Files.write(temporary, text.getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            // A same-directory rename publishes only the already closed metadata file.
            Files.move(temporary, destination);
        }
    }

    private static byte[] readAndCapture(InputStream in, OutputStream raw, int length) throws IOException {
        byte[] bytes = new byte[length];
        int offset = 0;
        while (offset < length) {
            int n = in.read(bytes, offset, length - offset);
            if (n < 0) {
                throw new EOFException();
            }
            if (raw != null) raw.write(bytes, offset, n);
            offset += n;
        }
        return bytes;
    }

    public void close() throws IOException {
        listener.close();
        for (Socket client : clients) {
            try {
                client.close();
            } catch (IOException ignored) {
            }
        }
        // Closing sockets wakes reads; let workers publish their final captures
        // before interrupting file I/O during shutdown.
        workers.shutdown();
        try {
            if (!workers.awaitTermination(2, TimeUnit.SECONDS)) {
                workers.shutdownNow();
            }
        } catch (InterruptedException stopped) {
            workers.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
