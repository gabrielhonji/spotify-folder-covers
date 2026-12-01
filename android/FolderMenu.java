package app.folderenhancer.android;

import android.app.Activity;
import android.app.Application;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.lang.ref.WeakReference;
import java.util.List;
import kotlin.jvm.functions.Function0;

final class FolderMenu {
    private static final String TAG = "FolderEnhancer";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static WeakReference<Object> pendingHeader = new WeakReference<>(null);
    private static volatile FolderMenu pending;
    private static WeakReference<Activity> host = new WeakReference<>(null);
    private static boolean registered;
    private static View shortcut;
    private static FolderMenu active;

    private final String key;
    private final String name;
    private final int nativeRows;
    private Function0<?> dismiss;
    private Function0<?> wrappedDismiss;
    private boolean scheduled;
    private volatile boolean dismissed;

    private FolderMenu(String key, String name, int nativeRows) {
        this.key = key;
        this.name = name;
        this.nativeRows = nativeRows;
    }

    static synchronized void remember(Object header, String key, String name, int nativeRows) {
        // Spotify copies the menu and its callbacks but retains the original header object.
        pendingHeader = new WeakReference<>(header);
        pending = new FolderMenu(key, name, nativeRows);
        Log.d(TAG, "folder menu registered");
    }

    static synchronized Function0<?> present(Object header, Function0<?> originalDismiss) {
        FolderMenu folder = header != null && pendingHeader.get() == header ? pending : null;
        if (folder == null || originalDismiss == null) return originalDismiss;
        if (!folder.scheduled) {
            folder.scheduled = true;
            Log.d(TAG, "folder menu presented");
            MAIN.post(() -> folder.show(originalDismiss, 0));
        }
        if (folder.dismiss != originalDismiss) {
            folder.dismiss = originalDismiss;
            folder.wrappedDismiss = () -> {
                folder.dismissed = true;
                Log.d(TAG, "folder menu dismissed");
                MAIN.post(() -> {
                    if (active == folder) closeShortcut();
                });
                return originalDismiss.invoke();
            };
        }
        return folder.wrappedDismiss;
    }

    static void bindHost(Activity activity) {
        if (registered) return;
        registered = true;
        Class<?> hostClass = activity.getClass();
        activity.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity resumed) {
                if (hostClass.isInstance(resumed)) host = new WeakReference<>(resumed);
            }

            @Override public void onActivityPaused(Activity paused) {
                if (host.get() == paused) {
                    closeShortcut();
                    host.clear();
                }
            }

            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });
    }

    private void show(Function0<?> dismiss, int wait) {
        if (dismissed || pending != this || Build.VERSION.SDK_INT < 29) return;
        Activity activity = host.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            Log.d(TAG, "folder menu has no active window");
            return;
        }
        View decor = activity.getWindow().getDecorView();
        FrameLayout menu = DialogWindows.find(decor);
        if (menu == null || menu.getHeight() == 0) {
            if (wait < 12) MAIN.postDelayed(() -> show(dismiss, wait + 1), 25);
            else Log.d(TAG, "folder menu dialog was not available");
            return;
        }
        closeShortcut();

        Button action = CoverStyle.button(activity, "Customize folder", false);
        action.setElevation(CoverStyle.dp(activity, 8));
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        int topInset = Build.VERSION.SDK_INT >= 30 ? InsetsApi.edge(menu, true) : 0;
        int bottomInset = Build.VERSION.SDK_INT >= 30 ? InsetsApi.edge(menu, false) : 0;
        placement.bottomMargin = shortcutBottomMargin(menu, nativeRows, topInset, bottomInset);
        action.setOnClickListener(button -> {
            dismissed = true;
            closeShortcut();
            dismiss.invoke();
            try {
                activity.startActivity(new Intent(activity, CoverEditor.class)
                        .putExtra("folder_key", key)
                        .putExtra("folder_name", name));
            } catch (ActivityNotFoundException unavailable) {
                Toast.makeText(activity, "Folder editor is unavailable.", Toast.LENGTH_SHORT).show();
            }
        });
        action.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {}

            @Override public void onViewDetachedFromWindow(View view) {
                if (shortcut == view) {
                    shortcut = null;
                    active = null;
                }
            }
        });
        menu.addView(action, placement);
        shortcut = action;
        active = this;
        Log.d(TAG, "folder shortcut attached to dialog");
    }

    static int shortcutBottomMargin(View menu, int rows, int topInset, int bottomInset) {
        // The stock window covers the screen. Reserve space for the sheet header and its known rows.
        int rowCount = Math.max(1, Math.min(6, rows));
        float textScale = Math.max(1f, Math.min(1.6f, menu.getResources().getConfiguration().fontScale));
        int sheet = CoverStyle.dp(menu.getContext(), 110 + Math.round(rowCount * 56 * textScale));
        int available = menu.getHeight() - topInset - CoverStyle.dp(menu.getContext(), 60);
        return Math.max(0, Math.min(sheet + bottomInset, available));
    }

    static FrameLayout findMenuWindow(List<View> roots, View mainDecor) {
        for (View root : roots) {
            if (root instanceof FrameLayout && root != mainDecor && root.isAttachedToWindow()
                    && root.hasWindowFocus() && root.getWindowVisibility() == View.VISIBLE
                    && root.getLayoutParams() instanceof WindowManager.LayoutParams
                    && ((WindowManager.LayoutParams) root.getLayoutParams()).type
                    == WindowManager.LayoutParams.TYPE_APPLICATION) {
                return (FrameLayout) root;
            }
        }
        return null;
    }

    private static void closeShortcut() {
        View action = shortcut;
        shortcut = null;
        active = null;
        if (action != null && action.getParent() instanceof ViewGroup) {
            ((ViewGroup) action.getParent()).removeView(action);
        }
    }

    private static final class DialogWindows {
        static FrameLayout find(View decor) {
            return findMenuWindow(android.view.inspector.WindowInspector.getGlobalWindowViews(), decor);
        }
    }

    private static final class InsetsApi {
        static int edge(View root, boolean top) {
            WindowInsets insets = root.getRootWindowInsets();
            if (insets == null) return 0;
            android.graphics.Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            return top ? bars.top : bars.bottom;
        }
    }
}
