package cfucli.relay;

import module java.base;
import com.fasterxml.jackson.databind.ObjectMapper;

/** {@code ~/cfucli/vault.cfv}: the machine's secrets, encrypted with a key derived from the user's
 *  passphrase (Argon2id, 64 MiB, 3 passes; AES-256-GCM). Vaults made before 2026-12-05 used
 *  PBKDF2-HMAC-SHA256 with 600 000 rounds; they still open, and are moved to Argon2id on that unlock. A shell running as this user can
 *  copy the file, which without the passphrase is noise. The passphrase is never stored; the derived
 *  key lives only in the node that opened the vault. There is no recovery: a forgotten passphrase
 *  means {@link #reset} and pinning the new key again with every contact.
 *  <p>
 *  File: one JSON object, {@code {"v":1,"kdf":"Argon2id","memoryKiB":65536,"passes":3,"lanes":1,"salt","nonce","data"}}
 *  (older: {@code "kdf":"PBKDF2WithHmacSHA256","rounds":600000}),
 *  binary fields base64, {@code data} the encrypted {@link VaultData} JSON. */
public final class Vault {

    public static final String FILE = "vault.cfv";
    static final int ROUNDS = 600_000, SALT = 16, NONCE = 12;
    static final byte[] AAD = "cfucli-vault-v1".getBytes(StandardCharsets.UTF_8);
    static final ObjectMapper JSON = new ObjectMapper();

    /** How the key is made from the passphrase; written into the file so a vault always opens. */
    record Kdf(String name, int rounds, int memoryKiB, int passes, int lanes) {
        static final Kdf ARGON2ID = new Kdf("Argon2id", 0, 65_536, 3, 1);
        static final Kdf PBKDF2 = new Kdf("PBKDF2WithHmacSHA256", ROUNDS, 0, 0, 0);

        static Kdf read(com.fasterxml.jackson.databind.JsonNode n) {
            if ("Argon2id".equals(n.path("kdf").asText()))
                return new Kdf("Argon2id", 0, n.path("memoryKiB").asInt(65_536), n.path("passes").asInt(3), n.path("lanes").asInt(1));
            return new Kdf("PBKDF2WithHmacSHA256", n.path("rounds").asInt(ROUNDS), 0, 0, 0);
        }

        boolean argon() {
            return name.equals("Argon2id");
        }
    }

    final byte[] key, salt;
    final Kdf kdf;
    VaultData data;

    Vault(byte[] key, byte[] salt, Kdf kdf, VaultData data) {
        this.key = key;
        this.salt = salt;
        this.kdf = kdf;
        this.data = data;
    }

    public static Path path() {
        return Home.file(FILE);
    }

    public static boolean exists() {
        return Files.exists(path());
    }

    /** The rule for a new passphrase (user, 2026-12-05): at least 6 characters and not too easy to
     *  guess (littlejlib-weakpass: not blank, no repeats, runs, keyboard walks or common passwords);
     *  no composition rules, so it can be simple and memorable. */
    public static void checkNew(char[] passphrase) {
        littlejlib.weakpass.WeakPass.problem(new String(passphrase), 6, "cfucli").ifPresent(p -> {
            throw new IllegalArgumentException(p);
        });
    }

    public static Vault create(char[] passphrase) {
        if (exists()) throw new IllegalStateException("a vault already exists: unlock it, or cfucli vault reset");
        checkNew(passphrase);
        var salt = random(SALT);
        var v = new Vault(derive(passphrase, salt, Kdf.ARGON2ID), salt, Kdf.ARGON2ID, VaultData.fresh());
        v.save();
        return v;
    }

    public static Vault open(char[] passphrase) {
        try {
            var n = JSON.readTree(Files.readString(path(), StandardCharsets.UTF_8));
            var dec = Base64.getDecoder();
            var salt = dec.decode(n.path("salt").asText());
            var kdf = Kdf.read(n);
            var key = derive(passphrase, salt, kdf);
            var plain = cipher(Cipher.DECRYPT_MODE, key, dec.decode(n.path("nonce").asText())).doFinal(dec.decode(n.path("data").asText()));
            var data = JSON.readValue(plain, VaultData.class);
            if (kdf.argon()) return new Vault(key, salt, kdf, data);
            // An older vault: the right passphrase is in hand, so move it to Argon2id now.
            var fresh = random(SALT);
            var moved = new Vault(derive(passphrase, fresh, Kdf.ARGON2ID), fresh, Kdf.ARGON2ID, data);
            moved.save();
            return moved;
        } catch (AEADBadTagException e) {
            throw new SecurityException("wrong passphrase");
        } catch (NoSuchFileException e) {
            throw new IllegalStateException("no vault yet: cfucli unlock creates one");
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("cannot read " + path() + ": " + e.getMessage(), e);
        }
    }

