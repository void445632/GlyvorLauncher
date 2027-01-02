package git.artdeell.mojo.authenticator.listener;

import git.artdeell.mojo.authenticator.accounts.Account;
import git.artdeell.mojo.authenticator.accounts.AuthServerProfile;
import java.util.List;

public interface LoginListener{
    void onLoginDone(Account account);
    void onLoginError(Throwable errorMessage);
    void onLoginProgress(int step);
    void setMaxLoginProgress(int max);

    default void onDeviceCodeReceived(String verificationUrl, String userCode) {}

    default boolean isLoginCancelled() { return false; }

    default void onProfileSelectionRequired(List<AuthServerProfile> profiles, ProfileSelectionCallback callback) {
        callback.onSelected(profiles == null || profiles.isEmpty() ? null : profiles.get(0));
    }

    interface ProfileSelectionCallback {
        void onSelected(AuthServerProfile profile);
    }
}
