/*
 * Glyvor Launcher account wardrobe.
 * Copyright (C) 2027 Void Dragon.
 *
 * This file is distributed under the GNU General Public License v3.0 or later.
 * See the root LICENSE file for the complete license text.
 */
package git.artdeell.mojo;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;

import git.artdeell.mojo.authenticator.AuthType;
import git.artdeell.mojo.authenticator.accounts.Account;
import git.artdeell.mojo.authenticator.accounts.AccountCapeCollection;
import git.artdeell.mojo.authenticator.accounts.AccountCapeCollection.CapeEntry;
import git.artdeell.mojo.authenticator.accounts.AccountCapeCollection.CapeManifest;
import git.artdeell.mojo.authenticator.accounts.Accounts;
import git.artdeell.mojo.authenticator.accounts.MinecraftProfileApi;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public class AccountWardrobeActivity extends BaseActivity {
    private static final int BG = Color.rgb(249, 249, 250);
    private static final int PANEL = Color.rgb(255, 255, 255);
    private static final int PANEL_SOFT = Color.rgb(243, 244, 246);
    private static final int ACCENT = Color.rgb(213, 3, 8);
    private static final int TEXT = Color.rgb(25, 25, 25);
    private static final int MUTED = Color.rgb(102, 102, 102);

    private Account account;
    private File profileDirectory;
    private WebView preview;
    private boolean previewReady;
    private TextView status;
    private TextView skinFileLabel;
    private TextView officialCapeStatus;
    private LinearLayout localCapeList;
    private LinearLayout officialCapeList;
    private Spinner modelSpinner;
    private String officialCapeUrl;

    private ActivityResultLauncher<String> skinPicker;
    private ActivityResultLauncher<String> capePicker;

    @Override
    public boolean setFullscreen() { return false; }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String storageKey = getIntent().getStringExtra("account_storage_key");
        try {
            account = storageKey == null ? Accounts.getCurrent() : Accounts.findByStorageKey(storageKey);
        } catch (Exception error) {
            Toast.makeText(this, "Gagal membuka akun: " + error.getMessage(), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (account == null) {
            Toast.makeText(this, "Pilih atau tambahkan akun terlebih dahulu.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        skinPicker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) importImage(uri, true);
        });
        capePicker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) importImage(uri, false);
        });

        String profileId = account.profileId == null ? account.username : account.profileId;
        profileDirectory = new File(new File(Tools.DIR_ACCOUNT_NEW, "wardrobe"),
                safeSegment(profileId));
        if (!profileDirectory.isDirectory()) profileDirectory.mkdirs();

        setContentView(buildContent());
        refreshLocalSkinLabel();
        renderLocalCapes();
        loadOfficialCapes();
    }

    private View buildContent() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(18), dp(14), dp(18), dp(12));
        header.setBackgroundColor(BG);

        Button back = actionButton("‹", false);
        back.setMinWidth(dp(44));
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(44), dp(42)));

        TextView title = text("ACCOUNT WARDROBE", 17, TEXT, true);
        title.setLetterSpacing(0.07f);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1f);
        titleParams.leftMargin = dp(12);
        header.addView(title, titleParams);

        TextView brand = text("GLYVOR", 11, ACCENT, true);
        brand.setLetterSpacing(0.12f);
        header.addView(brand);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(16), 0, dp(16), dp(24));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);

        content.addView(buildAccountCard());
        content.addView(sectionTitle("CHARACTER PREVIEW", "Putar model dengan menggeser. Ketuk dua kali untuk kembali ke posisi awal."));
        FrameLayout previewFrame = new FrameLayout(this);
        previewFrame.setBackground(round(PANEL, 18));
        preview = new WebView(this);
        preview.setBackgroundColor(Color.TRANSPARENT);
        preview.setOverScrollMode(View.OVER_SCROLL_NEVER);
        preview.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        WebSettings settings = preview.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        preview.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                previewReady = true;
                refreshPreview();
            }
        });
        previewFrame.addView(preview, new FrameLayout.LayoutParams(-1, dp(270)));
        content.addView(previewFrame, matchWrap(dp(270)));
        preview.loadUrl("file:///android_asset/skinview/skinview.html");

        content.addView(sectionTitle("SKIN", "Impor skin 64×64 atau 64×32. Akun Microsoft dapat mengunggahnya ke profil Minecraft."));
        LinearLayout skinCard = card();
        skinFileLabel = text("", 13, MUTED, false);
        skinCard.addView(skinFileLabel);
        LinearLayout skinActions = new LinearLayout(this);
        skinActions.setOrientation(LinearLayout.HORIZONTAL);
        Button importSkin = actionButton("Import skin", true);
        importSkin.setOnClickListener(v -> skinPicker.launch("image/png"));
        skinActions.addView(importSkin, new LinearLayout.LayoutParams(0, dp(44), 1f));
        Button uploadSkin = actionButton("Upload to Microsoft", false);
        uploadSkin.setOnClickListener(v -> uploadSkin());
        LinearLayout.LayoutParams uploadParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
        uploadParams.leftMargin = dp(8);
        skinActions.addView(uploadSkin, uploadParams);
        if (account.authType != AuthType.MICROSOFT) uploadSkin.setEnabled(false);
        skinCard.addView(skinActions, matchWrap(dp(44)));

        TextView modelLabel = text("Skin model for upload", 12, MUTED, false);
        LinearLayout.LayoutParams modelLabelParams = matchWrap(-2);
        modelLabelParams.topMargin = dp(12);
        skinCard.addView(modelLabel, modelLabelParams);
        modelSpinner = new Spinner(this);
        ArrayAdapter<String> modelAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item,
                new String[]{"Steve · Classic", "Alex · Slim"});
        modelAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        modelSpinner.setAdapter(modelAdapter);
        skinCard.addView(modelSpinner, matchWrap(dp(42)));
        content.addView(skinCard);

        content.addView(sectionTitle("CAPE GALLERY", "Simpan beberapa cape PNG 64×32 dan pilih yang ingin ditampilkan pada preview launcher."));
        LinearLayout capeCard = card();
        Button importCape = actionButton("Import cape PNG", true);
        importCape.setOnClickListener(v -> capePicker.launch("image/png"));
        capeCard.addView(importCape, matchWrap(dp(44)));
        localCapeList = new LinearLayout(this);
        localCapeList.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams localParams = matchWrap(-2);
        localParams.topMargin = dp(10);
        capeCard.addView(localCapeList, localParams);
        content.addView(capeCard);

        content.addView(sectionTitle("OFFICIAL MINECRAFT CAPES", "Daftar cape resmi yang sudah dimiliki akun Microsoft. Pilihan di sini mengubah cape aktif pada profil Minecraft."));
        LinearLayout officialCard = card();
        officialCapeStatus = text("Memuat cape akun…", 12, MUTED, false);
        officialCard.addView(officialCapeStatus);
        officialCapeList = new LinearLayout(this);
        officialCapeList.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams officialParams = matchWrap(-2);
        officialParams.topMargin = dp(8);
        officialCard.addView(officialCapeList, officialParams);
        content.addView(officialCard);
        if (account.authType != AuthType.MICROSOFT) {
            officialCapeStatus.setText("Cape resmi hanya tersedia untuk akun Microsoft yang memiliki cape.");
        }

        status = text("Cape lokal hanya disimpan dan ditampilkan di preview launcher. Penerapan cape lokal ke sesi Minecraft membutuhkan dukungan renderer atau mod yang sesuai.", 12, MUTED, false);
        status.setPadding(dp(3), dp(12), dp(3), dp(8));
        content.addView(status);

        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    private View buildAccountCard() {
        LinearLayout card = card();
        card.setOrientation(LinearLayout.HORIZONTAL);
        ImageView avatar = new ImageView(this);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap face = account.getSkinFace();
        if (face != null && !face.isRecycled()) avatar.setImageBitmap(face);
        else avatar.setImageResource(R.drawable.ic_glyvor_foreground);
        card.addView(avatar, new LinearLayout.LayoutParams(dp(58), dp(58)));

        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(0, -1, 1f);
        detailsParams.leftMargin = dp(14);
        card.addView(details, detailsParams);
        details.addView(text(account.username == null ? "Unknown player" : account.username, 17, TEXT, true));
        String type = account.authType == null ? "Unknown" : account.authType.name().replace('_', ' ');
        details.addView(text(type + "  ·  " + (account.profileId == null ? "No UUID" : account.profileId),
                10, MUTED, false));
        return card;
    }

    private LinearLayout card() {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        result.setPadding(dp(14), dp(14), dp(14), dp(14));
        result.setBackground(round(PANEL, 18));
        LinearLayout.LayoutParams params = matchWrap(-2);
        params.bottomMargin = dp(8);
        result.setLayoutParams(params);
        return result;
    }

    private View sectionTitle(String title, String description) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setPadding(dp(2), dp(16), dp(2), dp(8));
        block.addView(text(title, 13, TEXT, true));
        TextView subtitle = text(description, 11, MUTED, false);
        LinearLayout.LayoutParams subtitleParams = matchWrap(-2);
        subtitleParams.topMargin = dp(4);
        block.addView(subtitle, subtitleParams);
        return block;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private Button actionButton(String label, boolean primary) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(12);
        button.setAllCaps(false);
        button.setTextColor(TEXT);
        button.setMinHeight(dp(42));
        button.setBackground(round(primary ? ACCENT : PANEL_SOFT, 12));
        button.setPadding(dp(8), 0, dp(8), 0);
        return button;
    }

    private android.graphics.drawable.GradientDrawable round(int color, int radius) {
        android.graphics.drawable.GradientDrawable drawable = new android.graphics.drawable.GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private LinearLayout.LayoutParams matchWrap(int height) {
        return new LinearLayout.LayoutParams(-1, height);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private String safeSegment(String value) {
        return value == null ? "unknown-profile" : value.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private File getSkinFile() {
        return new File(profileDirectory, "skin.png");
    }

    private void importImage(Uri uri, boolean skin) {
        GlyvorApplication.sExecutorService.execute(() -> {
            try {
                byte[] data;
                try (InputStream input = getContentResolver().openInputStream(uri);
                     ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    if (input == null) throw new IllegalStateException("File could not be opened.");
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
                    data = output.toByteArray();
                }
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
                boolean valid = skin
                        ? bounds.outWidth == 64 && (bounds.outHeight == 64 || bounds.outHeight == 32)
                        : bounds.outWidth == 64 && bounds.outHeight == 32;
                if (!valid) {
                    runOnUiThread(() -> Toast.makeText(this,
                            skin ? "Skin harus berukuran 64×64 atau 64×32." : "Cape harus berukuran 64×32.",
                            Toast.LENGTH_LONG).show());
                    return;
                }
                Bitmap decoded = BitmapFactory.decodeByteArray(data, 0, data.length);
                if (decoded == null) throw new IllegalArgumentException("Image is not a readable PNG.");
                decoded.recycle();

                File destination;
                if (skin) {
                    destination = getSkinFile();
                } else {
                    File temporary = new File(profileDirectory, "cape-import.tmp.png");
                    destination = temporary;
                }
                File parent = destination.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    throw new IllegalStateException("Could not create wardrobe folder.");
                }
                try (FileOutputStream output = new FileOutputStream(destination)) {
                    output.write(data);
                    output.getFD().sync();
                }
                if (!skin) {
                    AccountCapeCollection.addCape(account.profileId == null ? account.username : account.profileId,
                            destination, "My Cape");
                    destination.delete();
                }
                runOnUiThread(() -> {
                    if (skin) {
                        refreshLocalSkinLabel();
                        refreshPreview();
                        setStatus("Skin tersimpan di wardrobe lokal. Gunakan Upload to Microsoft untuk menerapkannya ke profil online.");
                    } else {
                        renderLocalCapes();
                        refreshPreview();
                        setStatus("Cape ditambahkan ke koleksi lokal.");
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Import gagal: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        });
    }

    private void refreshLocalSkinLabel() {
        File skin = getSkinFile();
        skinFileLabel.setText(skin.isFile()
                ? "Skin lokal siap · " + (skin.length() / 1024) + " KB"
                : "Belum ada skin lokal. Skin akun online dapat tampil dari server.");
    }

    private void refreshPreview() {
        if (!previewReady || preview == null) return;
        File skin = getSkinFile();
        String skinUrl = skin.isFile() ? Uri.fromFile(skin).toString() : remoteSkinUrl();
        File localCape = AccountCapeCollection.getActiveCapeFile(
                account.profileId == null ? account.username : account.profileId);
        String capeUrl = officialCapeUrl;
        if ((capeUrl == null || capeUrl.isEmpty()) && localCape != null) {
            capeUrl = Uri.fromFile(localCape).toString();
        }
        String model = modelSpinner != null && modelSpinner.getSelectedItemPosition() == 1 ? "slim" : "auto-detect";
        String skinArg = skinUrl == null ? "null" : JSONObject.quote(skinUrl);
        String capeArg = capeUrl == null ? "null" : JSONObject.quote(capeUrl);
        String script = "loadSkinAndCape(" + skinArg + "," + JSONObject.quote(model) + "," + capeArg + ");";
        preview.evaluateJavascript(script, null);
    }

    private String remoteSkinUrl() {
        if (account.authType == null || account.authType.skinUrl == null || account.username == null) return null;
        return String.format(Locale.US, account.authType.skinUrl, Uri.encode(account.username));
    }

    private void renderLocalCapes() {
        if (localCapeList == null) return;
        localCapeList.removeAllViews();
        String accountId = account.profileId == null ? account.username : account.profileId;
        CapeManifest manifest = AccountCapeCollection.loadManifest(accountId);
        if (manifest.capes.isEmpty()) {
            localCapeList.addView(text("Belum ada cape lokal.", 12, MUTED, false));
            return;
        }
        for (CapeEntry entry : manifest.capes) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(8), dp(8), dp(8));
            row.setBackground(round(PANEL_SOFT, 12));
            LinearLayout.LayoutParams rowParams = matchWrap(-2);
            rowParams.topMargin = dp(5);
            localCapeList.addView(row, rowParams);

            LinearLayout nameBlock = new LinearLayout(this);
            nameBlock.setOrientation(LinearLayout.VERTICAL);
            nameBlock.addView(text(entry.name, 13, TEXT, true));
            nameBlock.addView(text(entry.favorite ? "FAVORITE" : "LOCAL CAPE",
                    9, entry.favorite ? ACCENT : MUTED, false));
            row.addView(nameBlock, new LinearLayout.LayoutParams(0, -2, 1f));

            Button use = actionButton(entry.id.equals(manifest.activeCapeId) ? "Active" : "Use", false);
            use.setOnClickListener(v -> {
                try {
                    AccountCapeCollection.setActiveCape(accountId, entry.id);
                    renderLocalCapes();
                    refreshPreview();
                } catch (Exception e) { setStatus("Tidak dapat memilih cape: " + e.getMessage()); }
            });
            row.addView(use, new LinearLayout.LayoutParams(-2, dp(38)));

            Button favorite = actionButton(entry.favorite ? "★" : "☆", false);
            favorite.setOnClickListener(v -> {
                try { AccountCapeCollection.toggleFavorite(accountId, entry.id); renderLocalCapes(); }
                catch (Exception e) { setStatus("Tidak dapat memperbarui favorit: " + e.getMessage()); }
            });
            LinearLayout.LayoutParams favoriteParams = new LinearLayout.LayoutParams(dp(44), dp(38));
            favoriteParams.leftMargin = dp(5);
            row.addView(favorite, favoriteParams);

            Button remove = actionButton("×", false);
            remove.setOnClickListener(v -> {
                try {
                    AccountCapeCollection.removeCape(accountId, entry.id);
                    renderLocalCapes();
                    refreshPreview();
                } catch (Exception e) { setStatus("Tidak dapat menghapus cape: " + e.getMessage()); }
            });
            LinearLayout.LayoutParams removeParams = new LinearLayout.LayoutParams(dp(42), dp(38));
            removeParams.leftMargin = dp(5);
            row.addView(remove, removeParams);
        }
    }

    private void loadOfficialCapes() {
        if (account.authType != AuthType.MICROSOFT) return;
        officialCapeStatus.setText("Memuat data akun Microsoft…");
        GlyvorApplication.sExecutorService.execute(() -> {
            try {
                JSONObject profile = MinecraftProfileApi.getProfile(account);
                JSONArray capes = profile.optJSONArray("capes");
                JSONArray safeCapes = capes == null ? new JSONArray() : capes;
                runOnUiThread(() -> renderOfficialCapes(safeCapes));
            } catch (Exception e) {
                runOnUiThread(() -> officialCapeStatus.setText(
                        "Tidak dapat mengambil cape resmi: " + e.getMessage()));
            }
        });
    }

    private void renderOfficialCapes(JSONArray capes) {
        officialCapeList.removeAllViews();
        officialCapeUrl = null;
        boolean foundActive = false;
        for (int i = 0; i < capes.length(); i++) {
            JSONObject cape = capes.optJSONObject(i);
            if (cape == null) continue;
            String id = cape.optString("id", "");
            String alias = cape.optString("alias", "Minecraft Cape");
            String url = cape.optString("url", "");
            boolean active = "ACTIVE".equalsIgnoreCase(cape.optString("state", ""));
            if (active && !url.isEmpty()) {
                officialCapeUrl = url;
                foundActive = true;
            }
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(8), dp(8), dp(8));
            row.setBackground(round(PANEL_SOFT, 12));
            LinearLayout.LayoutParams rowParams = matchWrap(-2);
            rowParams.topMargin = dp(5);
            officialCapeList.addView(row, rowParams);
            LinearLayout label = new LinearLayout(this);
            label.setOrientation(LinearLayout.VERTICAL);
            label.addView(text(alias, 13, TEXT, true));
            label.addView(text(active ? "ACTIVE ON PROFILE" : "OWNED", 9, active ? ACCENT : MUTED, false));
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
            Button select = actionButton(active ? "Active" : "Use", false);
            select.setEnabled(!active && !id.isEmpty());
            select.setOnClickListener(v -> changeOfficialCape(id));
            row.addView(select, new LinearLayout.LayoutParams(-2, dp(38)));
        }
        officialCapeStatus.setText(capes.length() == 0
                ? "Akun tidak memiliki cape resmi yang dapat dipilih."
                : (foundActive ? "Cape resmi aktif ditemukan." : "Pilih salah satu cape resmi milik akun."));
        Button reset = actionButton("Reset official cape", false);
        reset.setOnClickListener(v -> changeOfficialCape(""));
        LinearLayout.LayoutParams resetParams = matchWrap(dp(40));
        resetParams.topMargin = dp(8);
        officialCapeList.addView(reset, resetParams);
        refreshPreview();
    }

    private void changeOfficialCape(String capeId) {
        officialCapeStatus.setText("Memperbarui cape profil…");
        GlyvorApplication.sExecutorService.execute(() -> {
            try {
                MinecraftProfileApi.changeCape(account, capeId);
                runOnUiThread(() -> {
                    officialCapeStatus.setText("Cape resmi berhasil diperbarui.");
                    loadOfficialCapes();
                });
            } catch (Exception e) {
                runOnUiThread(() -> officialCapeStatus.setText("Gagal mengubah cape: " + e.getMessage()));
            }
        });
    }

    private void uploadSkin() {
        File skin = getSkinFile();
        if (!skin.isFile()) {
            Toast.makeText(this, "Import skin terlebih dahulu.", Toast.LENGTH_SHORT).show();
            return;
        }
        String variant = modelSpinner != null && modelSpinner.getSelectedItemPosition() == 1 ? "slim" : "classic";
        setStatus("Mengunggah skin ke profil Minecraft…");
        GlyvorApplication.sExecutorService.execute(() -> {
            try {
                MinecraftProfileApi.uploadSkin(account, skin, variant);
                runOnUiThread(() -> setStatus("Skin berhasil dikirim ke profil Minecraft. Sinkronisasi skin di dalam game mengikuti layanan Minecraft."));
            } catch (Exception e) {
                runOnUiThread(() -> setStatus("Upload skin gagal: " + e.getMessage()));
            }
        });
    }

    private void setStatus(String message) {
        if (status != null) status.setText(message);
        else Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
