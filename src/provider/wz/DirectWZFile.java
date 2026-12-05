// Credits: NagasakiGG
package provider.wz;

import java.io.IOException;
import java.lang.ref.SoftReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import provider.MapleData;
import provider.MapleDataDirectoryEntry;
import provider.MapleDataProvider;

/**
 * Direct binary WZ provider reading PKG1 {@code .wz} archives and ChaCha20 {@code .ms} packs
 * straight from the WZ/client directory on demand without dumping XML files.
 */
public final class DirectWZFile implements MapleDataProvider {

    private interface ImageSource {

        int size();

        String name();

        byte[] readBytes() throws IOException;
    }

    private final Map<String, ImageSource> entries;
    private final Map<String, SoftReference<MapleData>> cache = new ConcurrentHashMap<>();
    private final WZDirectoryEntry rootForNavigation;
    private final int archiveCount;

    private DirectWZFile(String rootName, Map<String, ImageSource> entries, int archiveCount) {
        this.entries = Collections.unmodifiableMap(entries);
        this.archiveCount = archiveCount;
        this.rootForNavigation = buildDirectoryTree(rootName, entries);
    }

    /** Opens one category (e.g. "Skill", "Map") directly from a Classic Data directory. */
    public static DirectWZFile forClassicCategory(Path dataDir, String category, Map<Path, MsPack> packCache) throws IOException {
        Map<String, ImageSource> entries = new TreeMap<>();
        int archives = 0;

        Path packsDir = dataDir.resolve("Packs");
        String prefix = category + "/";
        if (Files.isDirectory(packsDir)) {
            List<Path> packs = new ArrayList<>();
            try (Stream<Path> walk = Files.list(packsDir)) {
                for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile).sorted()::iterator) {
                    if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".ms")) {
                        packs.add(file);
                    }
                }
            }
            for (Path packFile : packs) {
                MsPack pack = cachedPack(packFile, packCache);
                boolean used = false;
                for (MsPack.Entry entry : pack.entries) {
                    if (!entry.name.startsWith(prefix) || !entry.name.endsWith(".img")) {
                        continue;
                    }
                    String logicalPath = entry.name.substring(prefix.length());
                    int slash = logicalPath.lastIndexOf('/');
                    String shortName = slash < 0 ? logicalPath : logicalPath.substring(slash + 1);
                    entries.putIfAbsent(logicalPath, new PackImageSource(packFile, pack, entry, shortName));
                    used = true;
                }
                if (used) {
                    archives++;
                }
            }
        }

        Path categoryDir = dataDir.resolve(category);
        if (Files.isDirectory(categoryDir)) {
            List<Path> wzFiles = new ArrayList<>();
            try (Stream<Path> walk = Files.walk(categoryDir)) {
                for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile).sorted()::iterator) {
                    if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".wz")) {
                        wzFiles.add(file);
                    }
                }
            }
            for (Path wzFile : wzFiles) {
                Path relative = categoryDir.relativize(wzFile);
                String subDir = "";
                if (relative.getNameCount() > 1) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < relative.getNameCount() - 1; i++) {
                        sb.append(relative.getName(i).toString()).append('/');
                    }
                    subDir = sb.toString();
                }
                WzArchive archive = WzArchive.open(wzFile);
                archives++;
                for (WzArchive.Image image : archive.images) {
                    String logicalPath = subDir + image.path.replace('\\', '/');
                    // .ms packs take precedence over older .wz archive entries (matches WzImporter).
                    entries.putIfAbsent(logicalPath, new ArchiveImageSource(wzFile, image));
                }
            }
        }

        if (archives == 0 && entries.isEmpty()) {
            throw new IOException("No WZ or .ms data found for category " + category + " under " + dataDir);
        }
        return new DirectWZFile(category + ".wz", entries, archives);
    }

    /** Opens a single flat MoopleDEV-style PKG1 .wz file (e.g. wz/Map.wz). */
    public static DirectWZFile forArchiveFile(Path wzFile) throws IOException {
        WzArchive archive = WzArchive.open(wzFile);
        Map<String, ImageSource> entries = new TreeMap<>();
        for (WzArchive.Image image : archive.images) {
            String logicalPath = image.path.replace('\\', '/');
            entries.putIfAbsent(logicalPath, new ArchiveImageSource(wzFile, image));
        }
        return new DirectWZFile(wzFile.getFileName().toString(), entries, 1);
    }

    private static MsPack cachedPack(Path packFile, Map<Path, MsPack> packCache) throws IOException {
        if (packCache == null) {
            return MsPack.open(packFile);
        }
        MsPack pack = packCache.get(packFile);
        if (pack == null) {
            pack = MsPack.open(packFile);
            MsPack raced = packCache.putIfAbsent(packFile, pack);
            if (raced != null) {
                pack = raced;
            }
        }
        return pack;
    }

    private static WZDirectoryEntry buildDirectoryTree(String rootName, Map<String, ImageSource> entries) {
        WZDirectoryEntry root = new WZDirectoryEntry(rootName, 0, 0, null);
        Map<String, WZDirectoryEntry> dirs = new HashMap<>();
        dirs.put("", root);
        for (Map.Entry<String, ImageSource> entry : entries.entrySet()) {
            String logicalPath = entry.getKey();
            int lastSlash = logicalPath.lastIndexOf('/');
            String dirPath = lastSlash < 0 ? "" : logicalPath.substring(0, lastSlash);
            String fileName = lastSlash < 0 ? logicalPath : logicalPath.substring(lastSlash + 1);
            WZDirectoryEntry parent = ensureDirectory(root, dirs, dirPath);
            parent.addFile(new WZFileEntry(fileName, entry.getValue().size(), 0, parent));
        }
        return root;
    }

    private static WZDirectoryEntry ensureDirectory(WZDirectoryEntry root, Map<String, WZDirectoryEntry> dirs, String dirPath) {
        if (dirPath.isEmpty()) {
            return root;
        }
        WZDirectoryEntry existing = dirs.get(dirPath);
        if (existing != null) {
            return existing;
        }
        int slash = dirPath.lastIndexOf('/');
        String parentPath = slash < 0 ? "" : dirPath.substring(0, slash);
        String name = slash < 0 ? dirPath : dirPath.substring(slash + 1);
        WZDirectoryEntry parent = ensureDirectory(root, dirs, parentPath);
        WZDirectoryEntry created = new WZDirectoryEntry(name, 0, 0, parent);
        parent.addDirectory(created);
        dirs.put(dirPath, created);
        return created;
    }

    public int getArchiveCount() {
        return archiveCount;
    }

    public int getImageCount() {
        return entries.size();
    }

    @Override
    public boolean hasData(String path) {
        return entries.containsKey(normalize(path));
    }

    @Override
    public byte[] getRawBytes(String path) throws IOException {
        ImageSource source = entries.get(normalize(path));
        return source == null ? null : source.readBytes();
    }

    @Override
    public MapleData getData(String path) {
        String key = normalize(path);
        ImageSource source = entries.get(key);
        if (source == null) {
            return null;
        }
        SoftReference<MapleData> ref = cache.get(key);
        MapleData cached = ref == null ? null : ref.get();
        if (cached != null) {
            return cached;
        }
        try {
            MapleData parsed = WzMapleData.parse(source.name(), source.readBytes());
            cache.put(key, new SoftReference<>(parsed));
            return parsed;
        } catch (IOException failure) {
            throw new RuntimeException("Failed to read WZ image " + key, failure);
        }
    }

    @Override
    public MapleDataDirectoryEntry getRoot() {
        return rootForNavigation;
    }

    private static String normalize(String path) {
        String clean = path.replace('\\', '/');
        while (clean.startsWith("/")) {
            clean = clean.substring(1);
        }
        return clean;
    }

    private static final class ArchiveImageSource implements ImageSource {

        private final Path wzFile;
        private final WzArchive.Image image;

        ArchiveImageSource(Path wzFile, WzArchive.Image image) {
            this.wzFile = wzFile;
            this.image = image;
        }

        @Override
        public int size() {
            return image.size;
        }

        @Override
        public String name() {
            return image.name;
        }

        @Override
        public byte[] readBytes() throws IOException {
            return WzArchive.readImage(wzFile, image);
        }
    }

    private static final class PackImageSource implements ImageSource {

        private final Path packFile;
        private final MsPack pack;
        private final MsPack.Entry entry;
        private final String shortName;

        PackImageSource(Path packFile, MsPack pack, MsPack.Entry entry, String shortName) {
            this.packFile = packFile;
            this.pack = pack;
            this.entry = entry;
            this.shortName = shortName;
        }

        @Override
        public int size() {
            return entry.size;
        }

        @Override
        public String name() {
            return shortName;
        }

        @Override
        public byte[] readBytes() throws IOException {
            return pack.image(packFile, entry);
        }
    }
}
