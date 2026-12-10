// Credits: NagasakiGG
package scripting;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.script.Invocable;
import javax.script.ScriptEngine;
import javax.script.ScriptException;
import jdk.nashorn.api.scripting.AbstractJSObject;
import jdk.nashorn.api.scripting.JSObject;
import jdk.nashorn.api.scripting.NashornScriptEngineFactory;

/**
 * Loads scripts/<kind>/<id>.js, as MoopleDEV's AbstractScriptManager (getInvocable): fresh script globals
 * (Nashorn, no Java access) for each conversation, quest callback or event instance, with the managers'
 * bindings (cm, qm, pi, em) as Api objects.
 */
public final class AbstractScriptManager {

    public enum Kind {

        NPC("npc"),
        QUEST("quest"),
        EVENT("event"),
        PORTAL("portal"),
        MAP("map"),
        ITEM("item"),
        REACTOR("reactor");

        final String directory;

        Kind(String directory) {
            this.directory = directory;
        }
    }

    @FunctionalInterface
    public interface Action {

        Object run(Object[] args) throws Exception;
    }

    /**
     * Exposes named functions instead of binding a Java player, session or connection.
     */
    public static final class Api extends AbstractJSObject {

        private final Map<String, JSObject> methods = new LinkedHashMap<>();

        public Api method(String name, Action action) {
            methods.put(name, new AbstractJSObject() {

                @Override
                public boolean isFunction() {
                    return true;
                }

                @Override
                public Object call(Object self, Object... args) {
                    try {
                        return action.run(args);
                    } catch (Exception failure) {
                        throw new IllegalStateException("Script API call failed: " + name, failure);
                    }
                }
            });
            return this;
        }

        @Override
        public boolean hasMember(String name) {
            return methods.containsKey(name);
        }

        @Override
        public Object getMember(String name) {
            return methods.get(name);
        }
    }

    private static final int MAX_FILE_BYTES = 256 * 1024;
    private static final String REMOVE_SHELL_GLOBALS = "delete this.load; delete this.loadWithNewGlobal; delete this.readFully; delete" + " this.readLine; delete this.exit; delete this.quit;";
    private final ScriptEngine engine;
    private final Path root;

    private AbstractScriptManager(ScriptEngine engine, Path root) {
        this.engine = engine;
        this.root = root;
    }

    private static Path root() {
        return Paths.get(System.getProperty("scripts.directory", "scripts"));
    }

    private static boolean validName(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{1,64}");
    }

    public static boolean exists(Kind kind, String id) {
        return validName(id) && Files.isRegularFile(path(root(), kind, id));
    }

    public static AbstractScriptManager open(Kind kind, String id, String binding, Api api) throws IOException, ScriptException {
        return open(kind, id, Collections.singletonMap(binding, api));
    }

    /**
     * Multiple bindings allow event managers to expose the same API as em and eim.
     */
    public static AbstractScriptManager open(Kind kind, String id, Map<String, Api> bindings) throws IOException, ScriptException {
        if (!validName(id)) {
            throw new IllegalArgumentException("Invalid script name");
        }
        Path root = root();
        Path path = path(root, kind, id);
        if (!Files.exists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (!Files.isRegularFile(path)) {
            throw new IOException("Script path is not a readable file: " + path);
        }
        Path realRoot = root.toRealPath();
        ScriptEngine engine = new NashornScriptEngineFactory().getScriptEngine(new String[] { "--no-java" }, AbstractScriptManager.class.getClassLoader(), name -> false);
        engine.eval(REMOVE_SHELL_GLOBALS);
        for (Map.Entry<String, Api> binding : bindings.entrySet()) {
            if (!binding.getKey().matches("[A-Za-z_][A-Za-z0-9_]*")) {
                throw new IllegalArgumentException("Invalid script API binding");
            }
            engine.put(binding.getKey(), binding.getValue());
        }
        AbstractScriptManager script = new AbstractScriptManager(engine, realRoot);
        script.evaluate(kind, id);
        return script;
    }

    private static Path path(Path root, Kind kind, String id) {
        return root.resolve(kind.directory).resolve(id + ".js");
    }

    private void evaluate(Kind kind, String id) throws IOException, ScriptException {
        Path path = path(root, kind, id);
        Path real = path.toRealPath();
        Path directory = root.resolve(kind.directory).toRealPath();
        long size = Files.size(real);
        if (!directory.startsWith(root) || !real.startsWith(directory) || size > MAX_FILE_BYTES) {
            throw new IOException("Invalid or oversized script file: " + path);
        }
        Object previous = engine.get(ScriptEngine.FILENAME);
        engine.put(ScriptEngine.FILENAME, path.toString());
        try (Reader reader = Files.newBufferedReader(real, StandardCharsets.UTF_8)) {
            engine.eval(reader);
        } finally {
            engine.put(ScriptEngine.FILENAME, previous);
        }
    }

    public boolean has(String function) {
        Object value = engine.get(function);
        return value instanceof JSObject && ((JSObject) value).isFunction();
    }

    public Object call(String function, Object... args) throws ScriptException, NoSuchMethodException {
        return ((Invocable) engine).invokeFunction(function, args);
    }

    public static String text(Object[] args, int index) {
        if (index >= args.length || !(args[index] instanceof CharSequence)) {
            throw new IllegalArgumentException("Expected script text");
        }
        String value = args[index].toString();
        if (value.indexOf(0) >= 0 || value.getBytes(StandardCharsets.UTF_8).length > 16384) {
            throw new IllegalArgumentException("Script text exceeds the dialogue limit");
        }
        return value;
    }

    /** A map ID argument of a script call. */
    public static long mapId(Object[] args, int index) {
        return number(args, index, 0, server.maps.ClassicMaps.NO_MAP);
    }

    public static long number(Object[] args, int index, long minimum, long maximum) {
        if (index >= args.length || !(args[index] instanceof Number)) {
            throw new IllegalArgumentException("Expected script number");
        }
        double value = ((Number) args[index]).doubleValue();
        if (!Double.isFinite(value) || value != Math.rint(value) || value < minimum || value > maximum) {
            throw new IllegalArgumentException("Script number is out of range");
        }
        return (long) value;
    }
}