    /** Opens the vault with the key another cfucli process holds it open with, handed over after the
     *  human approved that in the window (PRP 000W): this process then needs no passphrase. */
    public static Vault openWithKey(byte[] key) {
        try {
            var n = JSON.readTree(Files.readString(path(), StandardCharsets.UTF_8));
            var dec = Base64.getDecoder();
            var plain = cipher(Cipher.DECRYPT_MODE, key, dec.decode(n.path("nonce").asText())).doFinal(dec.decode(n.path("data").asText()));
            return new Vault(key.clone(), dec.decode(n.path("salt").asText()), Kdf.read(n), JSON.readValue(plain, VaultData.class));
        } catch (AEADBadTagException e) {
            throw new SecurityException("the key handed over does not open this vault");
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("cannot read " + path() + ": " + e.getMessage(), e);
        }
    }

    /** The key this vault is open with, to hand to another cfucli process the human approved. */
    public byte[] handoverKey() {
        return key.clone();
    }

    /** Moves the old vault aside (never deletes it) and leaves none, so the next unlock creates one. */
    public static Path reset() {
        var aside = path().resolveSibling(FILE + "." + Instant.now().toString().replace(':', '-') + ".old");
        try {
            Files.move(path(), aside);
            return aside;
        } catch (IOException e) {
            throw new UncheckedIOException("cannot move " + path() + " aside", e);
        }
    }

    /** Every change to the vault made through the node asks the passphrase again: a shell running as
     *  this user can reach the node, but does not know it. */
    public void require(char[] passphrase) {
        if (!MessageDigest.isEqual(key, derive(passphrase, salt, kdf))) throw new SecurityException("wrong passphrase");
    }

    /** A new key under a new salt; the contents stay. */
    public synchronized Vault changePassphrase(char[] old, char[] fresh) {
        require(old);
        checkNew(fresh);
        var salt = random(SALT);
        var v = new Vault(derive(fresh, salt, Kdf.ARGON2ID), salt, Kdf.ARGON2ID, data);
        v.save();
        return v;
    }

    public VaultData data() {
        return data;
    }

    /** Refused when the file on disk is no longer under this key (another cfucli process changed the
     *  passphrase): writing anyway would put the vault back under the old passphrase. */
    public synchronized void update(VaultData d) {
        try {
            var onDisk = Base64.getDecoder().decode(JSON.readTree(Files.readString(path(), StandardCharsets.UTF_8)).path("salt").asText());
            if (!MessageDigest.isEqual(onDisk, salt))
                throw new IllegalStateException("the passphrase was changed by another cfucli on this machine: unlock this one again");
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + path() + ": " + e.getMessage(), e);
        }
        data = d;
        save();
    }

    public MachineKey machineKey() {
        return MachineKey.of(data);
    }

    synchronized void save() {
        try {
            var nonce = random(NONCE);
            var enc = Base64.getEncoder();
            var n = JSON.createObjectNode().put("v", 1).put("kdf", kdf.name());
            if (kdf.argon()) n.put("memoryKiB", kdf.memoryKiB()).put("passes", kdf.passes()).put("lanes", kdf.lanes());
            else n.put("rounds", kdf.rounds());
            n.put("salt", enc.encodeToString(salt)).put("nonce", enc.encodeToString(nonce))
                    .put("data", enc.encodeToString(cipher(Cipher.ENCRYPT_MODE, key, nonce).doFinal(JSON.writeValueAsBytes(data))));
            var tmp = path().resolveSibling(FILE + ".tmp");
            Files.writeString(tmp, n.toPrettyString(), StandardCharsets.UTF_8);
            Files.move(tmp, path(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("cannot write " + path() + ": " + e.getMessage(), e);
        }
    }

    static Cipher cipher(int mode, byte[] key, byte[] nonce) throws GeneralSecurityException {
        var c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        c.updateAAD(AAD);
        return c;
    }

    static byte[] derive(char[] passphrase, byte[] salt, Kdf kdf) {
        if (!kdf.argon()) return derive(passphrase, salt, kdf.rounds());
        var bytes = StandardCharsets.UTF_8.encode(java.nio.CharBuffer.wrap(passphrase));
        var plain = new byte[bytes.remaining()];
        bytes.get(plain);
        try {
            return com.password4j.Argon2Function.getInstance(kdf.memoryKiB(), kdf.passes(), kdf.lanes(), 32, com.password4j.types.Argon2.ID)
                    .hash(plain, salt).getBytes();
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    static byte[] derive(char[] passphrase, byte[] salt, int rounds) {
        try {
            var spec = new PBEKeySpec(passphrase, salt, rounds, 256);
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            } finally {
                spec.clearPassword();
            }
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] random(int n) {
        var b = new byte[n];
        new SecureRandom().nextBytes(b);
        return b;
    }
}
