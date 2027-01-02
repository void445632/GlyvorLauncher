package git.artdeell.mojo.authenticator.accounts;

import androidx.annotation.Keep;

@Keep
public final class AuthServer {
    public String baseUrl;
    public String serverName;
    public String register;

    public AuthServer() {}

    public AuthServer(String baseUrl, String serverName, String register) {
        this.baseUrl = baseUrl;
        this.serverName = serverName;
        this.register = register;
    }

    @Override
    public String toString() {
        return serverName == null || serverName.trim().isEmpty() ? baseUrl : serverName;
    }
}
