package app.folderenhancer.android;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

final class CoverArchive {
    static final int MAX_ARCHIVE = 50 * 1024 * 1024;
    static final int MAX_IMAGES = 45 * 1024 * 1024;
    static final int MAX_COVER = 1200 * 1024;
    static final int MAX_COVERS = 256;
    static final int MAX_NAME = 200;
    private static final int MAX_MANIFEST = 512 * 1024;
    private static final String MANIFEST = "manifest.json";

    private CoverArchive() {}

    interface ImageValidator {
        void validate(byte[] bytes) throws IOException;
    }

    static final class Entry {
        final String key;
        final String name;
        final byte[] image;

        Entry(String key, String name, byte[] image) {
            if (!CoverKey.valid(key) || name == null || name.length() > MAX_NAME
                    || image == null || image.length < 1 || image.length > MAX_COVER) {
                throw new IllegalArgumentException("Invalid cover entry.");
            }
            this.key = key;
            this.name = name;
            this.image = image;
        }
    }

    static void write(OutputStream destination, List<Entry> covers) throws IOException {
        writeBackup(destination, new Backup(covers, java.util.Collections.emptyMap()));
    }

    static final class Backup {
        final List<Entry> covers;
        final Map<String, String> backgrounds;

        Backup(List<Entry> covers, Map<String, String> backgrounds) {
            this.covers = covers;
            this.backgrounds = backgrounds;
        }
    }

    static boolean validBackground(String value) {
        return value != null && value.matches("auto|stock|#[A-F0-9]{6}");
    }

    static void writeBackup(OutputStream destination, Backup backup) throws IOException {
        List<Entry> covers = backup.covers;
        if (covers.size() > MAX_COVERS) throw invalid();
        if (backup.backgrounds.size() > MAX_COVERS) throw invalid();
        JSONArray entries = new JSONArray();
        Map<String, byte[]> images = new LinkedHashMap<>();
        int expanded = 0;
        byte[] manifest;
        try {
            for (Entry entry : covers) {
                String path = path(entry.key);
                expanded += entry.image.length;
                if (expanded > MAX_IMAGES || images.put(path, entry.image) != null) throw invalid();
                entries.put(new JSONObject().put("folderId", entry.key)
                        .put("name", entry.name).put("cover", path));
            }
            JSONObject data = new JSONObject().put("schemaVersion", backup.backgrounds.isEmpty() ? 1 : 2)
                    .put("idScope", CoverKey.SCOPE).put("entries", entries);
            if (!backup.backgrounds.isEmpty()) {
                JSONArray backgrounds = new JSONArray();
                for (Map.Entry<String, String> theme : backup.backgrounds.entrySet()) {
                    if (!CoverKey.valid(theme.getKey()) || !validBackground(theme.getValue())) throw invalid();
                    backgrounds.put(new JSONObject().put("folderId", theme.getKey()).put("background", theme.getValue()));
                }
                data.put("backgrounds", backgrounds);
            }
            manifest = data.toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException wrongFormat) {
            throw new IOException("Could not encode cover manifest.", wrongFormat);
        }
        if (manifest.length > MAX_MANIFEST) throw invalid();

        try (ZipOutputStream zip = new ZipOutputStream(destination, StandardCharsets.UTF_8)) {
            writeEntry(zip, MANIFEST, manifest);
            for (Map.Entry<String, byte[]> image : images.entrySet()) {
                writeEntry(zip, image.getKey(), image.getValue());
            }
        }
    }

    static List<Entry> read(File archive, ImageValidator validator) throws IOException {
        return readBackup(archive, validator).covers;
    }

