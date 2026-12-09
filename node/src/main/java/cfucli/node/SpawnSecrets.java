package cfucli.node;

import module java.base;

/** One-time secrets for the windows a trusted window starts itself (audit H1, M1). The window asks its node for one just
 *  before it starts the new process and gives it to that process alone (in its environment); the new process shows it
 *  when it asks for the vault, and only then is the key handed over without the passphrase. Each works once, for two
 *  minutes. This replaces "a direct child running the same program", which any process of the user could forge
 *  (a spoofed parent, or an exec from a hosted shell). */
final class SpawnSecrets {

    static final Duration LIFE = Duration.ofMinutes(2);

    final Map<String, Instant> byHash = new ConcurrentHashMap<>();

    String issue() {
        var b = new byte[32];
        new SecureRandom().nextBytes(b);
        var secret = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        var now = Instant.now();
        byHash.values().removeIf(now::isAfter);
        byHash.put(hash(secret), now.plus(LIFE));
        return secret;
    }

    /** True once for a secret this node issued and that has not run out; it is gone after that. */
    boolean redeem(String secret) {
        if (secret == null || secret.isBlank()) return false;
        var until = byHash.remove(hash(secret.strip()));
        return until != null && Instant.now().isBefore(until);
    }

    static String hash(String secret) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
