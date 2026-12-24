package kg.ecla.shadowvault.security;

public final class Session implements AutoCloseable {
    private final String username;
    private final Crypto crypto;
    private final boolean passwordLogin;
    private volatile boolean open = true;

    public Session(String username, Crypto crypto, boolean passwordLogin) {
        this.passwordLogin = passwordLogin;
        this.username = username;
        this.crypto = crypto;
    }

    public boolean passwordLogin() { return passwordLogin; }

    public String username() { return username; }

    public boolean isOpen() { return open; }

    public Crypto crypto() {
        if (!open) throw new IllegalStateException("Vault is locked.");
        return crypto;
    }

    @Override
    public void close() {
        open = false;
        crypto.close();
    }
}
