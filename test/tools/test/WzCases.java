// Credits: NagasakiGG
package tools.test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import provider.MapleData;
import provider.MapleDataProviderFactory;
import provider.MapleDataTool;

/**
 * Phase 4: the importer's XML read through MapleDataProvider. Recorded while the former ClassicXml
 * reader was still compared node by node (commit 3a99bd7). Uses test/fixtures/wz only (never data/).
 */
final class WzCases {

    static final Path FIXTURES = Paths.get("test/fixtures/wz").toAbsolutePath();

    private WzCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("wz.fixtures.tree", () -> withFixtures(WzCases::tree));
        c.put("scripts.launcher", WzCases::launchers);
    }

    static Object withFixturesValue(Callable<Object> body) throws Exception {
        Object[] result = new Object[1];
        withFixtures(() -> {
            result[0] = body.call();
            return null;
        });
        return result[0];
    }

    /** CreateSettings' MoopleEurope-style launchers; the committed scripts must equal the generated ones. */
    private static byte[] launchers() throws Exception {
        Class<?>[] types = Reflect.t(String.class, int.class, String.class);
        String windows = (String) Reflect.call("net.server.CreateSettings", "launcher", types, "windows", 1024, "data/classic-xml");
        String linux = (String) Reflect.call("net.server.CreateSettings", "launcher", types, "linux", 1024, "data/classic-xml");
        if (!windows.equals(new String(Files.readAllBytes(Paths.get("launch_server.bat")), StandardCharsets.UTF_8))
                || !linux.equals(new String(Files.readAllBytes(Paths.get("launch_server.sh")), StandardCharsets.UTF_8))) {
            throw new AssertionError("launch_server.bat/.sh differ from CreateSettings output");
        }
        return (windows + "\n----\n" + linux).getBytes(StandardCharsets.UTF_8);
    }

    /** Runs body with -Dwzpath pointing at the fixtures (restored afterwards). */
    static byte[] withFixtures(Callable<byte[]> body) throws Exception {
        String previous = System.getProperty("wzpath");
        System.setProperty("wzpath", FIXTURES.toString());
        try {
            return body.call();
        } finally {
            if (previous == null) {
                System.clearProperty("wzpath");
            } else {
                System.setProperty("wzpath", previous);
            }
        }
    }

    /** Every fixture node through MapleData: type, name and the value text of each child. */
    private static byte[] tree() throws Exception {
        StringBuilder out = new StringBuilder();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(FIXTURES)) {
            files = walk.filter(p -> p.toString().endsWith(".img.xml")).sorted().collect(Collectors.toList());
        }
        for (Path file : files) {
            Path relative = FIXTURES.relativize(file);
            String archive = relative.getName(0).toString();
            String image = relative.subpath(1, relative.getNameCount()).toString().replace('\\', '/');
            image = image.substring(0, image.length() - 4);
            MapleData root = MapleDataProviderFactory.getImage(archive, image);
            out.append("== ").append(archive).append('/').append(image).append('\n');
            dump(root, "", out);
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void dump(MapleData node, String indent, StringBuilder out) {
        out.append(indent).append(node.getType()).append(' ').append(node.getName()).append(" value=[").append(MapleDataTool.valueText(node)).append(']');
        out.append(" missing=").append(MapleDataTool.getValueText(node, "__missing__", "fb")).append('\n');
        for (MapleData child : node.getChildren()) {
            out.append(indent).append("  text(").append(child.getName()).append(")=").append(MapleDataTool.getValueText(node, child.getName(), "fb")).append('\n');
            dump(child, indent + "    ", out);
        }
    }
}
