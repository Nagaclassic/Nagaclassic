// Credits: NagasakiGG
package provider.wz;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Element;
import provider.MapleDataProviderFactory;
import tools.PacketIO;

/**
 * Read-only Classic WZ metadata import with a validated staging directory and rollback.
 */
public final class WzImporter {

    private static final String FORMAT = "classic-wz-metadata-java-v2";
    private static final String MANIFEST = "import-manifest.xml";
    private static final long MAX_ARCHIVE_BYTES = 256L * 1024 * 1024;
    private static final Set<String> CATEGORIES = new HashSet<>(Arrays.asList("Base", "String", "Etc", "Item", "Map", "Mob", "Npc", "Quest", "Reactor", "Skill", "Character", "Morph", "TamingMob"));

    public static final class Result {

        public final Path source, output, backup;
        public final int archives, images;
        public final long properties, omittedMedia;
        public final List<String> unsupportedPacks;
        public final boolean reused;

        private Result(Path source, Path output, Path backup, int archives, int images, long properties, long omittedMedia, List<String> unsupportedPacks, boolean reused) {
            this.source = source;
            this.output = output;
            this.backup = backup;
            this.archives = archives;
            this.images = images;
            this.properties = properties;
            this.omittedMedia = omittedMedia;
            this.unsupportedPacks = Collections.unmodifiableList(new ArrayList<>(unsupportedPacks));
            this.reused = reused;
        }
    }

    private WzImporter() {
    }

