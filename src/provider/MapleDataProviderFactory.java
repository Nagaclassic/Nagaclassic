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
// Credits: NagasakiGG
package provider;

import constants.ServerConstants;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import provider.wz.DirectWZFile;
import provider.wz.MapleDataType;
import provider.wz.MsPack;
import provider.wz.XMLWZFile;

/**
 * Moople-style provider entry point: reads either binary Classic WZ/.ms archives directly from the
 * WZ/client folder or exported Classic XML directories under -Dwzpath / server.properties wzpath.
 */
public final class MapleDataProviderFactory {

    private static final Map<String, MapleDataProvider> PROVIDERS = new ConcurrentHashMap<>();
    private static final Map<Path, Map<Path, MsPack>> PACK_CACHES = new ConcurrentHashMap<>();
    private static final List<String> REQUIRED_CATEGORIES = Arrays.asList(
            "Base", "Character", "Etc", "Item", "Map", "Mob", "Npc", "Quest", "Skill", "String");
    private static final Map<String, List<String>> REQUIRED_IMAGES;

    static {
        Map<String, List<String>> req = new java.util.LinkedHashMap<>();
        req.put("Map.wz", Collections.singletonList("Map/Map0/000000001.img"));
        req.put("Quest.wz", Collections.singletonList("QuestData/1000.img"));
        req.put("String.wz", Arrays.asList("Map.img", "Npc.img", "Pet.img"));
        req.put("Etc.wz", Arrays.asList("Commodity.img", "CashPackage.img"));
        REQUIRED_IMAGES = Collections.unmodifiableMap(req);
    }

    /** Summary returned after validating a direct WZ/client or exported XML directory. */
    public static final class ValidationSummary {

        public final Path resolvedRoot;
        public final boolean directWz;
        public final int archives;
        public final int images;

        ValidationSummary(Path resolvedRoot, boolean directWz, int archives, int images) {
            this.resolvedRoot = resolvedRoot;
            this.directWz = directWz;
            this.archives = archives;
            this.images = images;
        }
    }

    private MapleDataProviderFactory() {
    }

    /** Normalized root path currently configured via -Dwzpath or server.properties wzpath. */
    public static Path getSourceKey() {
        return ServerConstants.getWzPath().toAbsolutePath().normalize();
    }

    /**
     * One cached provider per archive (e.g. "Item.wz") under -Dwzpath / server.properties wzpath.
     * Supports exported XML folders, flat binary .wz files (MoopleDEV layout), and Classic Data/ trees
     * (.wz + Packs/*.ms).
     */
    public static MapleDataProvider getWzProvider(String archive) throws IOException {
        Path root = getSourceKey();
        return getWzProviderAt(root, archive);
    }

    private static MapleDataProvider getWzProviderAt(Path root, String archive) throws IOException {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        String key = normalizedRoot + "|" + archive;
        MapleDataProvider provider = PROVIDERS.get(key);
        if (provider != null) {
            return provider;
        }
        provider = openProviderAt(normalizedRoot, archive);
        MapleDataProvider raced = PROVIDERS.putIfAbsent(key, provider);
        return raced != null ? raced : provider;
    }

    private static MapleDataProvider openProviderAt(Path root, String archive) throws IOException {
        Path direct = root.resolve(archive);
        if (Files.isDirectory(direct)) {
            return new XMLWZFile(direct.toFile());
        }
        if (Files.isRegularFile(direct)) {
            return DirectWZFile.forArchiveFile(direct);
        }
        String category = archive.endsWith(".wz") ? archive.substring(0, archive.length() - 3) : archive;
        Path dataDir = resolveClassicDataDir(root, category);
        if (dataDir != null) {
            Map<Path, MsPack> packCache = PACK_CACHES.computeIfAbsent(dataDir, ignored -> new ConcurrentHashMap<>());
            return DirectWZFile.forClassicCategory(dataDir, category, packCache);
        }
        throw new NoSuchFileException(direct.toString());
    }

    /** Resolves a Classic Data directory from the configured folder or its Data / data / appdata/Data child. */
    public static Path resolveClassicDataDir(Path configured, String category) {
        for (Path candidate : Arrays.asList(
                configured,
                configured.resolve("Data"),
                configured.resolve("data"),
                configured.resolve("appdata/Data"),
                configured.resolve("appdata/data"))) {
            if (!Files.isDirectory(candidate)) {
                continue;
            }
            if ((Files.isDirectory(candidate.resolve("Quest")) && Files.isDirectory(candidate.resolve("Map")))
                    || Files.isDirectory(candidate.resolve("Packs"))
                    || (category != null && Files.isDirectory(candidate.resolve(category)))) {
                return candidate.toAbsolutePath().normalize();
            }
        }
        return null;
    }

