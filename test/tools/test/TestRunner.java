// Credits: NagasakiGG
package tools.test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import tools.PacketIO;

/**
 * Dependency-free golden runner. -Dgolden.record=true rewrites the fixture file.
 */
public final class TestRunner {

    private TestRunner() {
    }

    public static void main(String[] args) throws Exception {
        Path fixture = Paths.get(args.length > 0 ? args[0] : "test/golden/packets.golden");
        boolean record = Boolean.getBoolean("golden.record");
        Map<String, Callable<byte[]>> cases = PacketCases.all();
        Map<String, String> actual = new TreeMap<>();
        List<String> failures = new ArrayList<>();
        for (Map.Entry<String, Callable<byte[]>> entry : cases.entrySet()) {
            try {
                actual.put(entry.getKey(), PacketIO.hex(entry.getValue().call()));
            } catch (Exception failure) {
                failures.add(entry.getKey() + ": threw " + failure);
            }
        }
        if (record) {
            if (!failures.isEmpty()) {
                failures.forEach(System.err::println);
                throw new AssertionError("Cannot record golden fixtures while cases fail");
            }
            StringBuilder out = new StringBuilder("# Golden packet bytes. Regenerate only for an intended wire change: ant test -Dgolden.record=true\n");
            actual.forEach((name, hex) -> out.append(name).append('=').append(hex).append('\n'));
            Files.createDirectories(fixture.toAbsolutePath().getParent());
            Files.write(fixture, out.toString().getBytes(StandardCharsets.US_ASCII));
            System.out.println("Recorded " + actual.size() + " golden packets to " + fixture);
            return;
        }
        Map<String, String> expected = new TreeMap<>();
        for (String line : Files.readAllLines(fixture, StandardCharsets.US_ASCII)) {
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int split = line.indexOf('=');
            expected.put(line.substring(0, split), line.substring(split + 1));
        }
        for (Map.Entry<String, String> entry : expected.entrySet()) {
            String got = actual.get(entry.getKey());
            if (got == null) {
                if (!cases.containsKey(entry.getKey())) {
                    failures.add(entry.getKey() + ": golden case no longer exists");
                }
            } else if (!got.equals(entry.getValue())) {
                failures.add(entry.getKey() + ": bytes differ\n  expected " + entry.getValue() + "\n  actual   " + got);
            }
        }
        for (String name : actual.keySet()) {
            if (!expected.containsKey(name)) {
                failures.add(name + ": no golden fixture recorded");
            }
        }
        if (!failures.isEmpty()) {
            failures.forEach(System.err::println);
            throw new AssertionError(failures.size() + " of " + cases.size() + " golden packet checks failed");
        }
        System.out.println("All " + cases.size() + " golden packet checks passed");
    }
}
