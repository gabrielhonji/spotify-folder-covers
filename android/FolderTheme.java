package app.folderenhancer.android;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import java.util.Locale;

final class FolderTheme {
    static final String DEFAULT = "stock";
    static final String AUTO = "auto";
    static final String[] PALETTE = {"#845EC2", "#3184A0", "#268265", "#C06B48", "#AE517B"};

    private FolderTheme() {}

    static String normalize(String value) {
        if (value == null) return DEFAULT;
        if (value.equals(DEFAULT) || value.equals(AUTO)) return value;
        String hex = value.trim();
        if (!hex.startsWith("#")) hex = "#" + hex;
        return hex.matches("#[0-9a-fA-F]{6}") ? hex.toUpperCase(Locale.ROOT) : null;
    }

    static GradientDrawable gradient(String theme, byte[] cover) {
        if (!AUTO.equals(theme) || cover == null) return preview(theme, null);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 8;
        Bitmap bitmap = BitmapFactory.decodeByteArray(cover, 0, cover.length, options);
        try {
            return preview(theme, bitmap);
        } finally {
            if (bitmap != null) bitmap.recycle();
        }
    }

    static GradientDrawable preview(String theme, Bitmap cover) {
        if (DEFAULT.equals(theme) || (AUTO.equals(theme) && cover == null)) return null;
        int color = AUTO.equals(theme) ? sample(cover) : Color.parseColor(theme);
        int top = Color.rgb((int) (Color.red(color) * .42), (int) (Color.green(color) * .42),
                (int) (Color.blue(color) * .42));
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{top, 0xff121212});
    }

    private static int sample(Bitmap bitmap) {
        float[] hsv = new float[3];
        float total = 0, red = 0, green = 0, blue = 0;
        for (int y = 0; y < bitmap.getHeight(); y += Math.max(1, bitmap.getHeight() / 16)) {
            for (int x = 0; x < bitmap.getWidth(); x += Math.max(1, bitmap.getWidth() / 16)) {
                int pixel = bitmap.getPixel(x, y);
                Color.colorToHSV(pixel, hsv);
                float weight = (Color.alpha(pixel) / 255f) * (.2f + hsv[1]) * (.2f + hsv[2]);
                red += Color.red(pixel) * weight;
                green += Color.green(pixel) * weight;
                blue += Color.blue(pixel) * weight;
                total += weight;
            }
        }
        if (total == 0) return 0xff484848;
        return Color.rgb(Math.round(red / total), Math.round(green / total), Math.round(blue / total));
    }
}
