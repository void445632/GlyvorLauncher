package git.artdeell.mojo.authenticator.impl;

import static git.artdeell.mojo.GlyvorApplication.sExecutorService;

import android.util.ArrayMap;
import android.util.Log;

import androidx.annotation.NonNull;

import com.kdt.mcgui.ProgressLayout;

import git.artdeell.mojo.R;
import git.artdeell.mojo.BuildConfig;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.authenticator.AuthType;
import git.artdeell.mojo.authenticator.BackgroundLogin;
import git.artdeell.mojo.authenticator.accounts.Accounts;
import git.artdeell.mojo.authenticator.listener.LoginListener;
import git.artdeell.mojo.authenticator.model.OAuthTokenResponse;
import git.artdeell.mojo.authenticator.accounts.Account;
import git.artdeell.mojo.utils.PresentableException;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ProtocolException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.Callable;

/** Allow to perform a background login on a given account */
public class MicrosoftBackgroundLogin implements BackgroundLogin{
    public static final BackgroundLogin.Creator CREATOR = MicrosoftBackgroundLogin::new;

    private static final String authTokenUrl = "https://login.live.com/oauth20_token.srf";
    private static final String xblAuthUrl = "https://user.auth.xboxlive.com/user/authenticate";
    private static final String xstsAuthUrl = "https://xsts.auth.xboxlive.com/xsts/authorize";
    private static final String mcLoginUrl = "https://api.minecraftservices.com/authentication/login_with_xbox";
    private static final String mcProfileUrl = "https://api.minecraftservices.com/minecraft/profile";
    private static final String mcStoreUrl = "https://api.minecraftservices.com/entitlements/mcstore";

    private static final Map<Long, Integer> XSTS_ERRORS;
    static {
        XSTS_ERRORS = new ArrayMap<>();
        XSTS_ERRORS.put(2148916233L, R.string.xerr_no_account);
        XSTS_ERRORS.put(2148916235L, R.string.xerr_not_available);
        XSTS_ERRORS.put(2148916236L ,R.string.xerr_adult_verification);
        XSTS_ERRORS.put(2148916237L ,R.string.xerr_adult_verification);
        XSTS_ERRORS.put(2148916238L ,R.string.xerr_child);
    }

    /* Fields used to fill the account  */
    public String msRefreshToken;
    public String mcName;
    public String mcToken;
    public String mcUuid;
    public String msXsts;
    public boolean doesOwnGame;
    public long expiresAt;

    private MicrosoftBackgroundLogin() {}

