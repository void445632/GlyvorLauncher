package git.artdeell.mojo.authenticator.accounts;

public final class AuthServerProfile {
    public final String id;
    public final String name;

    public AuthServerProfile(String id, String name) {
        this.id = id;
        this.name = name;
    }

    @Override
    public String toString() {
        return name;
    }
}
