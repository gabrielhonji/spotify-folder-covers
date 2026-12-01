package app.folderenhancer.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.Context;
import android.content.res.Configuration;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.List;
import javax.imageio.ImageIO;
import kotlin.jvm.functions.Function0;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = "w320dp-h510dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class EditorProbeTest {
    private final String key = CoverKey.of("spotify:user:testing:folder:0123456789abcdef");

    @After public void closeIsolatedStore() {
        CoverStore instance = ReflectionHelpers.getStaticField(CoverStore.class, "instance");
        if (instance != null) instance.close();
        ReflectionHelpers.setStaticField(CoverStore.class, "instance", null);
    }

    @Test public void menuCanReuseHeaderWithoutConfusingIdenticalFolderNames() {
        Object originalHeader = new String("Same name");
        Object otherHeader = new String("Same name");
        Object result = new Object();
        Function0<?> stockDismiss = () -> result;
        FolderMenu.remember(originalHeader, key, "Same name", 4);
        assertSame(stockDismiss, FolderMenu.present(otherHeader, stockDismiss));
        Function0<?> dismiss = FolderMenu.present(originalHeader, stockDismiss);
        assertNotSame(stockDismiss, dismiss);
        assertSame(dismiss, FolderMenu.present(originalHeader, stockDismiss));
        assertSame(result, dismiss.invoke());
    }

    @Test public void shortcutUsesFocusedDialogWindow() {
        Context context = org.robolectric.RuntimeEnvironment.getApplication();
        FrameLayout main = window(context, WindowManager.LayoutParams.TYPE_BASE_APPLICATION, true);
        FrameLayout background = window(context, WindowManager.LayoutParams.TYPE_APPLICATION, false);
        FrameLayout dialog = window(context, WindowManager.LayoutParams.TYPE_APPLICATION, true);
        assertSame(dialog, FolderMenu.findMenuWindow(List.of(main, background, dialog), main));
        assertNull(FolderMenu.findMenuWindow(List.of(main, background), main));
        dialog.layout(0, 0, CoverStyle.dp(context, 360), CoverStyle.dp(context, 800));
        assertEquals(CoverStyle.dp(context, 334) + 16, FolderMenu.shortcutBottomMargin(dialog, 4, 20, 16));
    }

    private static FrameLayout window(Context context, int type, boolean focused) {
        FrameLayout root = new FrameLayout(context) {
            @Override public boolean isAttachedToWindow() { return true; }
            @Override public boolean hasWindowFocus() { return focused; }
            @Override public int getWindowVisibility() { return View.VISIBLE; }
        };
        WindowManager.LayoutParams layout = new WindowManager.LayoutParams();
        layout.type = type;
        root.setLayoutParams(layout);
        return root;
    }

    @Test public void editorShowsActionsAndIgnoresPickerCancellation() throws Exception {
        String emptyFolder = CoverKey.of("spotify:user:testing:folder:0123456789abcdee");
        try (ActivityController<CoverEditor> controller = open(emptyFolder)) {
            CoverEditor editor = controller.get();
            waitReady(editor);
            assertNotNull(text(editor, "Customize folder"));
            assertNotNull(text(editor, "Reading and focus"));
            assertFalse(button(editor, "Save").isEnabled());
            assertFalse(button(editor, "Restore default").isEnabled());
            button(editor, "Choose image").performClick();
            Intent picker = shadowOf(editor).getNextStartedActivityForResult().intent;
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.getAction());
            assertArrayEquals(new String[]{"image/jpeg", "image/png", "image/webp"},
                    picker.getStringArrayExtra(Intent.EXTRA_MIME_TYPES));
            editor.onActivityResult(1, Activity.RESULT_CANCELED, null);
            assertFalse(button(editor, "Save").isEnabled());
            button(editor, "Backup options").performClick();
            AlertDialog options = ShadowAlertDialog.getLatestAlertDialog();
            assertEquals("Import ZIP", options.getListView().getAdapter().getItem(1));
            options.dismiss();
            button(editor, "Cancel").performClick();
            assertTrue(editor.isFinishing());
        }
    }

    @Test public void jpegExifRotationIsAppliedBeforeCenterCrop() throws Exception {
        BufferedImage source = new BufferedImage(64, 40, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                source.setRGB(x, y, x < 32 ? 0xfffa3000 : 0xff0030fa);
            }
        }
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(source, "jpeg", jpeg));
        byte[] photo = jpeg.toByteArray();
        ByteArrayOutputStream oriented = new ByteArrayOutputStream();
        oriented.write(photo, 0, 2);
        // APP1 with a single little-endian EXIF orientation tag (6 means 90 degrees clockwise).
        oriented.write(new byte[]{
                (byte) 0xff, (byte) 0xe1, 0, 34, 'E', 'x', 'i', 'f', 0, 0,
                'I', 'I', 42, 0, 8, 0, 0, 0, 1, 0,
                0x12, 1, 3, 0, 1, 0, 0, 0, 6, 0, 0, 0, 0, 0, 0, 0
        });
        oriented.write(photo, 2, photo.length - 2);
        java.nio.file.Path image = Files.createTempFile("cover-editor-oriented", ".jpg");
        try {
            Files.write(image, oriented.toByteArray());
            byte[] cover = CoverImages.choose(org.robolectric.RuntimeEnvironment.getApplication()
                    .getContentResolver(), Uri.fromFile(image.toFile()));
            CoverImages.validate(cover);
            Bitmap bitmap = BitmapFactory.decodeByteArray(cover, 0, cover.length);
            assertEquals(40, bitmap.getWidth());
            assertEquals(40, bitmap.getHeight());
            int top = bitmap.getPixel(20, 4);
            int bottom = bitmap.getPixel(20, 35);
            assertTrue(Color.red(top) > Color.blue(top));
            assertTrue(Color.blue(bottom) > Color.red(bottom));
        } finally {
            Files.deleteIfExists(image);
        }
    }

    @Test public void saveRestartAndRestoreRoundTrip() throws Exception {
        File image = Files.createTempFile("cover-editor-probe", ".png").toFile();
        File backup = Files.createTempFile("cover-editor-probe", ".zip").toFile();
        File invalid = Files.createTempFile("cover-editor-invalid", ".zip").toFile();
        try {
            BufferedImage source = new BufferedImage(840, 620, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < source.getHeight(); y++) {
                for (int x = 0; x < source.getWidth(); x++) {
                    source.setRGB(x, y, x < 420 ? 0xff1ed760 : 0xff4b6399);
                }
            }
            ImageIO.write(source, "png", image);
            try (ActivityController<CoverEditor> controller = open()) {
                CoverEditor editor = controller.get();
                waitReady(editor);
                editor.onActivityResult(1, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(image)));
                waitReady(editor);
                assertTrue(button(editor, "Save").isEnabled());
                checkCompactLayout(editor);
                button(editor, "Cancel").performClick();
                AlertDialog discard = ShadowAlertDialog.getLatestAlertDialog();
                discard.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                assertFalse(editor.isFinishing());
                assertNull(CoverStore.get(editor).find(key));
                button(editor, "Folder background · Automatic").performClick();
                AlertDialog appearance = ShadowAlertDialog.getLatestAlertDialog();
                ((Button) text(appearance.getWindow().getDecorView(), "Violet")).performClick();
                assertNotNull(text(editor, "Folder background · #845EC2"));
                captureFolderEditor(editor);
                button(editor, "Save").performClick();
                idleUntil(editor::isFinishing);
                CoverArchive.Entry saved = CoverStore.get(editor).find(key);
                assertNotNull(saved);
                Bitmap bitmap = BitmapFactory.decodeByteArray(saved.image, 0, saved.image.length);
                assertEquals(512, bitmap.getWidth());
                assertEquals(512, bitmap.getHeight());
                assertNotNull(FolderTheme.gradient(FolderTheme.AUTO, saved.image));
                assertEquals("#845EC2", CoverStore.get(editor).theme(key));
                Uri fallback = Uri.parse("spotify:stock-artwork");
                Uri local = CoverHooks.cover(editor,
                        "spotify:user:testing:folder:0123456789abcdef", fallback);
                assertEquals("file", local.getScheme());
                assertArrayEquals(saved.image, Files.readAllBytes(new File(local.getPath()).toPath()));
                assertEquals(fallback, CoverHooks.cover(editor,
                        "spotify:user:testing:folder:0123456789abcdee", fallback));
                CoverStore.get(editor).close();
            }
            try (ActivityController<CoverEditor> controller = open()) {
                CoverEditor editor = controller.get();
                waitReady(editor);
                assertNotNull(text(editor, "Saved cover"));
                assertTrue(button(editor, "Restore default").isEnabled());
                editor.onActivityResult(2, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(backup)));
                waitReady(editor);
                assertNotNull(text(editor, "Folder appearance exported."));
                CoverArchive.Backup data = CoverArchive.readBackup(backup, CoverImages::validate);
                assertEquals(key, data.covers.get(0).key);
                assertEquals("#845EC2", data.backgrounds.get(key));
                editor.onActivityResult(3, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(invalid)));
                waitReady(editor);
                assertNotNull(text(editor, "Could not import this ZIP. Check the file and cover limits."));
                assertNotNull(CoverStore.get(editor).find(key));
                button(editor, "Restore default").performClick();
                assertNotNull(CoverStore.get(editor).find(key));
                button(editor, "Save").performClick();
                idleUntil(editor::isFinishing);
                assertNull(CoverStore.get(editor).find(key));
                assertEquals("#845EC2", CoverStore.get(editor).theme(key));
                CoverStore.get(editor).saveCustomization(key, null, null, false, FolderTheme.DEFAULT);
            }
            try (ActivityController<CoverEditor> controller = open()) {
                CoverEditor editor = controller.get();
                waitReady(editor);
                editor.onActivityResult(3, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(backup)));
                waitReady(editor);
                assertNotNull(text(editor, "Imported 1 covers and 1 backgrounds."));
                assertNotNull(CoverStore.get(editor).find(key));
                assertEquals("#845EC2", CoverStore.get(editor).theme(key));
            }
        } finally {
            image.delete();
            backup.delete();
            invalid.delete();
        }
    }

    @Test public void updatesAlreadyMappedArtworkAndKeepsFolderIdentity() {
        Context context = org.robolectric.RuntimeEnvironment.getApplication();
        CoverStore store = CoverStore.get(context);
        String uri = "spotify:user:testing:folder:0123456789abcdef";
        Object request = new String("equal value");
        Object other = new String("equal value");
        CoverHooks.trackArtwork(context, uri, request, "stock");
        CoverHooks.trackArtwork(context, uri.replace("abcdef", "abcdee"), other, "other");
        assertEquals("stock", CoverHooks.liveArtwork(request));
        store.save(new CoverArchive.Entry(key, "Example", new byte[]{1, 2, 3}), null);
        CoverHooks.appearanceChanged();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("file", Uri.parse(CoverHooks.liveArtwork(request)).getScheme());
        assertEquals("other", CoverHooks.liveArtwork(other));
        store.restore(key);
        CoverHooks.appearanceChanged();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("stock", CoverHooks.liveArtwork(request));
    }

    @Test public void migratesExistingCoversAndRestoresTheOriginalBackground() {
        Context context = org.robolectric.RuntimeEnvironment.getApplication();
        File file = new File(context.getNoBackupFilesDir(), "folder-enhancer.db");
        try (SQLiteDatabase legacy = SQLiteDatabase.openOrCreateDatabase(file, null)) {
            legacy.execSQL("CREATE TABLE covers (folder_key TEXT PRIMARY KEY NOT NULL, "
                    + "name TEXT NOT NULL, image BLOB NOT NULL, matched INTEGER NOT NULL)");
            legacy.execSQL("INSERT INTO covers VALUES (?, ?, ?, ?)", new Object[]{key, "Existing", new byte[]{1}, 1});
            legacy.setVersion(1);
        }
        CoverStore store = CoverStore.get(context);
        assertEquals("Existing", store.find(key).name);
        assertEquals(FolderTheme.AUTO, store.theme(key));
        assertEquals("#AABBCC", FolderTheme.normalize("aabbcc"));
        assertNull(FolderTheme.normalize("00xyz1"));
        assertNull(FolderTheme.gradient(FolderTheme.AUTO, null));
        FrameLayout surface = window(context, WindowManager.LayoutParams.TYPE_APPLICATION, true);
        View content = new View(context);
        surface.addView(content);
        ColorDrawable original = new ColorDrawable(Color.BLACK);
        surface.setBackground(original);
        CoverHooks.bindFolderPage(surface, "spotify::user:testing:folder:0123456789abcdef?context=library");
        assertSame(original, surface.getBackground());
        assertEquals(42L, CoverHooks.folderScaffoldColor(content, 42L));
        store.saveCustomization(key, null, null, false, "#AA7733");
        FolderSurface.refresh();
        assertTrue(surface.getBackground() instanceof GradientDrawable);
        assertEquals(0L, CoverHooks.folderScaffoldColor(content, 42L));
        store.saveCustomization(key, null, null, false, FolderTheme.DEFAULT);
        FolderSurface.refresh();
        assertSame(original, surface.getBackground());
        assertEquals(42L, CoverHooks.folderScaffoldColor(content, 42L));
        assertEquals("Existing", store.find(key).name);
    }

    private ActivityController<CoverEditor> open() {
        return open(key);
    }

    private ActivityController<CoverEditor> open(String folderKey) {
        Intent intent = new Intent().putExtra("folder_key", folderKey).putExtra("folder_name", "Reading and focus");
        ActivityController<CoverEditor> controller = Robolectric.buildActivity(CoverEditor.class, intent);
        controller.get().setTheme(android.R.style.Theme_Material_Dialog_NoActionBar);
        return controller.setup();
    }

    private static void waitReady(CoverEditor e) throws Exception {
        idleUntil(() -> button(e, "Choose image").isEnabled());
    }

    private static void idleUntil(java.util.function.BooleanSupplier condition) throws Exception {
        for (int trial = 0; trial < 150; trial++) {
            shadowOf(Looper.getMainLooper()).idle();
            if (condition.getAsBoolean()) return;
            Thread.sleep(15);
        }
        fail("Timed out while waiting for editor IO.");
    }

    private static Button button(Activity activity, String label) {
        TextView found = text(activity, label);
        assertTrue("Missing button " + label, found instanceof Button);
        return (Button) found;
    }

    private static void checkCompactLayout(CoverEditor editor) throws Exception {
        ViewGroup content = editor.findViewById(android.R.id.content);
        View panel = content.getChildAt(0);
        int width = CoverStyle.dp(editor, 292);
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(CoverStyle.dp(editor, 470), View.MeasureSpec.AT_MOST));
        panel.layout(0, 0, width, panel.getMeasuredHeight());
        for (String action : new String[]{"Choose image", "Restore default", "Backup options", "Cancel", "Save"}) {
            Button button = button(editor, action);
            assertTrue(button.getWidth() > 0);
            assertTrue(action + " height " + button.getHeight() + " (" + footerHeight(editor) + ")",
                    button.getHeight() >= CoverStyle.dp(editor, 48));
        }
        Button save = button(editor, "Save");
        View footer = (View) save.getParent();
        assertTrue(footer.getTop() + save.getBottom() <= panel.getMeasuredHeight());
        Bitmap snapshot = Bitmap.createBitmap(width, panel.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
        panel.draw(new Canvas(snapshot));
        try (FileOutputStream output = new FileOutputStream("build/editor-compact.png")) {
            assertTrue(snapshot.compress(Bitmap.CompressFormat.PNG, 100, output));
        }
        snapshot.recycle();
    }

    private static int footerHeight(CoverEditor editor) {
        return ((View) button(editor, "Save").getParent()).getHeight();
    }

    private static void captureFolderEditor(CoverEditor editor) throws Exception {
        File art = new File("../../docs/assets/banner.png");
        if (!art.isFile()) return;
        RuntimeEnvironment.setQualifiers("+w400dp-h760dp");
        try {
            editor.onConfigurationChanged(new Configuration(editor.getResources().getConfiguration()));
            ImageView preview = ReflectionHelpers.getField(editor, "preview");
            Bitmap image = BitmapFactory.decodeFile(art.getPath());
            preview.setImageBitmap(image);
            View panel = ((ViewGroup) editor.findViewById(android.R.id.content)).getChildAt(0);
            int width = CoverStyle.dp(editor, 360);
            panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(CoverStyle.dp(editor, 680), View.MeasureSpec.AT_MOST));
            panel.layout(0, 0, width, panel.getMeasuredHeight());
            Bitmap snapshot = Bitmap.createBitmap(width, panel.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
            panel.draw(new Canvas(snapshot));
            try (FileOutputStream output = new FileOutputStream("build/editor-demo.png")) {
                assertTrue(snapshot.compress(Bitmap.CompressFormat.PNG, 100, output));
            } finally {
                snapshot.recycle();
                image.recycle();
            }
        } finally {
            RuntimeEnvironment.setQualifiers("+w320dp-h510dp");
            editor.onConfigurationChanged(new Configuration(editor.getResources().getConfiguration()));
        }
    }

    private static TextView text(Activity activity, String label) {
        return text(activity.getWindow().getDecorView(), label);
    }

    private static TextView text(View view, String label) {
        if (view instanceof TextView && (label.contentEquals(((TextView) view).getText())
                || label.equals(view.getContentDescription()))) return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                TextView match = text(group.getChildAt(index), label);
                if (match != null) return match;
            }
        }
        return null;
    }
}