    private void acquireAccountDetails(
            @NonNull LoginListener loginListener, Callable<Void> continuation,
            String code, boolean isRefresh
    ) {
        ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE, 0);
        sExecutorService.execute(() -> {
            loginListener.setMaxLoginProgress(5);
            try {
                notifyProgress(loginListener, 1);
                String accessToken = isRefresh ? acquireAccessToken(true, code) : acquireDeviceCodeToken(loginListener);
                notifyProgress(loginListener, 2);
                String xboxLiveToken = acquireXBLToken(accessToken);
                notifyProgress(loginListener, 3);
                String[] xsts = acquireXsts(xboxLiveToken);
                notifyProgress(loginListener, 4);
                String token = acquireToken(xsts[0], xsts[1]);
                notifyProgress(loginListener, 5);
                fetchOwnedItems(token);
                checkProfile(token);
                msXsts  = xsts[0];
                continuation.call();
            }catch (Exception e){
                if (!loginListener.isLoginCancelled()) {
                    Log.e("MicroAuth", "Exception thrown during authentication", e);
                    Tools.runOnUiThread(()->loginListener.onLoginError(e));
                }
            } finally {
                ProgressLayout.clearProgress(ProgressLayout.AUTHENTICATE);
            }
        });
    }

    private void fillAccount(Account acc) {
        acc.xuid = msXsts;
        acc.accessToken = mcToken;
        acc.username = mcName;
        acc.profileId = mcUuid;
        acc.authType = AuthType.MICROSOFT;
        acc.refreshToken = msRefreshToken;
        acc.expiresAt = expiresAt;
        acc.updateSkinFace();
    }

    @Override
    public void createAccount(@NonNull LoginListener loginListener, String code) {
        acquireAccountDetails(loginListener, ()->{
            Account account = Accounts.create(this::fillAccount);
            Tools.runOnUiThread(() -> loginListener.onLoginDone(account));
            return null;
        }, code, false);
    }

    @Override
    public void refreshAccount(@NonNull LoginListener loginListener, Account account) {
        acquireAccountDetails(loginListener, ()->{
            if(doesOwnGame) fillAccount(account);
            account.save();
            Tools.runOnUiThread(() -> loginListener.onLoginDone(account));
            return null;
        }, account.refreshToken, true);
    }

    private String acquireAccessToken(boolean isRefresh, String refreshToken) throws IOException, PresentableException {
        String clientId = BuildConfig.OAUTH_CLIENT_ID;
        if (clientId == null || clientId.trim().isEmpty()) {
            throw new IOException("Microsoft OAuth client ID is not configured. Add the OAUTH_CLIENT_ID GitHub secret.");
        }

        // ZL2 PE uses the Live OAuth refresh endpoint for both existing and newly
        // issued Microsoft refresh tokens; keep that behaviour for account compatibility.
        String formData = encodeForm(
                "client_id", clientId,
                "refresh_token", refreshToken,
                "grant_type", "refresh_token"
        );
        HttpResult result = requestForm("https://login.live.com/oauth20_token.srf", formData);
        if (result.status < 200 || result.status >= 300) {
            throw new IOException("Microsoft token refresh failed: " + result.body);
        }
        try {
            JSONObject response = new JSONObject(result.body);
            msRefreshToken = response.optString("refresh_token", refreshToken);
            return response.getString("access_token");
        } catch (JSONException error) {
            throw new IOException("Microsoft returned an invalid refresh-token response.", error);
        }
    }

    private String acquireDeviceCodeToken(@NonNull LoginListener listener) throws Exception {
        String clientId = BuildConfig.OAUTH_CLIENT_ID;
        if (clientId == null || clientId.trim().isEmpty()) {
            throw new IOException("Microsoft OAuth client ID is not configured. Add the OAUTH_CLIENT_ID GitHub secret.");
        }

        String scope = "XboxLive.signin offline_access openid profile email";
        HttpResult deviceResult = requestForm(
                "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode",
                encodeForm("client_id", clientId, "scope", scope)
        );
        if (deviceResult.status < 200 || deviceResult.status >= 300) {
            throw new IOException("Could not request a Microsoft device code: " + deviceResult.body);
        }

        JSONObject device = new JSONObject(deviceResult.body);
        String deviceCode = device.optString("device_code", "");
        String userCode = device.optString("user_code", "");
        String verificationUrl = device.optString("verification_uri", "https://microsoft.com/devicelogin");
        if (deviceCode.isEmpty() || userCode.isEmpty()) {
            throw new IOException("Microsoft returned an incomplete device-code response.");
        }

        Tools.runOnUiThread(() -> listener.onDeviceCodeReceived(verificationUrl, userCode));

        long expiresAt = System.currentTimeMillis() + device.optLong("expires_in", 900) * 1000L;
        int interval = Math.max(1, device.optInt("interval", 5));
        int consecutiveFailures = 0;

        while (System.currentTimeMillis() < expiresAt) {
            if (Thread.currentThread().isInterrupted() || listener.isLoginCancelled()) {
                throw new IOException("Microsoft sign-in was cancelled.");
            }
            Thread.sleep(interval * 1000L);

            HttpResult tokenResult;
            try {
                tokenResult = requestForm(
                        "https://login.microsoftonline.com/consumers/oauth2/v2.0/token",
                        encodeForm(
                                "grant_type", "urn:ietf:params:oauth:grant-type:device_code",
                                "device_code", deviceCode,
                                "client_id", clientId
                        )
                );
            } catch (IOException networkError) {
                consecutiveFailures++;
                if (consecutiveFailures >= 5 || System.currentTimeMillis() + interval * 1000L >= expiresAt) {
                    throw networkError;
                }
                continue;
            }

            if (tokenResult.status >= 500 || tokenResult.status == 429) {
                consecutiveFailures++;
                if (consecutiveFailures >= 5) {
                    throw new IOException("Microsoft device-code polling failed repeatedly (HTTP " + tokenResult.status + ").");
                }
                continue;
            }

            JSONObject response;
            try {
                response = new JSONObject(tokenResult.body);
            } catch (JSONException invalidResponse) {
                throw new IOException("Microsoft returned an invalid device-code response (HTTP " + tokenResult.status + ").", invalidResponse);
            }
            consecutiveFailures = 0;
            if (tokenResult.status >= 200 && tokenResult.status < 300
                    && "Bearer".equalsIgnoreCase(response.optString("token_type"))) {
                consecutiveFailures = 0;
                String accessToken = response.optString("access_token", "");
                if (accessToken.isEmpty()) throw new IOException("Microsoft returned an empty access token.");
                msRefreshToken = response.optString("refresh_token", "");
                if (msRefreshToken.isEmpty()) throw new IOException("Microsoft did not return a refresh token.");
                return accessToken;
            }

            String error = response.optString("error", "");
            if ("authorization_pending".equals(error)) {
                continue;
            } else if ("slow_down".equals(error)) {
                interval += 1;
                continue;
            } else if ("authorization_declined".equals(error)) {
                throw new IOException("Microsoft sign-in was declined.");
            } else if ("expired_token".equals(error)) {
                throw new IOException("The Microsoft sign-in code expired. Please try again.");
            } else if ("bad_verification_code".equals(error)) {
                throw new IOException("Microsoft rejected the device code.");
            }
            throw new IOException("Microsoft device-code sign-in failed: " +
                    response.optString("error_description", error.isEmpty() ? tokenResult.body : error));
        }

        throw new IOException("The Microsoft sign-in code expired before authorization was completed.");
    }

    private static final class HttpResult {
        final int status;
        final String body;

        HttpResult(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    private static HttpResult requestForm(String endpoint, String formData) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(20000);
        connection.setUseCaches(false);
        connection.setDoInput(true);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8");
        connection.setRequestProperty("Accept", "application/json");
        try {
            try (OutputStream output = connection.getOutputStream()) {
                output.write(formData.getBytes(StandardCharsets.UTF_8));
            }
            int status = connection.getResponseCode();
            java.io.InputStream input = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String body = input == null ? "" : Tools.read(input);
            return new HttpResult(status, body);
        } finally {
            connection.disconnect();
        }
    }

    private static String encodeForm(String... values) throws IOException {
        if (values.length % 2 != 0) throw new IllegalArgumentException("Form values must be key/value pairs.");
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < values.length; i += 2) {
            if (result.length() > 0) result.append('&');
            result.append(java.net.URLEncoder.encode(values[i], "UTF-8"));
            result.append('=');
            result.append(java.net.URLEncoder.encode(values[i + 1], "UTF-8"));
        }
        return result.toString();
    }

    private String acquireXBLToken(String accessToken) throws IOException, JSONException, PresentableException {
        try {
            return acquireXBLTokenWithTicket("d=" + accessToken);
        } catch (Exception firstAttempt) {
            Log.w("MicrosoftLogin", "Retrying Xbox Live authentication without the d= ticket prefix", firstAttempt);
            return acquireXBLTokenWithTicket(accessToken);
        }
    }

    private String acquireXBLTokenWithTicket(String ticket) throws IOException, JSONException, PresentableException {

        URL url = new URL(xblAuthUrl);

        JSONObject data = new JSONObject();
        JSONObject properties = new JSONObject();
        properties.put("AuthMethod", "RPS");
        properties.put("SiteName", "user.auth.xboxlive.com");
        properties.put("RpsTicket", ticket);
        data.put("Properties",properties);
        data.put("RelyingParty", "http://auth.xboxlive.com");
        data.put("TokenType", "JWT");

        String req = data.toString();
        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        setCommonProperties(conn, req);
        conn.connect();

        try(OutputStream wr = conn.getOutputStream()) {
            wr.write(req.getBytes(StandardCharsets.UTF_8));
        }
        if(conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
            JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
            conn.disconnect();
            Log.i("MicrosoftLogin", "Xbox Live authentication succeeded");
            return jo.getString("Token");
            //acquireXsts(jo.getString("Token"));
        }else{
            throw CommonLoginUtils.getResponseThrowable(conn);
        }
    }

    /** @return [uhs, token]*/
    private @NonNull String[] acquireXsts(String xblToken) throws IOException, JSONException, PresentableException {
        URL url = new URL(xstsAuthUrl);

        JSONObject data = new JSONObject();
        JSONObject properties = new JSONObject();
        properties.put("SandboxId", "RETAIL");
        properties.put("UserTokens", new JSONArray(Collections.singleton(xblToken)));
        data.put("Properties", properties);
        data.put("RelyingParty", "rp://api.minecraftservices.com/");
        data.put("TokenType", "JWT");

        String req = data.toString();
        Log.d("MicroAuth", "Requesting Xbox authorization");
        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        setCommonProperties(conn, req);
        Log.i("MicroAuth", conn.getRequestMethod());
        conn.connect();

        try(OutputStream wr = conn.getOutputStream()) {
            wr.write(req.getBytes(StandardCharsets.UTF_8));
        }

        if(conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
            JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
            String uhs = jo.getJSONObject("DisplayClaims").getJSONArray("xui").getJSONObject(0).getString("uhs");
            String token = jo.getString("Token");
            conn.disconnect();
            Log.i("MicrosoftLogin", "Xbox authorization succeeded");
            return new String[]{uhs, token};
            //acquireMinecraftToken(uhs,jo.getString("Token"));
        }else if(conn.getResponseCode() == 401) {
            String responseContents = Tools.read(conn.getErrorStream());
            JSONObject jo = new JSONObject(responseContents);
            long xerr = jo.optLong("XErr", -1);
            Integer locale_id = XSTS_ERRORS.get(xerr);
            if(locale_id != null) {
                throw new PresentableException(new RuntimeException(responseContents), locale_id);
            }
            throw new PresentableException(new RuntimeException(responseContents), R.string.xerr_unknown, xerr);
        }else{
            throw CommonLoginUtils.getResponseThrowable(conn);
        }
    }

    private String acquireToken(String xblUhs, String xblXsts) throws IOException, JSONException, PresentableException {
        URL url = new URL(mcLoginUrl);

        JSONObject data = new JSONObject();
        data.put("identityToken", "XBL3.0 x=" + xblUhs + ";" + xblXsts);

        String req = data.toString();
        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        setCommonProperties(conn, req);
        conn.connect();

        try(OutputStream wr = conn.getOutputStream()) {
            wr.write(req.getBytes(StandardCharsets.UTF_8));
        }

        if(conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
            JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
            expiresAt = System.currentTimeMillis() + jo.optLong("expires_in", 86400L) * 1000L;
            conn.disconnect();
            Log.i("MicrosoftLogin", "Minecraft service authentication succeeded");
            mcToken = jo.getString("access_token");
            //checkMcProfile(jo.getString("access_token"));
            return jo.getString("access_token");
        }else{
            throw CommonLoginUtils.getResponseThrowable(conn);
        }
    }

    private void fetchOwnedItems(String mcAccessToken) throws IOException, JSONException, PresentableException {
        URL url = new URL(mcStoreUrl);

        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        conn.setRequestProperty("Authorization", "Bearer " + mcAccessToken);
        conn.setUseCaches(false);
        conn.connect();
        if(conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) {
            throw CommonLoginUtils.getResponseThrowable(conn);
        }
        String responseBody = Tools.read(conn.getInputStream());
        conn.disconnect();
        JSONObject entitlements = new JSONObject(responseBody);
        JSONArray items = entitlements.optJSONArray("items");
        if (items == null || items.length() == 0) {
            throw new PresentableException(new IOException("No Minecraft entitlement was returned."), R.string.mc_not_owned);
        }
    }

    private void checkProfile(String mcAccessToken) throws IOException, JSONException, PresentableException {
        URL url = new URL(mcProfileUrl);

        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        conn.setRequestProperty("Authorization", "Bearer " + mcAccessToken);
        conn.setUseCaches(false);
        conn.connect();

        if(conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
            String s= Tools.read(conn.getInputStream());
            conn.disconnect();
            Log.i("MicrosoftLogin", "Minecraft profile verified");
            JSONObject jsonObject = new JSONObject(s);
            String name = (String) jsonObject.get("name");
            String uuid = (String) jsonObject.get("id");
            String uuidDashes = uuid.replaceFirst(
                    "(\\p{XDigit}{8})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}+)", "$1-$2-$3-$4-$5"
            );
            doesOwnGame = true;


            mcName=name;
            mcUuid=uuidDashes;
        }else{
            Log.i("MicrosoftLogin","It seems that this Microsoft Account does not own the game.");
            doesOwnGame = false;
            throw new PresentableException(new RuntimeException(conn.getResponseMessage()), R.string.mc_not_owned);
            //throwResponseError(conn);
        }
    }

    /** Wrapper to ease notifying the listener */
    private void notifyProgress(LoginListener listener, int step){
        Tools.runOnUiThread(() -> listener.onLoginProgress(step));
        ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE, step*20);
    }


    /** Set common properties for the connection. Given that all requests are POST, interactivity is always enabled */
    private static void setCommonProperties(HttpURLConnection conn, String formData) {
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("charset", "utf-8");
        try {
            conn.setRequestProperty("Content-Length", Integer.toString(formData.getBytes(StandardCharsets.UTF_8).length));
            conn.setRequestMethod("POST");
        }catch (ProtocolException e) {
            Log.e("MicrosoftAuth", e.toString());
        }
        conn.setUseCaches(false);
        conn.setDoInput(true);
        conn.setDoOutput(true);
    }
}
