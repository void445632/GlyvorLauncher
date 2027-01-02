package git.artdeell.mojo.authenticator.impl;

import static git.artdeell.mojo.GlyvorApplication.sExecutorService;

import android.util.Log;

import com.kdt.mcgui.ProgressLayout;

import git.artdeell.mojo.Tools;
import git.artdeell.mojo.authenticator.AuthType;
import git.artdeell.mojo.authenticator.accounts.Account;
import git.artdeell.mojo.authenticator.accounts.Accounts;
import git.artdeell.mojo.authenticator.accounts.AuthServer;
import git.artdeell.mojo.authenticator.accounts.AuthServerProfile;
import git.artdeell.mojo.authenticator.accounts.AuthServers;
import git.artdeell.mojo.authenticator.listener.LoginListener;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class AuthServerBackgroundLogin implements git.artdeell.mojo.authenticator.BackgroundLogin {
    public static final git.artdeell.mojo.authenticator.BackgroundLogin.Creator CREATOR = AuthServerBackgroundLogin::new;
    public AuthServerBackgroundLogin() {}

    @Override
    public void createAccount(LoginListener listener, String ignored) {
        listener.onLoginError(new UnsupportedOperationException("Use the custom auth-server login form."));
    }

    @Override
    public void refreshAccount(LoginListener listener, Account account) {
        refresh(listener, account);
    }

    public static void createAccount(LoginListener listener, String[] credentials) {
        if (credentials == null || credentials.length < 3) {
            listener.onLoginError(new IllegalArgumentException("Missing auth server login details."));
            return;
        }
        final String serverUrl = credentials[0];
        final String username = credentials[1];
        final String password = credentials[2];

        ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE, 0);
        listener.setMaxLoginProgress(3);
        sExecutorService.execute(() -> {
            try {
                notifyProgress(listener, 1);
                AuthServer server = AuthServers.discoverAndSave(serverUrl);
                String clientToken = UUID.nameUUIDFromBytes(
                        "Glyvor Launcher".getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
                JSONObject request = new JSONObject();
                request.put("agent", new JSONObject().put("name", "Minecraft").put("version", 1));
                request.put("username", username);
                request.put("password", password);
                request.put("clientToken", clientToken);
                request.put("requestUser", true);

                notifyProgress(listener, 2);
                JSONObject response = post(server.baseUrl + "authserver/authenticate", request);
                String accessToken = response.optString("accessToken", "");
                if (accessToken.isEmpty()) throw new IOException("The auth server did not return an access token.");

                JSONObject selected = response.optJSONObject("selectedProfile");
                if (selected != null) {
                    complete(listener, server, username, accessToken,
                            response.optString("clientToken", clientToken),
                            new AuthServerProfile(selected.optString("id"), selected.optString("name")));
                    return;
                }

                JSONArray available = response.optJSONArray("availableProfiles");
                if (available == null || available.length() == 0) {
                    throw new IOException("The auth server returned no Minecraft profiles.");
                }

                List<AuthServerProfile> profiles = new ArrayList<>();
                for (int i = 0; i < available.length(); i++) {
                    JSONObject profile = available.optJSONObject(i);
                    if (profile == null) continue;
                    String id = profile.optString("id", "");
                    String name = profile.optString("name", "");
                    if (!id.isEmpty() && !name.isEmpty()) profiles.add(new AuthServerProfile(id, name));
                }
                if (profiles.isEmpty()) throw new IOException("The auth server returned invalid profiles.");

                final String token = accessToken;
                final String returnedClientToken = response.optString("clientToken", clientToken);
                Tools.runOnUiThread(() -> listener.onProfileSelectionRequired(profiles, profile -> {
                    if (profile == null) {
                        listener.onLoginError(new IOException("Profile selection was cancelled."));
                        return;
                    }
                    sExecutorService.execute(() -> {
                        try {
                            complete(listener, server, username, token, returnedClientToken, profile);
                        } catch (Exception error) {
                            Tools.runOnUiThread(() -> listener.onLoginError(error));
                        }
                    });
                }));
            } catch (Exception error) {
                Log.e("AuthServerLogin", "Auth server login failed", error);
                Tools.runOnUiThread(() -> listener.onLoginError(error));
            } finally {
                ProgressLayout.clearProgress(ProgressLayout.AUTHENTICATE);
            }
        });
    }

    private static void complete(LoginListener listener, AuthServer server, String username,
                                 String accessToken, String clientToken, AuthServerProfile profile) throws Exception {
        notifyProgress(listener, 3);
        Account account = Accounts.create(value -> {
            value.accessToken = accessToken;
            value.clientToken = clientToken;
            value.username = profile.name;
            value.profileId = normalizeUuid(profile.id);
            value.refreshToken = "0";
            value.authType = AuthType.AUTH_SERVER;
            value.expiresAt = System.currentTimeMillis() + 12L * 60L * 60L * 1000L;
            value.authServerUrl = server.baseUrl;
            value.authServerName = server.serverName;
            value.authServerUsername = username;
        });
        Tools.runOnUiThread(() -> listener.onLoginDone(account));
    }

    private static void refresh(LoginListener listener, Account account) {
        ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE, 0);
        listener.setMaxLoginProgress(1);
        sExecutorService.execute(() -> {
            try {
                JSONObject selected = new JSONObject()
                        .put("name", account.username)
                        .put("id", account.profileId.replace("-", ""));
                JSONObject request = new JSONObject()
                        .put("accessToken", account.accessToken)
                        .put("clientToken", account.clientToken)
                        .put("selectedProfile", selected);
                JSONObject response = post(account.authServerUrl + "authserver/refresh", request);
                String token = response.optString("accessToken", "");
                if (token.isEmpty()) throw new IOException("The auth server did not return a refreshed access token.");
                account.accessToken = token;
                account.expiresAt = System.currentTimeMillis() + 12L * 60L * 60L * 1000L;
                account.save();
                Tools.runOnUiThread(() -> listener.onLoginDone(account));
            } catch (Exception error) {
                Log.e("AuthServerLogin", "Auth server refresh failed", error);
                Tools.runOnUiThread(() -> listener.onLoginError(error));
            } finally {
                ProgressLayout.clearProgress(ProgressLayout.AUTHENTICATE);
            }
        });
    }

    private static JSONObject post(String endpoint, JSONObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(25000);
        connection.setUseCaches(false);
        connection.setDoInput(true);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        connection.setRequestProperty("Accept", "application/json");
        byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
        try {
            try (OutputStream output = connection.getOutputStream()) {
                output.write(data);
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String response = stream == null ? "" : read(stream);
            if (status < 200 || status >= 300) {
                String message = response;
                try {
                    JSONObject json = new JSONObject(response);
                    message = json.optString("errorMessage", json.optString("error", json.optString("message", response)));
                } catch (Exception ignored) {}
                throw new IOException("Auth server HTTP " + status + ": " + message);
            }
            return new JSONObject(response);
        } finally {
            connection.disconnect();
        }
    }

    private static String read(InputStream input) throws IOException {
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toString("UTF-8");
        }
    }

    private static String normalizeUuid(String value) {
        String uuid = value == null ? "" : value.replace("-", "").trim();
        if (!uuid.matches("(?i)^[0-9a-f]{32}$")) {
            throw new IllegalArgumentException("The auth server returned an invalid profile UUID.");
        }
        return uuid.substring(0, 8) + "-" + uuid.substring(8, 12) + "-" +
                uuid.substring(12, 16) + "-" + uuid.substring(16, 20) + "-" + uuid.substring(20);
    }

    private static void notifyProgress(LoginListener listener, int step) {
        Tools.runOnUiThread(() -> listener.onLoginProgress(step));
        ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE, step * 100 / 3);
    }
}
