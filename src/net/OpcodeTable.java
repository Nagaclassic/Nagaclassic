// Credits: NagasakiGG
package net;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Immutable, validated protocol data shared by both opcode directions.
 */
final class OpcodeTable {

    private final Map<String, Integer> values = new HashMap<>();

    /**
     * Loads the opcode set selected by {@code opcodes} in server.properties (config/opcodes/&lt;set&gt;, one set per
     * client build, as MoopleDEV keeps its opcodes in config); -Dopcodes.directory names a directory directly.
     */
    static OpcodeTable load(String direction, Enum<?>[] names) {
        String override = System.getProperty("opcodes.directory");
        String set = override == null ? constants.ServerConstants.getOpcodeSet() : null;
        Path directory = override != null ? Paths.get(override) : Paths.get("config", "opcodes", set);
        Path file = directory.resolve(direction + ".properties");
        try (InputStream input = override != null || Files.exists(directory) ? Files.newInputStream(file) : OpcodeTable.class.getResourceAsStream("/opcodes/" + set + "/" + direction + ".properties")) {
            if (input == null) {
                throw new IOException("Missing opcode table: " + file);
            }
            OpcodeTable table = read(input, names);
            System.out.println("Opcodes " + direction + ": " + (override != null ? directory : set));
            return table;
        } catch (IOException | IllegalArgumentException failure) {
            throw new IllegalStateException("Cannot load opcode table " + file + ": " + failure.getMessage(), failure);
        }
    }

    static OpcodeTable read(InputStream input, Enum<?>[] names) throws IOException {
        Properties properties = new Properties() {

            @Override
            public synchronized Object put(Object key, Object value) {
                if (containsKey(key)) {
                    throw new IllegalArgumentException("Duplicate opcode name: " + key);
                }
                return super.put(key, value);
            }
        };
        properties.load(input);
        OpcodeTable table = new OpcodeTable();
        Set<Integer> used = new HashSet<>();
        for (Enum<?> name : names) {
            String raw = properties.getProperty(name.name());
            if (raw == null) {
                throw new IllegalArgumentException("Missing opcode: " + name.name());
            }
            raw = raw.trim();
            if (raw.equals("none")) {
                // A packet this client build is not known to send (no capture or native proof yet).
                table.values.put(name.name(), -1);
                properties.remove(name.name());
                continue;
            }
            int value;
            try {
                value = raw.matches("0[xX][0-9a-fA-F]+") ? Integer.parseInt(raw.substring(2), 16) : raw.matches("[0-9]+") ? Integer.parseInt(raw, 10) : -1;
            } catch (NumberFormatException invalid) {
                throw new IllegalArgumentException("Invalid opcode value for " + name.name() + ": " + raw);
            }
            if (value < 0 || value > 0xffff) {
                throw new IllegalArgumentException("Opcode out of range: " + name.name());
            }
            if (!used.add(value)) {
                throw new IllegalArgumentException("Duplicate wire opcode: " + raw);
            }
            table.values.put(name.name(), value);
            properties.remove(name.name());
        }
        if (!properties.isEmpty()) {
            throw new IllegalArgumentException("Unknown opcode names: " + properties.keySet());
        }
        return table;
    }

    int value(String name) {
        return values.get(name);
    }

    static void validateAll() {
        for (RecvOpcode opcode : RecvOpcode.values()) {
            opcode.getValue();
        }
        for (SendOpcode opcode : SendOpcode.values()) {
            opcode.getValue();
        }
    }
}
