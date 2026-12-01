package app.folderenhancer.android;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

public final class CoverArchiveTest {
    private static final byte[] RED = {1, 2, 3};
    private static final byte[] BLUE = {4, 5, 6};
    private static final String A = CoverKey.of("spotify:user:unit:folder:aaaaBBBBccccDDDD");
    private static final String B = CoverKey.of("spotify:user:unit:folder:eeeeFFFF11112222");
    private static final String C = CoverKey.of("spotify:user:other:folder:aaaaBBBBccccDDDD");

    public static void main(String[] args) throws Exception {
        Path temporary = Files.createTempFile("folder-archive-test-", ".zip");
        try {
            check(A.equals(CoverKey.of("spotify:user:unit:folder:aaaabbbbccccdddd")), "hex case");
            check(!A.equals(B) && !A.equals(C), "folder and account identity");
            check(CoverKey.of("spotify:playlist:aaaaBBBBccccDDDD") == null, "playlist rejected");
            try (OutputStream stream = Files.newOutputStream(temporary)) {
                CoverArchive.write(stream, List.of(
                        new CoverArchive.Entry(A, "Mesma pasta 🎵", RED),
                        new CoverArchive.Entry(B, "Mesma pasta 🎵", BLUE)));
            }
            byte[] valid = Files.readAllBytes(temporary);
            List<CoverArchive.Entry> accepted = CoverArchive.read(temporary.toFile(), CoverArchiveTest::image);
            check(accepted.size() == 2 && accepted.get(0).key.equals(A) && accepted.get(1).key.equals(B)
                    && accepted.get(0).name.equals("Mesma pasta 🎵")
                    && Arrays.equals(accepted.get(0).image, RED) && Arrays.equals(accepted.get(1).image, BLUE),
                    "round trip distinguishes namesakes");
            byte[] link = valid.clone();
            int central = signature(link, new byte[]{0x50, 0x4b, 1, 2});
            link[central + 5] = 3;
            link[central + 41] = (byte) 0xa0;
            Files.write(temporary, link);
            reject(temporary.toFile(), "Unix link");
            byte[] crc = valid.clone();
            crc[central + 16] ^= 1;
            Files.write(temporary, crc);
            reject(temporary.toFile(), "incorrect CRC");
            Files.write(temporary, Arrays.copyOf(valid, valid.length - 10));
            reject(temporary.toFile(), "truncated ZIP");

            malformed(temporary, manifest(A), "../" + A + ".webp", RED);
            reject(temporary.toFile(), "path traversal");
            malformed(temporary, manifest(A), "/" + path(A), RED);
            reject(temporary.toFile(), "absolute path");
            malformed(temporary, manifest(A), path(B), RED);
            reject(temporary.toFile(), "cover without a matching manifest record");
            malformed(temporary, manifest(A), path(A), new byte[]{9});
            reject(temporary.toFile(), "image validator rejects invalid payload");
            malformed(temporary, manifest(A), path(A), new byte[CoverArchive.MAX_COVER + 1]);
            reject(temporary.toFile(), "oversized cover");
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(temporary))) {
                entry(zip, "manifest.json", manifest(A, A));
                entry(zip, path(A), RED);
                entry(zip, path(B), BLUE);
            }
            reject(temporary.toFile(), "duplicate folder IDs");
            byte[] duplicate = valid.clone();
            replaceSameLength(duplicate, path(B), path(A));
            Files.write(temporary, duplicate);
            reject(temporary.toFile(), "duplicate ZIP names");
            String json = new String(manifest(A), StandardCharsets.UTF_8);
            byte[] repeated = ("{\"schemaVersion\":1," + json.substring(1)).getBytes(StandardCharsets.UTF_8);
            malformed(temporary, repeated, path(A), RED);
            reject(temporary.toFile(), "duplicate manifest field");
            malformed(temporary, (json + "{}").getBytes(StandardCharsets.UTF_8), path(A), RED);
            reject(temporary.toFile(), "trailing manifest content");
            System.out.println("PASS: folder identity, round trip, and twelve rejection cases.");
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static byte[] manifest(String... keys) throws Exception {
        JSONArray rows = new JSONArray();
        for (String key : keys) rows.put(new JSONObject().put("folderId", key).put("cover", path(key)));
        return new JSONObject().put("schemaVersion", 1).put("idScope", CoverKey.SCOPE)
                .put("entries", rows).toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String path(String key) {
        return "covers/" + key + ".webp";
    }

    private static void malformed(Path archive, byte[] manifest, String filename, byte[] cover) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            entry(zip, "manifest.json", manifest);
            entry(zip, filename, cover);
        }
    }

    private static void entry(ZipOutputStream zip, String filename, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(filename));
        zip.write(bytes);
        zip.closeEntry();
    }

    private static void image(byte[] bytes) throws IOException {
        if (!Arrays.equals(bytes, RED) && !Arrays.equals(bytes, BLUE)) throw new IOException("Bad test image.");
    }

    private static void reject(File file, String label) throws IOException {
        try {
            CoverArchive.read(file, CoverArchiveTest::image);
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("Accepted " + label);
    }

    private static int signature(byte[] data, byte[] prefix) {
        for (int i = 0; i <= data.length - prefix.length; i++) {
            if (Arrays.equals(data, i, i + prefix.length, prefix, 0, prefix.length)) return i;
        }
        throw new AssertionError("Test fixture signature missing");
    }

    private static void replaceSameLength(byte[] archive, String from, String to) {
        byte[] old = from.getBytes(StandardCharsets.US_ASCII);
        byte[] next = to.getBytes(StandardCharsets.US_ASCII);
        int changes = 0;
        for (int i = 0; i <= archive.length - old.length; i++) {
            if (Arrays.equals(archive, i, i + old.length, old, 0, old.length)) {
                System.arraycopy(next, 0, archive, i, next.length);
                changes++;
            }
        }
        check(changes == 2, "fixture path replacement");
    }

    private static void check(boolean result, String label) {
        if (!result) throw new AssertionError(label);
    }
}