    /**
     * Accepts the client installation, appdata, or its Data directory.
     */
    public static Result importData(Path requestedSource, Path requestedOutput, Consumer<String> progress) throws IOException {
        Path source = sourceDirectory(requestedSource);
        Path output = requestedOutput.toAbsolutePath().normalize();
        if (output.getParent() == null || output.getFileName() == null) {
            throw new IOException("Choose a dedicated XML output directory, not a filesystem root");
        }
        Path existingParent = output.getParent();
        while (!Files.exists(existingParent)) {
            existingParent = existingParent.getParent();
        }
        output = existingParent.toRealPath().resolve(existingParent.relativize(output)).normalize();
        if (output.startsWith(source) || source.startsWith(output)) {
            throw new IOException("XML output must be outside the original client Data tree and its parents");
        }
        Files.createDirectories(output.getParent());
        checkOutputDirectory(output);
        Consumer<String> log = progress == null ? message -> {
        } : progress;
        List<Path> archives = new ArrayList<>();
        // Newer clients keep some categories (Mob, Skill) in Data/Packs/*.ms; those images take precedence.
        List<Path> packs = new ArrayList<>();
        List<String> unsupported = new ArrayList<>();
        try (java.util.stream.Stream<Path> files = Files.walk(source)) {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile).sorted()::iterator) {
                Path relative = source.relativize(file);
                String name = file.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
                if (name.endsWith(".ms")) {
                    if (relative.getNameCount() == 2 && relative.getName(0).toString().equals("Packs") && !Files.isSymbolicLink(file) && file.toRealPath().startsWith(source)) {
                        packs.add(file);
                    } else {
                        unsupported.add(relative.toString().replace('\\', '/'));
                    }
                }
                if (!name.endsWith(".wz") || !CATEGORIES.contains(relative.getName(0).toString())) {
                    continue;
                }
                if (Files.isSymbolicLink(file) || !file.toRealPath().startsWith(source)) {
                    throw new IOException("WZ archive resolves outside the selected Data tree: " + relative);
                }
                archives.add(file);
            }
        }
        if (archives.isEmpty()) {
            throw new IOException("No supported Classic PKG1 WZ archives found under " + source);
        }
        log.accept("Checking " + archives.size() + " original WZ archives (read-only)...");
        Map<Path, String> sourceHashes = new LinkedHashMap<>();
        MessageDigest fingerprint = PacketIO.sha256();
        fingerprint.update(FORMAT.getBytes(StandardCharsets.UTF_8));
        for (Path archive : archives) {
            long length = Files.size(archive);
            if (length < 18 || length > MAX_ARCHIVE_BYTES) {
                throw new IOException("Unsupported WZ archive size: " + archive + " (" + length + ")");
            }
            String hash = sha256(archive);
            sourceHashes.put(archive, hash);
            fingerprint.update(source.relativize(archive).toString().replace('\\', '/').getBytes(StandardCharsets.UTF_8));
            fingerprint.update((byte) 0);
            fingerprint.update(hash.getBytes(StandardCharsets.US_ASCII));
        }
        for (Path pack : packs) {
            if (Files.size(pack) > MAX_ARCHIVE_BYTES) {
                throw new IOException("Unsupported .ms pack size: " + pack);
            }
            String hash = sha256(pack);
            sourceHashes.put(pack, hash);
            fingerprint.update(source.relativize(pack).toString().replace('\\', '/').getBytes(StandardCharsets.UTF_8));
            fingerprint.update((byte) 0);
            fingerprint.update(hash.getBytes(StandardCharsets.US_ASCII));
        }
        String sourceFingerprint = PacketIO.hex(fingerprint.digest());
        Result cached = reuse(source, output, archives.size(), sourceFingerprint, unsupported);
        if (cached != null) {
            log.accept("Verified unchanged WZ inputs and " + cached.images + " exported IMG files; reusing " + output);
            return cached;
        }
        Path staging = Files.createTempDirectory(output.getParent(), output.getFileName() + ".staging-");
        try {
            Result exported = export(source, staging, archives, packs, sourceHashes, sourceFingerprint, unsupported, log);
            validateServerData(staging);
            for (Map.Entry<Path, String> input : sourceHashes.entrySet()) {
                if (!sha256(input.getKey()).equals(input.getValue())) {
                    throw new IOException("Source WZ changed during export: " + input.getKey());
                }
            }
            Path backup = publish(staging, output);
            return new Result(source, output, backup, exported.archives, exported.images, exported.properties, exported.omittedMedia, unsupported, false);
        } catch (IOException | RuntimeException failure) {
            try {
                Files.write(staging.resolve("import-failure.txt"), (failure.toString() + "\n").getBytes(StandardCharsets.UTF_8));
            } catch (IOException reportFailure) {
                failure.addSuppressed(reportFailure);
            }
            throw new IOException("WZ import failed. Staging retained at " + staging + ": " + failure.getMessage(), failure);
        }
    }

    private static Path sourceDirectory(Path requested) throws IOException {
        Path source = requested.toAbsolutePath().normalize();
        if (!Files.isDirectory(source)) {
            throw new IOException("Select the client Data directory, not an individual WZ file: " + source);
        }
        Path resolved = MapleDataProviderFactory.resolveClassicDataDir(source, null);
        if (resolved != null && Files.isDirectory(resolved.resolve("Quest")) && Files.isDirectory(resolved.resolve("Map"))) {
            return resolved.toRealPath();
        }
        throw new IOException("The selected directory must contain Classic Data/Quest and Data/Map archives: " + source);
    }

    private static void checkOutputDirectory(Path output) throws IOException {
        if (!Files.exists(output, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isSymbolicLink(output) || !Files.isDirectory(output)) {
            throw new IOException("XML output is not a normal directory: " + output);
        }
        try (java.util.stream.Stream<Path> children = Files.list(output)) {
            for (Path child : (Iterable<Path>) children::iterator) {
                String name = child.getFileName().toString();
                if (Files.isDirectory(child) && name.endsWith(".wz") && !Files.isSymbolicLink(child)) {
                    continue;
                }
                if (Files.isRegularFile(child) && (name.equals(MANIFEST) || name.equals("manifest.json"))) {
                    continue;
                }
                throw new IOException("Output contains unrelated content; select a dedicated XML data directory: " + child);
            }
        }
    }

    private static Result export(Path source, Path staging, List<Path> archives, List<Path> packs, Map<Path, String> hashes, String fingerprint, List<String> unsupported, Consumer<String> log) throws IOException {
        int imageCount = 0;
        long properties = 0, omitted = 0;
        try (OutputStream manifest = Files.newOutputStream(staging.resolve(MANIFEST))) {
            XMLStreamWriter report = XMLOutputFactory.newFactory().createXMLStreamWriter(manifest, "UTF-8");
            report.writeStartDocument("UTF-8", "1.0");
            report.writeStartElement("wz-import");
            attribute(report, "format", FORMAT);
            attribute(report, "source", source.toString());
            attribute(report, "fingerprint", fingerprint);
            attribute(report, "created", Instant.now().toString());
            attribute(report, "stringMode", "zero-IV mask-only; UTF-16LE wide; Latin-1 narrow");
            Transformer transformer = TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
            int ordinal = 0;
            Set<Path> packed = new HashSet<>();
            for (Path pack : packs) {
                Path relative = source.relativize(pack);
                byte[] bytes = Files.readAllBytes(pack);
                if (!sha256(bytes).equals(hashes.get(pack))) {
                    throw new IOException("Source pack changed before export: " + relative);
                }
                MsPack parsed;
                try {
                    parsed = MsPack.read(bytes, pack.getFileName().toString());
                } catch (IOException failure) {
                    throw new IOException(relative + ": " + failure.getMessage(), failure);
                }
                report.writeStartElement("pack");
                attribute(report, "source", relative.toString().replace('\\', '/'));
                attribute(report, "sha256", hashes.get(pack));
                attribute(report, "bytes", bytes.length);
                attribute(report, "version", MsPack.VERSION);
                attribute(report, "entries", parsed.entries.size());
                for (MsPack.Entry entry : parsed.entries) {
                    String[] parts = entry.name.split("/");
                    if (!entry.name.endsWith(".img")) {
                        // Packs also hold non-image files (e.g. Mob/pack_ignore.txt); only IMG data is exported.
                        report.writeEmptyElement("skipped");
                        attribute(report, "entry", entry.name);
                        continue;
                    }
                    if (parts.length < 2 || !CATEGORIES.contains(parts[0])) {
                        throw new IOException(relative + ": unexpected entry " + entry.name);
                    }
                    Path destination = staging.resolve(WzInput.safeName(parts[0]) + ".wz");
                    for (int part = 1; part < parts.length; part++) {
                        destination = destination.resolve(WzInput.safeName(parts[part]) + (part == parts.length - 1 ? ".xml" : ""));
                    }
                    destination = destination.normalize();
                    if (!destination.startsWith(staging) || !packed.add(destination)) {
                        throw new IOException(relative + ": invalid or duplicate entry " + entry.name);
                    }
                    byte[] image = parsed.image(entry);
                    WzArchive.Image located = new WzArchive.Image(entry.name.substring(parts[0].length() + 1), parts[parts.length - 1], 0, image.length);
                    WzProperties parser = writeImage(transformer, image, located, destination, staging, relative + "/" + entry.name, false);
                    report.writeEmptyElement("image");
                    attribute(report, "output", staging.relativize(destination).toString().replace('\\', '/'));
                    attribute(report, "sha256", sha256(destination));
                    attribute(report, "entry", entry.name);
                    attribute(report, "bytes", image.length);
                    attribute(report, "properties", parser.nodes);
                    attribute(report, "omittedMedia", parser.omittedMedia);
                    imageCount++;
                    properties += parser.nodes;
                    omitted += parser.omittedMedia;
                }
                report.writeEndElement();
                report.flush();
                log.accept("[pack " + relative + "] " + parsed.entries.size() + " IMG exported");
            }
            for (Path archive : archives) {
                Path relative = source.relativize(archive);
                byte[] bytes = Files.readAllBytes(archive);
                if (!sha256(bytes).equals(hashes.get(archive))) {
                    throw new IOException("Source WZ changed before export: " + relative);
                }
                WzArchive parsed;
                try {
                    parsed = WzArchive.read(bytes);
                } catch (IOException failure) {
                    throw new IOException(relative + ": " + failure.getMessage(), failure);
                }
                report.writeStartElement("archive");
                attribute(report, "source", relative.toString().replace('\\', '/'));
                attribute(report, "sha256", hashes.get(archive));
                attribute(report, "bytes", bytes.length);
                attribute(report, "version", parsed.version < 0 ? "undetermined-empty" : Integer.toString(parsed.version));
                Path logical = staging.resolve(WzInput.safeName(relative.getName(0).toString()) + ".wz");
                for (int part = 1; part < relative.getNameCount() - 1; part++) {
                    logical = logical.resolve(WzInput.safeName(relative.getName(part).toString()));
                }
                for (WzArchive.Image image : parsed.images) {
                    Path destination = logical.resolve(image.path + ".xml").normalize();
                    if (!destination.startsWith(staging)) {
                        throw new IOException("WZ IMG output escaped staging directory");
                    }
                    if (packed.contains(destination)) {
                        // The client's current data pack replaces this (older) archive image.
                        report.writeEmptyElement("superseded");
                        attribute(report, "output", staging.relativize(destination).toString().replace('\\', '/'));
                        continue;
                    }
                    WzProperties parser = writeImage(transformer, bytes, image, destination, staging, relative + "/" + image.path, true);
                    report.writeEmptyElement("image");
                    attribute(report, "output", staging.relativize(destination).toString().replace('\\', '/'));
                    attribute(report, "sha256", sha256(destination));
                    attribute(report, "offset", image.offset);
                    attribute(report, "bytes", image.size);
                    attribute(report, "properties", parser.nodes);
                    attribute(report, "omittedMedia", parser.omittedMedia);
                    imageCount++;
                    properties += parser.nodes;
                    omitted += parser.omittedMedia;
                }
                report.writeEndElement();
                report.flush();
                log.accept("[" + (++ordinal) + "/" + archives.size() + "] " + relative + ": " + parsed.images.size() + " IMG exported");
            }
            for (String pack : unsupported) {
                report.writeEmptyElement("unsupported-pack");
                attribute(report, "source", pack);
            }
            report.writeEmptyElement("summary");
            attribute(report, "archives", archives.size());
            attribute(report, "images", imageCount);
            attribute(report, "properties", properties);
            attribute(report, "omittedMedia", omitted);
            report.writeEndElement();
            report.writeEndDocument();
            report.close();
        } catch (XMLStreamException | TransformerException failure) {
            throw new IOException("Cannot write WZ export XML", failure);
        }
        return new Result(source, staging, null, archives.size(), imageCount, properties, omitted, unsupported, false);
    }

    private static void validateServerData(Path root) throws IOException {
        for (String category : Arrays.asList("Base", "Character", "Etc", "Item", "Map", "Mob", "Npc", "Quest", "Skill", "String")) {
            Path directory = root.resolve(category + ".wz");
            if (!Files.isDirectory(directory)) {
                throw new IOException("Required WZ category was not exported: " + category);
            }
            try (java.util.stream.Stream<Path> files = Files.walk(directory)) {
                if (!files.anyMatch(path -> Files.isRegularFile(path) && path.toString().endsWith(".img.xml"))) {
                    throw new IOException("Required WZ category contains no IMG metadata: " + category);
                }
            }
        }
        for (String required : Arrays.asList("Map.wz/Map/Map0/000000001.img.xml", "Quest.wz/QuestData/1000.img.xml", "String.wz/Map.img.xml", "String.wz/Npc.img.xml", "String.wz/Pet.img.xml", "Etc.wz/Commodity.img.xml", "Etc.wz/CashPackage.img.xml")) {
            Path file = root.resolve(required);
            if (!Files.isRegularFile(file) || !readXml(file).getTagName().equals("imgdir")) {
                throw new IOException("Required Classic server metadata is missing: " + required);
            }
        }
    }

    private static Result reuse(Path source, Path output, int archiveCount, String fingerprint, List<String> unsupported) {
        Path manifest = output.resolve(MANIFEST);
        if (!Files.isRegularFile(manifest)) {
            return null;
        }
        try {
            Element root = readXml(manifest);
            if (!FORMAT.equals(root.getAttribute("format")) || !fingerprint.equals(root.getAttribute("fingerprint"))) {
                return null;
            }
            int images = 0;
            long properties = 0, omitted = 0;
            Set<Path> expectedFiles = new HashSet<>();
            for (Element archive : childElements(root)) {
                if (!archive.getTagName().equals("archive") && !archive.getTagName().equals("pack")) {
                    continue;
                }
                for (Element image : childElements(archive)) {
                    if (!image.getTagName().equals("image")) {
                        continue;
                    }
                    Path file = output.resolve(image.getAttribute("output")).normalize();
                    if (!file.startsWith(output) || !Files.isRegularFile(file) || !file.toRealPath().startsWith(output) || !sha256(file).equals(image.getAttribute("sha256"))) {
                        return null;
                    }
                    expectedFiles.add(file);
                    properties += Long.parseLong(image.getAttribute("properties"));
                    omitted += Long.parseLong(image.getAttribute("omittedMedia"));
                    images++;
                }
            }
            try (java.util.stream.Stream<Path> files = Files.walk(output)) {
                if (files.filter(path -> Files.isRegularFile(path) && path.toString()
                                                                          .endsWith(".img.xml")).count() != expectedFiles.size()) {
                    return null;
                }
            }
            if (images == 0) {
                return null;
            }
            validateServerData(output);
            return new Result(source, output, null, archiveCount, images, properties, omitted, unsupported, true);
        } catch (IOException | RuntimeException invalidCache) {
            return null;
        }
    }

    private static Path publish(Path staging, Path output) throws IOException {
        Path backup = null;
        if (Files.exists(output)) {
            backup = output.resolveSibling(output.getFileName() + ".backup-" + System.currentTimeMillis() + "-" + java.util.UUID.randomUUID());
            Files.move(output, backup, StandardCopyOption.ATOMIC_MOVE);
        }
        try {
            Files.move(staging, output, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException failure) {
            if (backup != null) {
                try {
                    Files.move(backup, output, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException restoreFailure) {
                    failure.addSuppressed(restoreFailure);
                    throw new IOException("Could not publish XML data or restore its previous location. " + "Previous data remains in backup: " + backup, failure);
                }
            }
            throw failure;
        }
        return backup;
    }

    private static WzProperties writeImage(Transformer transformer, byte[] bytes, WzArchive.Image image, Path destination,
            Path staging, String sourceName, boolean checkDuplicates) throws IOException {
        WzProperties parser = new WzProperties(bytes, image);
        ByteArrayOutputStream serialized = new ByteArrayOutputStream();
        try {
            transformer.transform(new DOMSource(parser.read(image.name)), new StreamResult(serialized));
        } catch (IOException | TransformerException failure) {
            throw new IOException(sourceName + ": " + failure.getMessage(), failure);
        }
        byte[] xml = serialized.toByteArray();
        if (checkDuplicates && Files.exists(destination) && !Arrays.equals(xml, Files.readAllBytes(destination))) {
            throw new IOException("Conflicting WZ IMG output: " + staging.relativize(destination));
        }
        Files.createDirectories(destination.getParent());
        Files.write(destination, xml);
        readXml(destination);
        return parser;
    }

    private static void attribute(XMLStreamWriter writer, String name, Object value) throws XMLStreamException {
        writer.writeAttribute(name, String.valueOf(value));
    }

    private static String sha256(byte[] bytes) {
        return PacketIO.sha256Hex(bytes);
    }

    private static String sha256(Path file) throws IOException {
        MessageDigest hash = PacketIO.sha256();
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) != -1) {
                hash.update(buffer, 0, count);
            }
        }
        return PacketIO.hex(hash.digest());
    }

    /** Hardened DOM read of an exported XML file or the import manifest (no DTDs, no entities). */
    private static Element readXml(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            return XmlSecurity.parseDocument(input, false).getDocumentElement();
        }
    }

    private static List<Element> childElements(Element root) {
        List<Element> children = new ArrayList<>();
        for (org.w3c.dom.Node node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element) {
                children.add((Element) node);
            }
        }
        return children;
    }
}
