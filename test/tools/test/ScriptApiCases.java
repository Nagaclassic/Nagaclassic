// Credits: NagasakiGG
package tools.test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Callable;
import scripting.AbstractScriptManager;
import scripting.PlayerScriptApi;

/** The MoopleDEV player methods of cm/qm/pi as a script sees them; no database. */
final class ScriptApiCases {

    private static final String SCRIPT = String.join("\n",
            "function start() {",
            "  var p = cm.getPlayer();",
            "  var out = [p.getId(), p.getName(), p.getLevel(), p.getJob(), p.getMapId(), p.getStr(), p.getHp(), p.getMaxHp(), p.isGM()].join(' ');",
            "  out += ' same=' + (p.getLevel() === cm.getLevel()) + ' hidden=' + (p.autoban == null);",
            "  out += ' none=' + cm.gainItem(2000000, 0);",
            "  var refused = [function() { cm.gainItem(5000000, 1); }, function() { cm.gainItem(12); },",
            "    function() { cm.gainItem(2000000, 40000); }, function() { cm.haveItem('2000000'); }];",
            "  for (var i = 0; i < refused.length; i++) {",
            "    try { refused[i](); out += ' | accepted'; } catch (e) { out += ' | ' + e.getCause().getMessage(); }",
            "  }",
            "  return out;",
            "}");

    private ScriptApiCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("script.api.player", ScriptApiCases::player);
        c.put("script.quest.stages", ScriptApiCases::questStages);
    }

    /** A quest script has a function exactly for the stages the server opens; every other stage runs in the client. */
    private static byte[] questStages() throws Exception {
        StringBuilder out = new StringBuilder();
        java.util.List<String> names = new java.util.ArrayList<>();
        try (java.nio.file.DirectoryStream<Path> files = Files.newDirectoryStream(java.nio.file.Paths.get("scripts/quest"), "*.js")) {
            files.forEach(file -> names.add(file.getFileName().toString().replace(".js", "")));
        }
        java.util.Collections.sort(names);
        for (String name : names) {
            out.append(name);
            for (boolean complete : new boolean[] { false, true }) {
                if (scripting.quest.QuestScriptManager.open(Long.parseLong(name), complete, new AbstractScriptManager.Api()) != null) {
                    out.append(complete ? " end" : " start");
                }
            }
            out.append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] player() throws Exception {
        client.MapleClient client = new client.MapleClient((body, reason) -> { }, message -> { }, 0, 0, 0);
        client.MapleCharacter player = new client.MapleCharacter(client, (client.CharacterStore.Stored) PacketCases.stored(42L));
        net.server.channel.ClassicGameSession session = new net.server.channel.ClassicGameSession(player, 0, client.getSender()::packet);
        client.setGameSession(session);
        Path root = Files.createTempDirectory("script-api");
        Path file = Files.createDirectory(root.resolve("npc")).resolve("1.js");
        Files.write(file, SCRIPT.getBytes(StandardCharsets.UTF_8));
        String previous = System.setProperty("scripts.directory", root.toString());
        try {
            AbstractScriptManager script = AbstractScriptManager.open(AbstractScriptManager.Kind.NPC, "1", "cm", PlayerScriptApi.create(session, () -> { }));
            return (script.call("start") + "\n").getBytes(StandardCharsets.UTF_8);
        } finally {
            if (previous == null) {
                System.clearProperty("scripts.directory");
            } else {
                System.setProperty("scripts.directory", previous);
            }
            Files.delete(file);
            Files.delete(file.getParent());
            Files.delete(root);
        }
    }
}