    static Backup readBackup(File archive, ImageValidator validator) throws IOException {
        if (archive.length() > MAX_ARCHIVE) throw invalid();
        ZipDirectory.checkFiles(archive);
        try (ZipFile zip = new ZipFile(archive, StandardCharsets.UTF_8)) {
            Map<String, ZipEntry> files = new LinkedHashMap<>();
            long expanded = 0;
            for (Enumeration<? extends ZipEntry> items = zip.entries(); items.hasMoreElements(); ) {
                ZipEntry file = items.nextElement();
                String filename = file.getName();
                boolean manifest = MANIFEST.equals(filename);
                if (!manifest && !filename.matches("covers/[a-f0-9]{64}\\.webp")) throw invalid();
                if (file.isDirectory() || file.getSize() <= 0
                        || file.getSize() > (manifest ? MAX_MANIFEST : MAX_COVER)
                        || file.getCompressedSize() < 0 || file.getCompressedSize() > MAX_ARCHIVE
                        || files.put(filename, file) != null || files.size() > MAX_COVERS + 1) {
                    throw invalid();
                }
                expanded += file.getSize();
            }
            ZipEntry manifest = files.remove(MANIFEST);
            if (manifest == null || expanded - manifest.getSize() > MAX_IMAGES) throw invalid();
            byte[] json = readEntry(zip, manifest, MAX_MANIFEST);
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(json)).toString();
            if (text.indexOf(0) >= 0) throw invalid();
            JSONTokener tokens = new JSONTokener(text);
            JSONObject data = readObject(tokens, true);
            if (tokens.nextClean() != 0) throw invalid();
            int version = data.getInt("schemaVersion");
            if ((version != 1 && version != 2) || data.has("backgrounds") != (version == 2)
                    || !CoverKey.SCOPE.equals(data.get("idScope"))) throw invalid();
            Map<String, String> backgrounds = new LinkedHashMap<>();
            if (version == 2) {
                JSONArray themes = data.getJSONArray("backgrounds");
                for (int i = 0; i < themes.length(); i++) {
                    JSONObject theme = themes.getJSONObject(i);
                    String key = theme.getString("folderId");
                    String value = theme.getString("background");
                    if (theme.length() != 2 || !CoverKey.valid(key) || !validBackground(value)
                            || backgrounds.put(key, value) != null) throw invalid();
                }
            }
            JSONArray records = data.getJSONArray("entries");
            if (records.length() != files.size()) throw invalid();

            List<Entry> covers = new ArrayList<>();
            for (int i = 0; i < records.length(); i++) {
                JSONObject record = records.getJSONObject(i);
                Object rawKey = record.get("folderId");
                Object rawName = record.has("name") ? record.get("name") : "";
                if (!(rawKey instanceof String) || !CoverKey.valid((String) rawKey)
                        || !(rawName instanceof String) || ((String) rawName).length() > MAX_NAME) {
                    throw invalid();
                }
                String key = (String) rawKey;
                String path = path(key);
                if (record.has("background") || !path.equals(record.get("cover"))) throw invalid();
                ZipEntry image = files.remove(path);
                if (image == null) throw invalid();
                byte[] bytes = readEntry(zip, image, MAX_COVER);
                validator.validate(bytes);
                covers.add(new Entry(key, (String) rawName, bytes));
            }
            return new Backup(covers, backgrounds);
        } catch (JSONException | IllegalArgumentException wrongFormat) {
            throw new IOException("Invalid folder cover archive.", wrongFormat);
        }
    }

    private static JSONObject readObject(JSONTokener tokens, boolean root) throws JSONException, IOException {
        if (tokens.nextClean() != '{') throw invalid();
        JSONObject object = new JSONObject();
        Set<String> fields = new HashSet<>();
        for (char next = tokens.nextClean(); ; next = tokens.nextClean()) {
            if (next != '"') throw invalid();
            String field = tokens.nextString('"');
            if (!fields.add(field) || tokens.nextClean() != ':') throw invalid();
            char value = tokens.nextClean();
            if (root && ("entries".equals(field) || "backgrounds".equals(field)) && value == '[') {
                JSONArray entries = new JSONArray();
                char element = tokens.nextClean();
                if (element != ']') {
                    tokens.back();
                    do {
                        if (entries.length() >= MAX_COVERS) throw invalid();
                        entries.put(readObject(tokens, false));
                        element = tokens.nextClean();
                    } while (element == ',');
                    if (element != ']') throw invalid();
                }
                object.put(field, entries);
            } else if (root && "schemaVersion".equals(field) && (value == '1' || value == '2')) {
                object.put(field, value - '0');
            } else if (value == '"' && (root ? "idScope".equals(field)
                    : "folderId".equals(field) || "name".equals(field) || "cover".equals(field)
                            || "background".equals(field))) {
                object.put(field, tokens.nextString('"'));
            } else {
                throw invalid();
            }
            char delimiter = tokens.nextClean();
            if (delimiter == '}') return object;
            if (delimiter != ',') throw invalid();
        }
    }

    private static String path(String key) {
        return "covers/" + key + ".webp";
    }

    private static byte[] readEntry(ZipFile zip, ZipEntry entry, int limit) throws IOException {
        try (InputStream stream = zip.getInputStream(entry)) {
            byte[] bytes = readBytes(stream, limit);
            CRC32 crc = new CRC32();
            crc.update(bytes);
            if (bytes.length != entry.getSize() || crc.getValue() != entry.getCrc()) throw invalid();
            return bytes;
        }
    }

    private static void writeEntry(ZipOutputStream zip, String path, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(bytes);
        zip.closeEntry();
    }

    static byte[] readBytes(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        copy(input, data, limit);
        return data.toByteArray();
    }

    static void copy(InputStream input, OutputStream output, int limit) throws IOException {
        byte[] buffer = new byte[8192];
        int total = 0;
        for (int read; (read = input.read(buffer)) != -1; ) {
            total += read;
            if (total > limit) throw new IOException("The file exceeds the size limit.");
            output.write(buffer, 0, read);
        }
    }

    static IOException invalid() {
        return new IOException("Invalid folder cover archive.");
    }
}
