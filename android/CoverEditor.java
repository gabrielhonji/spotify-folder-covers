package app.folderenhancer.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class CoverEditor extends Activity {
    private static final int IMAGE = 1;
    private static final int EXPORT = 2;
    private static final int IMPORT = 3;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    private final List<Button> buttons = new ArrayList<>();
    private String key;
    private String name;
    private CoverStore store;
    private ImageView preview;
    private FrameLayout previewPanel;
    private TextView stateLabel;
    private TextView status;
    private byte[] saved;
    private File draft;
    private String pendingKey;
    private String savedTheme = FolderTheme.AUTO;
    private String draftTheme;
    private boolean restore;
    private boolean busy;
    private int jobs;
    private Button saveButton;
    private Button restoreButton;
    private Button backgroundButton;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        key = getIntent().getStringExtra("folder_key");
        name = getIntent().getStringExtra("folder_name");
        if (!CoverKey.valid(key)) {
            finish();
            return;
        }
        if (name == null) name = "";
        if (name.length() > CoverArchive.MAX_NAME) {
            int cut = CoverArchive.MAX_NAME;
            if (Character.isHighSurrogate(name.charAt(cut - 1))) cut--;
            name = name.substring(0, cut);
        }
        if (state != null) {
            String draftName = state.getString("draft");
            if (draftName != null && draftName.matches("folder-draft--?[0-9]+\\.webp")) {
                draft = new File(getCacheDir(), draftName);
            }
            pendingKey = state.getString("pending");
            restore = state.getBoolean("restore");
            draftTheme = state.getString("theme");
        }
        store = CoverStore.get(this);
        createUi();
        if (Build.VERSION.SDK_INT >= 33) BackApi.register(this);
        refresh("");
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (draft != null) out.putString("draft", draft.getName());
        out.putString("pending", pendingKey);
        out.putBoolean("restore", restore);
        out.putString("theme", draftTheme);
    }

    @Override protected void onDestroy() {
        if (isFinishing()) clearDraft();
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (status == null) return;
        String feedback = status.getText().toString();
        boolean error = status.getCurrentTextColor() == CoverStyle.ERROR;
        buttons.clear();
        createUi();
        setBusy(busy);
        if (!busy) feedback(feedback, error);
    }

    @Override public void onBackPressed() {
        requestClose();
    }

    private void createUi() {
        setTitle("Customize folder");
        setFinishOnTouchOutside(false);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        LinearLayout surface = new LinearLayout(this);
        surface.setOrientation(LinearLayout.VERTICAL);
        surface.setBackground(CoverStyle.shape(this, CoverStyle.SURFACE, 22, 0));
        surface.setClipToOutline(true);
        int screenHeight = getResources().getConfiguration().screenHeightDp;
        ScrollView scroll = new ScrollView(this) {
            @Override protected void onMeasure(int width, int height) {
                int limit = dp(Math.max(144, screenHeight - 112));
                int available = MeasureSpec.getMode(height) == MeasureSpec.UNSPECIFIED
                        ? limit : Math.min(limit, MeasureSpec.getSize(height));
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST));
            }
        };
        surface.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(22), dp(22), dp(22), dp(14));
        scroll.addView(layout);
        setContentView(surface);
        int screenWidth = getResources().getConfiguration().screenWidthDp;
        if (screenWidth > 28) getWindow().setLayout(dp(Math.min(440, screenWidth - 28)), -2);

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        layout.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        TextView title = CoverStyle.text(this, "Customize folder", 24, CoverStyle.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button backups = button("⋮", false, v -> showBackupOptions());
        backups.setContentDescription("Backup options");
        if (Build.VERSION.SDK_INT >= 26) backups.setTooltipText("Backup options");
        backups.setTextSize(24);
        backups.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams menu = new LinearLayout.LayoutParams(dp(48), dp(48));
        menu.setMarginStart(dp(8));
        heading.addView(backups, menu);

        if (!name.isEmpty()) {
            TextView folderName = CoverStyle.text(this, name, 15, CoverStyle.MUTED);
            folderName.setMaxLines(2);
            folderName.setEllipsize(TextUtils.TruncateAt.END);
            layout.addView(folderName, spaced(-1, -2, 4));
        }
        preview = new ImageView(this);
        preview.setContentDescription("Folder cover preview");
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        preview.setBackground(CoverStyle.shape(this, CoverStyle.CARD, 10, 0));
        preview.setClipToOutline(true);
        int side = dp(screenHeight > 0 && screenHeight < 560 ? 128 : 148);
        previewPanel = new FrameLayout(this);
        previewPanel.setClipToOutline(true);
        previewPanel.addView(preview, new FrameLayout.LayoutParams(side, side, Gravity.CENTER));
        LinearLayout.LayoutParams artwork = spaced(side + dp(44), side + dp(36), 18);
        artwork.gravity = Gravity.CENTER_HORIZONTAL;
        layout.addView(previewPanel, artwork);

        stateLabel = CoverStyle.text(this, "", 13, CoverStyle.MUTED);
        stateLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.addView(stateLabel, spaced(-1, -2, 7));
        addButton(layout, "Choose image", v -> pick(IMAGE), 16);
        restoreButton = addButton(layout, "Restore default", v -> {
            clearDraft();
            restore = saved != null;
            showPreview();
        }, 8);
        backgroundButton = addButton(layout, "Folder background", v -> chooseBackground(), 8);
        status = CoverStyle.text(this, "", 13, CoverStyle.MUTED);
        status.setVisibility(View.GONE);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        layout.addView(status, spaced(-1, -2, 10));

        View divider = new View(this);
        divider.setBackgroundColor(0xff353535);
        surface.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        LinearLayout footer = new LinearLayout(this);
        footer.setPadding(dp(22), dp(12), dp(22), dp(16));
        surface.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        Button cancel = button("Cancel", false, v -> requestClose());
        saveButton = button("Save", true, v -> saveChanges());
        footer.addView(cancel, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams save = new LinearLayout.LayoutParams(0, -2, 1);
        save.setMarginStart(dp(10));
        footer.addView(saveButton, save);
        showPreview();
    }

    private LinearLayout.LayoutParams spaced(int width, int height, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.topMargin = dp(margin);
        return params;
    }

    private Button addButton(LinearLayout layout, String label, View.OnClickListener listener, int margin) {
        Button button = button(label, false, listener);
        layout.addView(button, spaced(-1, -2, margin));
        return button;
    }

    private Button button(String label, boolean primary, View.OnClickListener listener) {
        Button button = CoverStyle.button(this, label, primary);
        button.setOnClickListener(listener);
        buttons.add(button);
        return button;
    }

    private void requestClose() {
        if (busy) return;
        if (!restore && draft == null && draftTheme == null) {
            finish();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Discard changes?")
                .setNegativeButton("Keep editing", null)
                .setPositiveButton("Discard", (dialog, button) -> finish())
                .show();
    }

    private void chooseBackground() {
        LinearLayout colors = new LinearLayout(this);
        colors.setOrientation(LinearLayout.VERTICAL);
        colors.setPadding(dp(20), dp(8), dp(20), dp(8));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(colors);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Folder background")
                .setView(scroll).setNegativeButton("Cancel", null).create();
        themeOption(colors, dialog, "Automatic from cover", FolderTheme.AUTO);
        themeOption(colors, dialog, "Spotify default", FolderTheme.DEFAULT);
        TextView palette = CoverStyle.text(this, "Palette", 14, CoverStyle.MUTED);
        palette.setPadding(dp(5), dp(10), 0, 0);
        colors.addView(palette);
        String[] names = {"Violet", "Ocean", "Forest", "Terracotta", "Berry"};
        for (int i = 0; i < names.length; i++) themeOption(colors, dialog, names[i], FolderTheme.PALETTE[i]);
        themeOption(colors, dialog, "Custom HEX", null);
        dialog.show();
    }

    private void themeOption(LinearLayout parent, AlertDialog dialog, String name, String value) {
        String current = draftTheme == null ? savedTheme : draftTheme;
        Button row = CoverStyle.button(this, name, current.equals(value));
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        GradientDrawable sample = value == null ? null : FolderTheme.preview(value, previewBitmap());
        if (sample != null) {
            sample.setCornerRadius(dp(5));
            sample.setBounds(0, 0, dp(24), dp(24));
            row.setCompoundDrawablesRelative(sample, null, null, null);
            row.setCompoundDrawablePadding(dp(12));
        }
        row.setSelected(current.equals(value));
        row.setOnClickListener(view -> {
            dialog.dismiss();
            if (value == null) chooseHex();
            else selectTheme(value);
        });
        parent.addView(row, spaced(-1, -2, 5));
    }

    private void chooseHex() {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setHint("#845EC2");
        field.setContentDescription("Hex background color");
        String current = draftTheme == null ? savedTheme : draftTheme;
        if (current.startsWith("#")) field.setText(current);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(24), 0, dp(24), 0);
        box.addView(field, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Custom HEX").setView(box)
                .setNegativeButton("Cancel", null).setPositiveButton("Use color", null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = FolderTheme.normalize(field.getText().toString());
            if (value == null || !value.startsWith("#")) {
                field.setError("Enter six hexadecimal digits.");
                return;
            }
            selectTheme(value);
            dialog.dismiss();
        });
    }

    private void selectTheme(String value) {
        draftTheme = savedTheme.equals(value) ? null : value;
        showBackgroundPreview();
        updateActions();
    }

    private Bitmap previewBitmap() {
        if (restore || (draft == null && saved == null) || !(preview.getDrawable() instanceof BitmapDrawable)) {
            return null;
        }
        return ((BitmapDrawable) preview.getDrawable()).getBitmap();
    }

    private void showBackgroundPreview() {
        String theme = draftTheme == null ? savedTheme : draftTheme;
        GradientDrawable gradient = FolderTheme.preview(theme, previewBitmap());
        if (gradient == null) gradient = CoverStyle.shape(this, CoverStyle.CARD, 14, CoverStyle.BORDER);
        gradient.setCornerRadius(dp(14));
        gradient.setStroke(dp(1), CoverStyle.BORDER);
        previewPanel.setBackground(gradient);
    }

    private void showBackupOptions() {
        new AlertDialog.Builder(this).setTitle("Folder cover backups")
                .setItems(new String[]{"Export ZIP", "Import ZIP", "Use imported cover"}, (dialog, item) -> {
                    if (item == 2) selectPending();
                    else pick(item == 0 ? EXPORT : IMPORT);
                }).setNegativeButton("Cancel", null).show();
    }

    private void pick(int action) {
        Intent picker = new Intent(action == EXPORT ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        if (action == IMAGE) {
            picker.setType("image/*").putExtra(Intent.EXTRA_MIME_TYPES,
                    new String[]{"image/jpeg", "image/png", "image/webp"});
        } else {
            picker.setType("application/zip");
            if (action == EXPORT) picker.putExtra(Intent.EXTRA_TITLE, "SpotifyFolders.zip");
        }
        try {
            startActivityForResult(picker, action);
        } catch (ActivityNotFoundException absent) {
            message("The Android file picker is unavailable.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == IMAGE) {
            runIo(() -> stage(CoverImages.choose(getContentResolver(), uri)), file -> accept(file, null),
                    "Could not open that image.");
        } else if (request == EXPORT) {
            runIo(() -> {
                try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                    if (output == null) throw new IOException("Cannot open destination.");
                    CoverArchive.writeBackup(output, store.backup());
                }
                return true;
            }, savedZip -> message("Folder appearance exported."), "Could not export folder appearance.");
        } else if (request == IMPORT) {
            runIo(() -> {
                File archive = File.createTempFile("folder-import-", ".zip", getCacheDir());
                try {
                    try (InputStream input = getContentResolver().openInputStream(uri);
                         OutputStream output = new FileOutputStream(archive)) {
                        if (input == null) throw new IOException("Cannot read archive.");
                        CoverArchive.copy(input, output, CoverArchive.MAX_ARCHIVE);
                    }
                    CoverArchive.Backup backup = CoverArchive.readBackup(archive, CoverImages::validate);
                    store.importBackup(backup, CoverHooks.knownFolders());
                    if (!backup.covers.isEmpty() || !backup.backgrounds.isEmpty()) CoverHooks.appearanceChanged();
                    return backup;
                } finally {
                    archive.delete();
                }
            }, backup -> refresh("Imported " + backup.covers.size() + " covers and "
                    + backup.backgrounds.size() + " backgrounds."),
                    "Could not import this ZIP. Check the file and cover limits.");
        }
    }

    private void selectPending() {
        runIo(store::pending, covers -> {
            if (covers.isEmpty()) {
                message("There are no unmatched covers.");
                return;
            }
            CharSequence[] titles = new CharSequence[covers.size()];
            for (int i = 0; i < covers.size(); i++) {
                CoverStore.PendingCover cover = covers.get(i);
                String label = cover.name.isEmpty() ? "Folder" : cover.name;
                titles[i] = label + " · " + cover.key.substring(0, 8);
            }
            new AlertDialog.Builder(this).setTitle("Use imported cover")
                    .setItems(titles, (dialog, index) -> {
                        String selected = covers.get(index).key;
                        runIo(() -> {
                            CoverArchive.Entry entry = store.find(selected);
                            if (entry == null) throw new IOException("Cover unavailable.");
                            return stage(entry.image);
                        }, file -> accept(file, selected), "That cover is unavailable.");
                    }).setNegativeButton("Cancel", null).show();
        }, "Could not list unmatched covers.");
    }

    private void saveChanges() {
        final File selected = draft;
        final String from = pendingKey;
        final boolean reset = restore;
        final String theme = draftTheme;
        if (!reset && selected == null && theme == null) return;
        runIo(() -> {
            CoverArchive.Entry entry = null;
            if (!reset && selected != null) {
                try (InputStream input = new FileInputStream(selected)) {
                    byte[] image = CoverArchive.readBytes(input, CoverArchive.MAX_COVER);
                    entry = new CoverArchive.Entry(key, name, image);
                }
            }
            store.saveCustomization(key, entry, from, reset, theme);
            CoverHooks.appearanceChanged();
            return true;
        }, done -> finish(), "Could not save the folder cover.");
    }

    private void refresh(String message) {
        runIo(() -> new SavedAppearance(store.forFolder(key), store.theme(key)), appearance -> {
            saved = appearance.cover == null ? null : appearance.cover.image;
            savedTheme = appearance.theme;
            showPreview();
            if (!message.isEmpty()) feedback(message, false);
        }, "Could not load the saved cover.");
    }

    private static final class SavedAppearance {
        final CoverArchive.Entry cover;
        final String theme;

        SavedAppearance(CoverArchive.Entry cover, String theme) {
            this.cover = cover;
            this.theme = theme;
        }
    }

    private File stage(byte[] image) throws IOException {
        File file = File.createTempFile("folder-draft-", ".webp", getCacheDir());
        try (OutputStream output = new FileOutputStream(file)) {
            output.write(image);
            return file;
        } catch (IOException failure) {
            file.delete();
            throw failure;
        }
    }

    private void accept(File file, String source) {
        clearDraft();
        draft = file;
        pendingKey = source;
        restore = false;
        showPreview();
    }

    private void clearDraft() {
        if (draft != null) draft.delete();
        draft = null;
        pendingKey = null;
    }

    private void showPreview() {
        boolean defaultCover = restore || (draft == null && saved == null);
        if (defaultCover) {
            int icon = getResources().getIdentifier("ic_eis_folder", "drawable", getPackageName());
            preview.setImageResource(icon);
        } else if (draft != null) {
            preview.setImageBitmap(BitmapFactory.decodeFile(draft.getPath()));
        } else {
            preview.setImageBitmap(saved == null ? null : BitmapFactory.decodeByteArray(saved, 0, saved.length));
        }
        stateLabel.setText(restore ? "Default icon ready to save"
                : draft != null ? "New cover ready to save"
                : defaultCover ? "Default icon" : "Saved cover");
        showBackgroundPreview();
        updateActions();
    }

    private void setBusy(boolean value) {
        busy = value;
        for (Button button : buttons) button.setEnabled(!value);
        if (value) feedback("Working…", false);
        else feedback("", false);
        updateActions();
    }

    private void updateActions() {
        saveButton.setEnabled(!busy && (restore || draft != null || draftTheme != null));
        restoreButton.setEnabled(!busy && !restore && (draft != null || saved != null));
        String theme = draftTheme == null ? savedTheme : draftTheme;
        String label = FolderTheme.DEFAULT.equals(theme) ? "Spotify default"
                : FolderTheme.AUTO.equals(theme) ? "Automatic" : theme;
        backgroundButton.setText("Folder background · " + label);
    }

    private <T> void runIo(Work<T> work, Result<T> result, String error) {
        if (isFinishing()) return;
        jobs++;
        setBusy(true);
        IO.execute(() -> {
            try {
                T value = work.run();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        if (value instanceof File) ((File) value).delete();
                        return;
                    }
                    setBusy(--jobs > 0);
                    result.show(value);
                });
            } catch (Exception failure) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setBusy(--jobs > 0);
                    feedback(error, true);
                });
            }
        });
    }

    private void message(String text) {
        feedback(text, false);
    }

    private int dp(int value) {
        return CoverStyle.dp(this, value);
    }

    private void feedback(String text, boolean error) {
        status.setTextColor(error ? CoverStyle.ERROR : CoverStyle.MUTED);
        status.setText(text);
        status.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static final class BackApi {
        static void register(CoverEditor activity) {
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, activity::requestClose);
        }
    }

    private interface Work<T> { T run() throws IOException; }
    private interface Result<T> { void show(T value); }
}
