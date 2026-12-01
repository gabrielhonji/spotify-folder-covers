package app.folderenhancer.android;

import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.View;
import android.view.ViewParent;
import java.util.WeakHashMap;

final class FolderSurface {
    private static final WeakHashMap<View, FolderSurface> BOUND = new WeakHashMap<>();
    private final String key;
    private final Drawable stock;
    private boolean themed;

    private FolderSurface(String key, Drawable stock) {
        this.key = key;
        this.stock = stock;
    }

    static void bind(View view, String key) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            view.post(() -> bind(view, key));
            return;
        }
        if (BOUND.containsKey(view)) return;
        FolderSurface surface = new FolderSurface(key, view.getBackground());
        BOUND.put(view, surface);
        surface.apply(view);
    }

    static void refresh() {
        BOUND.forEach((view, surface) -> {
            if (view.isAttachedToWindow()) surface.apply(view);
        });
    }

    static Boolean isThemed(View view) {
        for (View current = view; current != null;) {
            FolderSurface surface = BOUND.get(current);
            if (surface != null) return surface.themed;
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return null;
    }

    private void apply(View view) {
        try {
            CoverStore store = CoverStore.get(view.getContext());
            String theme = store.theme(key);
            CoverArchive.Entry image = FolderTheme.AUTO.equals(theme) ? store.find(key) : null;
            Drawable gradient = FolderTheme.gradient(theme, image == null ? null : image.image);
            Drawable current = view.getBackground();
            Drawable next = gradient == null ? stock : gradient;
            if (current != next) view.setBackground(next);
            themed = gradient != null;
            CoverHooks.backgroundState(themed ? "gradient applied" : "stock surface retained");
        } catch (RuntimeException unavailable) {
            android.util.Log.w("FolderEnhancer", "Could not apply folder background.");
        }
    }
}