    /** Resolves the configured WZ source root for direct WZ reading (Data dir if applicable, else configured root). */
    public static Path resolveWzRoot(Path configured) throws IOException {
        Path root = configured.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IOException("WZ/client directory is missing: " + root);
        }
        Path dataDir = resolveClassicDataDir(root, null);
        return dataDir != null ? dataDir : root;
    }

    /** Validates a direct WZ directory (or exported XML directory) without dumping files. */
    public static ValidationSummary validateWzSource(Path configured) throws IOException {
        Path root = resolveWzRoot(configured);
        int archives = 0;
        int images = 0;
        boolean directWz = false;
        for (String category : REQUIRED_CATEGORIES) {
            MapleDataProvider provider = openProviderAt(root, category + ".wz");
            if (provider instanceof DirectWZFile) {
                directWz = true;
                DirectWZFile direct = (DirectWZFile) provider;
                archives += direct.getArchiveCount();
                images += direct.getImageCount();
                if (direct.getImageCount() == 0) {
                    throw new IOException("Required WZ category contains no IMG metadata: " + category);
                }
            } else {
                int count = countFiles(provider.getRoot());
                archives++;
                images += count;
                if (count == 0) {
                    throw new IOException("Required WZ category contains no IMG metadata: " + category);
                }
            }
        }
        for (Map.Entry<String, List<String>> req : REQUIRED_IMAGES.entrySet()) {
            MapleDataProvider provider = openProviderAt(root, req.getKey());
            for (String image : req.getValue()) {
                MapleData data;
                try {
                    data = provider.getData(image);
                } catch (RuntimeException malformed) {
                    throw new IOException("Invalid Classic metadata in " + req.getKey() + "/" + image, malformed);
                }
                if (data == null || data.getType() != MapleDataType.PROPERTY) {
                    throw new IOException("Required Classic server metadata is missing: " + req.getKey() + "/" + image);
                }
            }
        }
        return new ValidationSummary(root, directWz, archives, images);
    }

    private static int countFiles(MapleDataDirectoryEntry dir) {
        int count = dir.getFiles().size();
        for (MapleDataDirectoryEntry sub : dir.getSubdirectories()) {
            count += countFiles(sub);
        }
        return count;
    }

    /** One image ("Pet/5000000.img") of an archive; NoSuchFileException when absent, IOException when malformed. */
    public static MapleData getImage(String archive, String image) throws IOException {
        try {
            MapleDataProvider provider = getWzProvider(archive);
            MapleData data = provider.getData(image);
            if (data == null) {
                throw new NoSuchFileException(getDataPath(archive).resolve(image).toString());
            }
            return data;
        } catch (IOException failure) {
            throw failure;
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid Classic WZ metadata: " + archive + "/" + image, malformed);
        }
    }

    /** Raw image bytes (decrypted .img bytes for direct WZ, or .xml bytes for XML export); null if absent. */
    public static byte[] getImageBytes(String archive, String image) throws IOException {
        return getWzProvider(archive).getRawBytes(image);
    }

    /** Whether an image exists (e.g. an appearance asset in Character.wz). */
    public static boolean hasImage(String archive, String image) {
        try {
            return getWzProvider(archive).hasData(image);
        } catch (IOException missing) {
            return false;
        }
    }

    /** Lists sorted image file names (e.g. "000.img") inside {@code archive} or {@code archive/subdirectory}. */
    public static List<String> listImages(String archive, String subdirectory) throws IOException {
        MapleDataDirectoryEntry current = getWzProvider(archive).getRoot();
        if (subdirectory != null && !subdirectory.isEmpty()) {
            for (String segment : subdirectory.split("/")) {
                if (segment.isEmpty()) {
                    continue;
                }
                MapleDataDirectoryEntry next = null;
                for (MapleDataDirectoryEntry sub : current.getSubdirectories()) {
                    if (segment.equals(sub.getName())) {
                        next = sub;
                        break;
                    }
                }
                if (next == null) {
                    return Collections.emptyList();
                }
                current = next;
            }
        }
        List<String> names = new ArrayList<>();
        for (MapleDataFileEntry file : current.getFiles()) {
            names.add(file.getName());
        }
        Collections.sort(names);
        return names;
    }

    public static File fileInWZPath(String filename) {
        return getDataPath(filename).toFile();
    }

    public static Path getDataPath(String first, String... more) {
        Path path = ServerConstants.getWzPath();
        for (String name : append(first, more)) {
            path = path.resolve(name);
        }
        return path;
    }

    private static String[] append(String first, String[] more) {
        String[] all = new String[1 + more.length];
        all[0] = first;
        System.arraycopy(more, 0, all, 1, more.length);
        return all;
    }

    public static MapleDataProvider getDataProvider(File directory) {
        if (directory.isDirectory()) {
            return new XMLWZFile(directory);
        }
        if (directory.isFile()) {
            try {
                return DirectWZFile.forArchiveFile(directory.toPath());
            } catch (IOException failure) {
                throw new IllegalArgumentException("Unreadable WZ archive: " + directory, failure);
            }
        }
        throw new IllegalArgumentException("Missing WZ directory or archive: " + directory);
    }

    public static MapleDataProvider getImageProvidingDataProvider(File directory) {
        return getDataProvider(directory);
    }
}
