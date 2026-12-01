package app.folderenhancer.android;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import android.util.Log;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.lang.ref.WeakReference;
import java.util.concurrent.ConcurrentHashMap;
import kotlin.jvm.functions.Function0;

public final class CoverHooks {
    private static final Set<String> KNOWN = ConcurrentHashMap.newKeySet();
    private static final Set<String> BACKGROUND_STATES = ConcurrentHashMap.newKeySet();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<LiveArtwork> LIVE_ART = new ArrayList<>();
    private static final WeakHashMap<View, WeakReference<Object>> NATIVE_VIEWS = new WeakHashMap<>();
    private static Object renderSignal;
    private static int revision;

    private CoverHooks() {}

    public static void bindHost(Activity activity) {
        FolderMenu.bindHost(activity);
    }

    static Set<String> knownFolders() {
        return new HashSet<>(KNOWN);
    }

    public static void rememberMenu(Object header, String uri, String name, List<?> actions) {
        String key = CoverKey.of(uri);
        if (key == null) {
            Log.d("FolderEnhancer", "folder menu URI format unrecognized");
            return;
        }
        KNOWN.add(key);
        FolderMenu.remember(header, key, name, actions.size());
    }

    public static Function0<?> presentMenu(Object header, Function0<?> dismiss) {
        return FolderMenu.present(header, dismiss);
    }

    public static synchronized void trackArtwork(Context context, String uri, Object request, String fallback) {
        String key = CoverKey.of(uri);
        if (key == null) return;
        KNOWN.add(key);
        LIVE_ART.removeIf(item -> item.request.get() == null);
        LIVE_ART.add(new LiveArtwork(context.getApplicationContext(), key, request, fallback));
    }

    public static synchronized String liveArtwork(Object request) {
        LiveArtwork artwork = findArtwork(request);
        if (artwork == null) return stockArtwork(request);
        if (renderSignal == null) renderSignal = createSignal();
        observeSignal(renderSignal);
        if (artwork.revision != revision) {
            Uri local = coverByKey(artwork.context, artwork.key, null);
            artwork.resolved = local == null ? artwork.fallback : local.toString();
            artwork.revision = revision;
        }
        return artwork.resolved;
    }

    private static LiveArtwork findArtwork(Object request) {
        if (request == null) return null;
        for (int index = LIVE_ART.size() - 1; index >= 0; index--) {
            LiveArtwork artwork = LIVE_ART.get(index);
            if (artwork.request.get() == request) return artwork;
        }
        return null;
    }

    public static synchronized void bindArtworkView(View view, Object model) {
        if (findArtwork(artworkRequest(model)) == null) NATIVE_VIEWS.remove(view);
        else NATIVE_VIEWS.put(view, new WeakReference<>(model));
    }

    static void appearanceChanged() {
        MAIN.post(() -> {
            FolderSurface.refresh();
            synchronized (CoverHooks.class) {
                revision++;
                if (renderSignal != null) writeSignal(renderSignal, revision);
                for (View view : new ArrayList<>(NATIVE_VIEWS.keySet())) {
                    WeakReference<Object> reference = NATIVE_VIEWS.get(view);
                    Object model = reference == null ? null : reference.get();
                    if (view != null && view.isAttachedToWindow() && model != null) rebindArtworkView(view, model);
                }
            }
        });
        LibraryRefresh.coversChanged();
    }

    public static synchronized long folderScaffoldColor(View view, long original) {
        if (view == null || Looper.myLooper() != Looper.getMainLooper()) return original;
        Boolean themed = FolderSurface.isThemed(view);
        if (themed == null) return original;
        if (themed) backgroundState("scaffold opened for gradient");
        if (renderSignal == null) renderSignal = createSignal();
        observeSignal(renderSignal);
        // Compose packs sRGB transparent black as zero.
        return themed ? 0L : original;
    }

    public static void bindFolderPage(View view, String uri) {
        if (uri == null) {
            backgroundState("folder route missing");
            return;
        }
        if (uri.startsWith("spotify::user:")) uri = "spotify:" + uri.substring("spotify::".length());
        int query = uri.indexOf('?');
        String key = CoverKey.of(query < 0 ? uri : uri.substring(0, query));
        if (key == null) {
            backgroundState("folder route format unrecognized");
            return;
        }
        backgroundState("folder route matched");
        FolderSurface.bind(view, key);
    }

    static void backgroundState(String state) {
        if (BACKGROUND_STATES.add(state)) Log.i("FolderEnhancer", "background: " + state);
    }

    // These bridges are linked to the verified Spotify build when Morphe applies the patch.
    static Object createSignal() { return new Object[]{new Object(), new Object()}; }
    static void observeSignal(Object state) {}
    static void writeSignal(Object state, int revision) {}
    static String stockArtwork(Object request) { return null; }
    static Object artworkRequest(Object model) { return null; }
    static void rebindArtworkView(View view, Object model) {}

    private static final class LiveArtwork {
        final Context context;
        final String key;
        final WeakReference<Object> request;
        final String fallback;
        String resolved;
        int revision = -1;

        LiveArtwork(Context context, String key, Object request, String fallback) {
            this.context = context;
            this.key = key;
            this.request = new WeakReference<>(request);
            this.fallback = fallback;
        }
    }

    public static synchronized Uri cover(Context context, String folderId, Uri original) {
        String key = CoverKey.of(folderId);
        if (key == null) return original;
        KNOWN.add(key);
        return coverByKey(context, key, original);
    }

    private static Uri coverByKey(Context context, String key, Uri original) {
        try {
            CoverArchive.Entry cover = CoverStore.get(context).forFolder(key);
            File cache = new File(context.getCacheDir(), "folder-covers");
            if (cover == null) {
                trim(cache, key, null);
                return original;
            }
            if (!cache.isDirectory() && !cache.mkdirs()) return original;
            String filename = key + "-" + CoverKey.hash(cover.image) + ".webp";
            File file = new File(cache, filename);
            if (!file.isFile()) {
                AtomicFile atomic = new AtomicFile(file);
                FileOutputStream output = atomic.startWrite();
                try {
                    output.write(cover.image);
                    atomic.finishWrite(output);
                } catch (IOException failure) {
                    atomic.failWrite(output);
                    throw failure;
                }
                trim(cache, key, filename);
            }
            return Uri.fromFile(file);
        } catch (IOException | RuntimeException unavailable) {
            return original;
        }
    }

    private static void trim(File cache, String key, String keep) {
        File[] old = cache.listFiles((dir, name) -> name.startsWith(key + "-") && !name.equals(keep));
        if (old != null) {
            for (File file : old) file.delete();
        }
    }
}
