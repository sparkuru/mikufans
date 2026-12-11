package im.majo.mikufans.g0probe;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;

public final class CachePathTest {
    public static void main(String[] args) throws Exception {
        Path tempParent = Paths.get(args[0]);
        Path fixture = Files.createTempDirectory(tempParent, "cache-path-fixture-");
        try {
            Path download = Files.createDirectories(fixture.resolve("download"));
            Path entry = Files.createDirectories(download.resolve("sample"));
            Path nested = Files.createDirectories(entry.resolve("nested"));
            Path media = Files.createFile(nested.resolve("track.m4s"));
            Path outside = Files.createDirectories(fixture.resolve("outside"));
            Path outsideFile = Files.createFile(outside.resolve("private.m4s"));
            Path linkFile = Files.createSymbolicLink(entry.resolve("linked.m4s"), outsideFile);
            Path linkDirectory = Files.createSymbolicLink(entry.resolve("linked-dir"), outside);
            Path linkedRoot = Files.createSymbolicLink(fixture.resolve("linked-download"), outside);
            Method check = CacheProbe.class.getDeclaredMethod("insideWithoutLinks", File.class, File.class);
            check.setAccessible(true);
            require(run(check, download, fixture), "application download directory rejected");
            require(!run(check, linkedRoot, fixture), "symlinked download root accepted");
            require(run(check, entry, download), "selected entry rejected");
            require(run(check, media, entry), "nested selected media rejected");
            require(!run(check, entry, entry), "root accepted as an entry");
            require(!run(check, outsideFile, entry), "outside media accepted");
            require(!run(check, linkFile, entry), "symlinked media accepted");
            require(!run(check, linkDirectory.resolve("private.m4s"), entry),
                    "symlinked directory accepted");
            require(!run(check, entry.resolve("../../outside/private.m4s"), entry),
                    "parent traversal accepted");
            System.out.println("PASS: selected cache path accepted; sibling, parent and symlink escapes rejected");
        } finally {
            try (var paths = Files.walk(fixture)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static boolean run(Method method, Path candidate, Path root) throws Exception {
        return (boolean) method.invoke(null, candidate.toFile(), root.toFile());
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
