package app.folderenhancer.android;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CoverKey {
    static final String SCOPE = "spotify-android-folder-uri-sha256";
    private static final Pattern FOLDER = Pattern.compile("(spotify:user:[^:\\s]+:folder:)([a-fA-F0-9]{16})");
    private static final Pattern KEY = Pattern.compile("[a-f0-9]{64}");
    private static final String HEX = "0123456789abcdef";

    private CoverKey() {}

    static String of(String uri) {
        if (uri == null || uri.length() > 1024) return null;
        Matcher match = FOLDER.matcher(uri);
        if (!match.matches()) return null;
        String canonical = match.group(1) + match.group(2).toLowerCase(Locale.ROOT);
        return hash(canonical.getBytes(StandardCharsets.UTF_8));
    }

    static boolean valid(String key) {
        return key != null && KEY.matcher(key).matches();
    }

    static String hash(byte[] bytes) {
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte digit : digest) {
            hex.append(HEX.charAt((digit & 0xff) >>> 4));
            hex.append(HEX.charAt(digit & 0xf));
        }
        return hex.toString();
    }
}
