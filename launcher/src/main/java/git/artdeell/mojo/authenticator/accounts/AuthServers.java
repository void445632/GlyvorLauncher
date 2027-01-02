package git.artdeell.mojo.authenticator.accounts;

import android.util.Log;

import git.artdeell.mojo.Tools;
import git.artdeell.mojo.utils.FileUtils;
import git.artdeell.mojo.utils.JSONUtils;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class AuthServers {
    private AuthServers() {}

    public static AuthServer discoverAndSave(String input) throws Exception {
        boolean nide8 = input != null && input.trim().matches("(?i)^[0-9a-f]{32}$");
        String baseUrl = normalize(input);
        HttpURLConnection connection = open(baseUrl);
        String apiLocation;
        String body;
        try {
            apiLocation = connection.getHeaderField("x-authlib-injector-api-location");
            int status = connection.getResponseCode();
            if (apiLocation == null || apiLocation.trim().isEmpty()) {
                if (status < 200 || status >= 300) {
                    throw new IOException("Auth server returned HTTP " + status);
                }
                body = read(connection.getInputStream());
            } else {
                body = "";
            }
        } finally {
            connection.disconnect();
        }

        if (apiLocation != null && !apiLocation.trim().isEmpty()) {
            URL resolved = new URL(new URL(baseUrl), apiLocation);
            baseUrl = ensureTrailingSlash(resolved.toString());
            HttpURLConnection metadataConnection = open(baseUrl);
            try {
                int status = metadataConnection.getResponseCode();
                if (status < 200 || status >= 300) {
                    throw new IOException("Auth server metadata returned HTTP " + status);
                }
                body = read(metadataConnection.getInputStream());
            } finally {
                metadataConnection.disconnect();
            }
        }

        JSONObject root = new JSONObject(body);
        JSONObject meta = root.optJSONObject("meta");
        if (meta == null) {
            throw new IOException("This URL does not expose authlib-injector metadata.");
        }

        String name = meta.optString("serverName", "").trim();
        if (name.isEmpty()) {
            name = new URL(baseUrl).getHost();
        }
        JSONObject links = meta.optJSONObject("links");
        String register = nide8
                ? "https://login.mc-user.com:233/" + input.trim()
                : (links == null ? "" : links.optString("register", ""));

        AuthServer server = new AuthServer(ensureTrailingSlash(baseUrl), name, register);
        save(server);
        return server;
    }

    public static List<AuthServer> load() {
        File directory = new File(Tools.DIR_AUTH_SERVERS);
        if (!directory.isDirectory()) return Collections.emptyList();

        File[] files = directory.listFiles();
        if (files == null) return Collections.emptyList();

        List<AuthServer> servers = new ArrayList<>();
        for (File file : files) {
            if (!file.isFile()) continue;
            try {
                AuthServer server = JSONUtils.readFromFile(file, AuthServer.class);
                if (server != null && server.baseUrl != null) servers.add(server);
            } catch (Exception error) {
                Log.w("AuthServers", "Skipping unreadable auth server metadata", error);
            }
        }
        return servers;
    }

    public static void save(AuthServer server) throws IOException {
        File directory = new File(Tools.DIR_AUTH_SERVERS);
        File destination = new File(directory,
                UUID.nameUUIDFromBytes(server.baseUrl.getBytes(StandardCharsets.UTF_8)).toString() + ".json");
        FileUtils.ensureParentDirectory(destination);
        JSONUtils.writeToFile(destination, server);
    }

    private static String normalize(String input) throws IOException {
        if (input == null || input.trim().isEmpty()) throw new IOException("Enter an auth server URL.");
        String value = input.trim();
        if (value.matches("(?i)^[0-9a-f]{32}$")) {
            return "https://auth.mc-user.com:233/" + value + "/";
        }
        if (!value.matches("(?i)^https?://.*")) value = "https://" + value;
        URL url = new URL(value);
        if (!"http".equalsIgnoreCase(url.getProtocol()) && !"https".equalsIgnoreCase(url.getProtocol())) {
            throw new IOException("Only HTTP and HTTPS auth servers are supported.");
        }
        if (url.getHost() == null || url.getHost().isEmpty() || url.getUserInfo() != null) {
            throw new IOException("The auth server URL is invalid.");
        }
        return ensureTrailingSlash(url.toString());
    }

    private static String ensureTrailingSlash(String value) {
        return value.endsWith("/") ? value : value + "/";
    }

    private static HttpURLConnection open(String value) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(value).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(15000);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "GlyvorLauncher");
        return connection;
    }

    private static String read(java.io.InputStream input) throws IOException {
        try (java.io.InputStream stream = input;
             java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toString("UTF-8");
        }
    }
}
