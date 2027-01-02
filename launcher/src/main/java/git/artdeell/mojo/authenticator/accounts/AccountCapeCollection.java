/*
 * Adapted for Glyvor Launcher from Zalith Launcher 2+ build-83.
 * Original copyright (C) 2025 MovTery <movtery228@qq.com> and contributors.
 * Copyright (C) 2027 Void Dragon.
 *
 * This file is distributed under the GNU General Public License v3.0 or later.
 * See the root LICENSE file for the complete license text.
 */
package git.artdeell.mojo.authenticator.accounts;

import git.artdeell.mojo.Tools;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Persistent per-profile local cape gallery. */
public final class AccountCapeCollection {
    private AccountCapeCollection() {}

    public static final class CapeEntry {
        public final String id;
        public String name;
        public boolean favorite;
        public final String source;
        public final String ext;

        CapeEntry(String id, String name, boolean favorite, String source, String ext) {
            this.id = id;
            this.name = name;
            this.favorite = favorite;
            this.source = source;
            this.ext = ext;
        }
    }

    public static final class CapeManifest {
        public String activeCapeId;
        public final List<CapeEntry> capes = new ArrayList<>();
    }

    private static String safe(String value) {
        if (value == null || value.trim().isEmpty()) return "unknown-profile";
        return value.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    public static File getCollectionDir(String profileId) {
        return new File(new File(new File(Tools.DIR_ACCOUNT_NEW, "wardrobe"), safe(profileId)), "capes");
    }

    private static File getManifestFile(String profileId) {
        return new File(getCollectionDir(profileId), "capes.json");
    }

    private static File getCapeTextureFile(String profileId, CapeEntry entry) {
        return new File(getCollectionDir(profileId), entry.id + "." + entry.ext);
    }

    public static synchronized CapeManifest loadManifest(String profileId) {
        CapeManifest manifest = new CapeManifest();
        File file = getManifestFile(profileId);
        if (!file.isFile()) return manifest;
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) Math.min(file.length(), 1024 * 1024)];
            int length = input.read(bytes);
            if (length <= 0) return manifest;
            JSONObject root = new JSONObject(new String(bytes, 0, length, StandardCharsets.UTF_8));
            manifest.activeCapeId = root.optString("activeCapeId", null);
            JSONArray capes = root.optJSONArray("capes");
            if (capes != null) {
                for (int i = 0; i < capes.length(); i++) {
                    JSONObject item = capes.optJSONObject(i);
                    if (item == null) continue;
                    String id = item.optString("id", "");
                    if (id.isEmpty()) continue;
                    manifest.capes.add(new CapeEntry(
                            id,
                            item.optString("name", "My Cape"),
                            item.optBoolean("favorite", false),
                            item.optString("source", "gallery"),
                            item.optString("ext", "png")
                    ));
                }
            }
        } catch (Exception ignored) {
            return new CapeManifest();
        }
        return manifest;
    }

    private static synchronized void saveManifest(String profileId, CapeManifest manifest) throws IOException {
        File file = getManifestFile(profileId);
        File directory = file.getParentFile();
        if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) {
            throw new IOException("Could not create cape collection directory");
        }
        JSONObject root = new JSONObject();
        JSONArray capes = new JSONArray();
        try {
            root.put("activeCapeId", manifest.activeCapeId == null ? JSONObject.NULL : manifest.activeCapeId);
            for (CapeEntry entry : manifest.capes) {
                JSONObject item = new JSONObject();
                item.put("id", entry.id);
                item.put("name", entry.name);
                item.put("favorite", entry.favorite);
                item.put("source", entry.source);
                item.put("ext", entry.ext);
                capes.put(item);
            }
            root.put("capes", capes);
        } catch (JSONException e) {
            throw new IOException("Could not serialize cape collection", e);
        }
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
        } catch (JSONException e) {
            throw new IOException("Could not format cape collection", e);
        }
    }

    public static synchronized CapeEntry addCape(String profileId, File textureFile, String name) throws IOException {
        if (textureFile == null || !textureFile.isFile()) throw new IOException("Cape image is missing");
        CapeManifest manifest = loadManifest(profileId);
        CapeEntry entry = new CapeEntry(
                UUID.randomUUID().toString().toLowerCase(),
                name == null || name.trim().isEmpty() ? "My Cape " + (manifest.capes.size() + 1) : name.trim(),
                false, "gallery", "png"
        );
        File destination = getCapeTextureFile(profileId, entry);
        File directory = destination.getParentFile();
        if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) {
            throw new IOException("Could not create cape directory");
        }
        copy(textureFile, destination);
        manifest.capes.add(entry);
        if (manifest.activeCapeId == null) manifest.activeCapeId = entry.id;
        saveManifest(profileId, manifest);
        return entry;
    }

    public static synchronized void setActiveCape(String profileId, String capeId) throws IOException {
        CapeManifest manifest = loadManifest(profileId);
        for (CapeEntry entry : manifest.capes) {
            if (entry.id.equals(capeId)) {
                manifest.activeCapeId = capeId;
                saveManifest(profileId, manifest);
                return;
            }
        }
    }

    public static synchronized void toggleFavorite(String profileId, String capeId) throws IOException {
        CapeManifest manifest = loadManifest(profileId);
        for (CapeEntry entry : manifest.capes) {
            if (entry.id.equals(capeId)) {
                entry.favorite = !entry.favorite;
                saveManifest(profileId, manifest);
                return;
            }
        }
    }

    public static synchronized void removeCape(String profileId, String capeId) throws IOException {
        CapeManifest manifest = loadManifest(profileId);
        CapeEntry removed = null;
        for (CapeEntry entry : manifest.capes) {
            if (entry.id.equals(capeId)) { removed = entry; break; }
        }
        if (removed == null) return;
        manifest.capes.remove(removed);
        if (capeId.equals(manifest.activeCapeId)) {
            manifest.activeCapeId = manifest.capes.isEmpty() ? null : manifest.capes.get(0).id;
        }
        saveManifest(profileId, manifest);
        getCapeTextureFile(profileId, removed).delete();
    }

    public static synchronized File getActiveCapeFile(String profileId) {
        CapeManifest manifest = loadManifest(profileId);
        if (manifest.activeCapeId == null) return null;
        for (CapeEntry entry : manifest.capes) {
            if (manifest.activeCapeId.equals(entry.id)) {
                File file = getCapeTextureFile(profileId, entry);
                return file.isFile() ? file : null;
            }
        }
        return null;
    }

    private static void copy(File source, File destination) throws IOException {
        try (FileInputStream in = new FileInputStream(source);
             FileOutputStream out = new FileOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            out.getFD().sync();
        }
    }
}
