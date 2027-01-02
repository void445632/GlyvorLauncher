/*
 * Adapted for Glyvor Launcher from Zalith Launcher 2+ build-83.
 * Original copyright (C) 2025 MovTery <movtery228@qq.com> and contributors.
 * Copyright (C) 2027 Void Dragon.
 *
 * This file is distributed under the GNU General Public License v3.0 or later.
 * See the root LICENSE file for the complete license text.
 */
package git.artdeell.mojo.authenticator.accounts;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Microsoft Minecraft profile operations used by the wardrobe screen. */
public final class MinecraftProfileApi {
    private static final String PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile";

    private MinecraftProfileApi() {}

    public static JSONObject getProfile(Account account) throws Exception {
        HttpURLConnection connection = open(account, PROFILE_URL, "GET");
        try {
            int status = connection.getResponseCode();
            String body = readBody(connection, status);
            if (status < 200 || status >= 300) throw new IllegalStateException(error(status, body));
            return new JSONObject(body);
        } finally {
            connection.disconnect();
        }
    }

    public static void uploadSkin(Account account, File skinFile, String variant) throws Exception {
        String boundary = "----GlyvorWardrobe" + System.currentTimeMillis();
        HttpURLConnection connection = open(account, PROFILE_URL + "/skins", "POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        try {
            try (OutputStream output = connection.getOutputStream()) {
                write(output, "--" + boundary + "\r\n");
                write(output, "Content-Disposition: form-data; name=\"variant\"\r\n\r\n");
                write(output, ("slim".equals(variant) ? "slim" : "classic") + "\r\n");
                write(output, "--" + boundary + "\r\n");
                write(output, "Content-Disposition: form-data; name=\"file\"; filename=\"glyvor-skin.png\"\r\n");
                write(output, "Content-Type: image/png\r\n\r\n");
                try (InputStream input = new FileInputStream(skinFile)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
                }
                write(output, "\r\n--" + boundary + "--\r\n");
                output.flush();
            }
            int status = connection.getResponseCode();
            String body = readBody(connection, status);
            if (status < 200 || status >= 300) throw new IllegalStateException(error(status, body));
        } finally {
            connection.disconnect();
        }
    }

    /** An empty cape id resets the active official cape. */
    public static void changeCape(Account account, String capeId) throws Exception {
        HttpURLConnection connection = open(account, PROFILE_URL + "/capes/active",
                capeId == null || capeId.isEmpty() ? "DELETE" : "PUT");
        try {
            if (capeId != null && !capeId.isEmpty()) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] data = new JSONObject().put("capeId", capeId).toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream output = connection.getOutputStream()) { output.write(data); }
            }
            int status = connection.getResponseCode();
            String body = readBody(connection, status);
            if (status < 200 || status >= 300) throw new IllegalStateException(error(status, body));
        } finally {
            connection.disconnect();
        }
    }

    private static HttpURLConnection open(Account account, String url, String method) throws Exception {
        if (account == null || account.accessToken == null || account.accessToken.trim().isEmpty()
                || "0".equals(account.accessToken)) {
            throw new IllegalStateException("This account does not have a valid Microsoft access token.");
        }
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(25000);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("Authorization", "Bearer " + account.accessToken);
        return connection;
    }

    private static String readBody(HttpURLConnection connection, int status) throws Exception {
        InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
        if (stream == null) return "";
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) result.append(line);
        }
        return result.toString();
    }

    private static String error(int status, String body) {
        String clean = body == null ? "" : body.trim();
        if (clean.length() > 300) clean = clean.substring(0, 300);
        return "Minecraft profile API returned HTTP " + status + (clean.isEmpty() ? "" : ": " + clean);
    }

    private static void write(OutputStream output, String value) throws Exception {
        output.write(value.getBytes(StandardCharsets.UTF_8));
    }
}
