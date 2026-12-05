// Credits: NagasakiGG
package provider.wz;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * PKG1 directory traversal and bounded version inference; never modifies the archive.
 */
final class WzArchive {

    static final class Image {

        final String path;
        final String name;
        final int offset;
        final int size;

        Image(String path, String name, int offset, int size) {
            this.path = path;
            this.name = name;
            this.offset = offset;
            this.size = size;
        }
    }

    final int version;
    final List<Image> images;

    private WzArchive(int version, List<Image> images) {
        this.version = version;
        this.images = images;
    }

    static WzArchive open(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            return read(new WzInput.PagedFileSource(channel));
        }
    }

    static byte[] readImage(Path file, Image image) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            return WzInput.readChannelRange(channel, image.offset, image.size);
        }
    }

    static WzArchive read(byte[] bytes) throws IOException {
        return read(new WzInput.ArraySource(bytes));
    }

    private static WzArchive read(WzInput.Source source) throws IOException {
        int totalLength = source.length();
        if (totalLength < 18 || source.readByte(0) != 'P' || source.readByte(1) != 'K' || source.readByte(2) != 'G' || source.readByte(3) != '1') {
            throw new IOException("Not a supported PKG1 WZ archive");
        }
        WzInput header = new WzInput(source, 12, 0, totalLength);
        long headerSize = header.u32();
        if (headerSize < 16 || headerSize + 2 >= totalLength) {
            throw new IOException("Invalid WZ header size");
        }
        header.position = (int) headerSize;
        int encodedVersion = header.u16();
        if (encodedVersion > 255) {
            throw new IOException("Headerless modern WZ variant is not supported");
        }
        WzArchive candidate = null;
        boolean emptyCandidate = false;
        for (int version = 0; version <= 9999; version++) {
            int hash = versionHash(version);
            if (encodedVersion(hash) != encodedVersion) {
                continue;
            }
            List<Image> images;
            try {
                images = directory(source, (int) headerSize + 2, (int) headerSize, hash, "", new HashSet<Integer>(), 0);
                for (int index = 0; index < Math.min(32, images.size()); index++) {
                    Image image = images.get(index);
                    WzInput input = new WzInput(source, image.offset, image.offset, image.offset + image.size);
                    if (!input.stringBlock(image.offset).equals("Property") || input.u16() != 0) {
                        throw new IOException("IMG Property signature mismatch");
                    }
                    input.count();
                }
            } catch (IOException invalidCandidate) {
                continue;
            }
            if (images.isEmpty()) {
                emptyCandidate = true;
                continue;
            }
            if (candidate != null) {
                throw new IOException("Ambiguous WZ version candidates");
            }
            candidate = new WzArchive(version, images);
        }
        if (candidate != null) {
            return candidate;
        }
        if (emptyCandidate) {
            return new WzArchive(-1, new ArrayList<Image>());
        }
        throw new IOException("No supported WZ version 0..9999 matches directory offsets and IMG headers");
    }

    private static List<Image> directory(WzInput.Source source, int position, int headerSize, int hash, String parent, Set<Integer> visited, int depth) throws IOException {
        if (depth > WzInput.MAX_DEPTH || !visited.add(position)) {
            throw new IOException("WZ directory depth/cycle limit");
        }
        int totalLength = source.length();
        WzInput input = new WzInput(source, position, 0, totalLength);
        List<Image> directories = new ArrayList<>();
        List<Image> images = new ArrayList<>();
        int count = input.count();
        for (int index = 0; index < count; index++) {
            int type = input.u8();
            if (type == 1) {
                input.skip(10);
                continue;
            }
            String name;
            if (type == 2) {
                long nameOffset = (long) headerSize + input.i32();
                if (nameOffset < 0 || nameOffset >= totalLength) {
                    throw new IOException("Invalid WZ directory name reference");
                }
                WzInput names = new WzInput(source, (int) nameOffset, 0, totalLength);
                type = names.u8();
                name = names.string();
            } else if (type == 3 || type == 4) {
                name = input.string();
            } else {
                throw new IOException("Unknown WZ directory entry: " + type);
            }
            if (type != 3 && type != 4) {
                throw new IOException("Invalid referenced WZ directory type");
            }
            WzInput.safeName(name);
            int size = input.compact();
            // Original checksum, not an alternative to source SHA-256.
            input.compact();
            int offsetPosition = input.position;
            long offset = decodeOffset(offsetPosition, input.i32(), headerSize, hash);
            if (size < 0 || offset > totalLength || offset + size > totalLength) {
                throw new IOException("Invalid WZ directory range: " + name);
            }
            Image entry = new Image(parent + name, name, (int) offset, size);
            if (type == 3) {
                directories.add(entry);
            } else {
                images.add(entry);
            }
        }
        for (Image directory : directories) {
            images.addAll(directory(source, directory.offset, headerSize, hash, directory.path + "/", visited, depth + 1));
        }
        if (images.size() > WzInput.MAX_COUNT) {
            throw new IOException("WZ archive image count limit");
        }
        return images;
    }

    private static int versionHash(int version) {
        int hash = 0;
        for (char digit : Integer.toString(version).toCharArray()) {
            hash = hash * 32 + digit + 1;
        }
        return hash;
    }

    private static int encodedVersion(int hash) {
        return ~(hash ^ (hash >>> 8) ^ (hash >>> 16) ^ (hash >>> 24)) & 255;
    }

    private static long decodeOffset(int position, int encrypted, int headerSize, int hash) {
        int value = (~(position - headerSize)) * hash - 0x581c3f6d;
        value = Integer.rotateLeft(value, value & 31);
        return ((value ^ encrypted) + 2L * headerSize) & 0xffffffffL;
    }
}
