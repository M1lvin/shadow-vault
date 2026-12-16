package kg.ecla.shadowvault.security;

public final class Session implements AutoCloseable {
    private final String username;
    private final Crypto crypto;
    private volatile boolean open = true;

    public Session(String username, Crypto crypto) {
        this.username = username;
        this.crypto = crypto;
    }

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
