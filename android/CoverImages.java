package app.folderenhancer.android;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.util.Size;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

final class CoverImages {
    static final int MAX_SIDE = 512;
    private static final int MAX_INPUT = 25 * 1024 * 1024;

    private CoverImages() {}

    static byte[] choose(ContentResolver resolver, Uri uri) throws IOException {
        if (Build.VERSION.SDK_INT < 28) throw new IOException("Android 9 or later is required.");
        byte[] input;
        try (InputStream stream = resolver.openInputStream(uri)) {
            if (stream == null) throw new IOException("Could not read the image.");
            input = CoverArchive.readBytes(stream, MAX_INPUT);
        }
        Bitmap bitmap = ImageDecoder.decodeBitmap(
                ImageDecoder.createSource(ByteBuffer.wrap(input)), (decoder, info, source) -> {
                    String mime = info.getMimeType();
                    if (!"image/jpeg".equals(mime) && !"image/png".equals(mime)
                            && !"image/webp".equals(mime)) {
                        throw new IllegalArgumentException("Choose a JPG, PNG or WebP image.");
                    }
                    Size size = info.getSize();
                    int width = size.getWidth();
                    int height = size.getHeight();
                    if (width < 1 || height < 1 || Math.max(width, height) > 32768
                            || (long) width * height > 100_000_000L) {
                        throw new IllegalArgumentException("The image dimensions are too large.");
                    }
                    double scale = Math.min(1, MAX_SIDE / (double) Math.min(width, height));
                    width = Math.max(1, (int) Math.round(width * scale));
                    height = Math.max(1, (int) Math.round(height * scale));
                    int side = Math.min(width, height);
                    int left = (width - side) / 2;
                    int top = (height - side) / 2;
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    decoder.setTargetSize(width, height);
                    decoder.setCrop(new Rect(left, top, left + side, top + side));
                });
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            Bitmap.CompressFormat format = Build.VERSION.SDK_INT >= 30
                    ? Bitmap.CompressFormat.WEBP_LOSSLESS : Bitmap.CompressFormat.WEBP;
            if (!bitmap.compress(format, 100, output) || output.size() > CoverArchive.MAX_COVER) {
                throw new IOException("Could not encode the cover.");
            }
            return output.toByteArray();
        } finally {
            bitmap.recycle();
        }
    }

    static void validate(byte[] bytes) throws IOException {
        if (Build.VERSION.SDK_INT < 28) throw new IOException("Android 9 or later is required.");
        try {
            Bitmap image = ImageDecoder.decodeBitmap(
                    ImageDecoder.createSource(ByteBuffer.wrap(bytes)), (decoder, info, source) -> {
                        Size size = info.getSize();
                        if (!"image/webp".equals(info.getMimeType()) || info.isAnimated()
                                || size.getWidth() != size.getHeight() || size.getWidth() < 1
                                || size.getWidth() > MAX_SIDE) {
                            throw new IllegalArgumentException("Invalid WebP cover.");
                        }
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    });
            image.recycle();
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid WebP cover.", invalid);
        }
    }
}
