package kg.ecla.shadowvault.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Locale;
import kg.ecla.shadowvault.model.UnlockMethod;

/** External random material. Ownership of each read buffer passes to the caller. */
public interface UnlockFactor {
    UnlockMethod method();
    String create(byte[] material) throws IOException, InterruptedException;
    byte[] read(String reference) throws IOException, InterruptedException;

    static UnlockFactor file(Path path, Path profile) {
        return new UnlockFactor() {
            @Override public UnlockMethod method() { return UnlockMethod.KEY_FILE; }

            private Path external() throws IOException {
                var absolute = path.toAbsolutePath().normalize();
                if (absolute.getFileName() == null || !absolute.getFileName().toString()
                        .toLowerCase(Locale.ROOT).endsWith(".svkey")) throw new IOException("Choose a .svkey file.");
                var parent = absolute.getParent().toRealPath();
                if (parent.startsWith(profile.toRealPath())) throw new IOException("Choose another folder.");
                return parent.resolve(absolute.getFileName());
            }

            @Override public String create(byte[] material) throws IOException {
                Path target = external();
                var flags = java.util.Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                var attrs = target.getFileSystem().supportedFileAttributeViews().contains("posix")
                        ? new java.nio.file.attribute.FileAttribute<?>[]{
                                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))}
                        : new java.nio.file.attribute.FileAttribute<?>[0];
                try (var out = Files.newByteChannel(target, flags, attrs)) {
                    var bytes = java.nio.ByteBuffer.wrap(material);
                    while (bytes.hasRemaining()) out.write(bytes);
                }
                return "file";
            }

            @Override public byte[] read(String reference) throws IOException {
                Path source = external();
                if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid key file.");
                try (var in = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS)) {
                    byte[] value = in.readNBytes(33);
                    if (value.length == 32) return value;
                    Arrays.fill(value, (byte) 0);
                    throw new IOException("Invalid key file.");
                }
            }
        };
    }
}
