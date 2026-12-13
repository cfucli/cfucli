package cfucli.relay;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** {@code ~/cfucli/vault.cfv}: the machine's secrets, encrypted with a key derived from the user's
 *  passphrase (Argon2id, 64 MiB, 3 passes; AES-256-GCM). Vaults made before 2026-12-05 used
 *  PBKDF2-HMAC-SHA256 with 600 000 rounds; they still open, and are moved to Argon2id on that unlock. A shell running as this user can
 *  copy the file, which without the passphrase is noise. The passphrase is never stored; the derived
 *  key lives only in the processes that opened the vault. There is no recovery: a forgotten passphrase
 *  means {@link #reset} and pinning the new key again with every contact.
 *  <p>
 *  Several cfucli processes may hold it open at once (a node, a window's own node, one the key was
 *  handed to): {@link #data} picks up a file another one changed, and every write is a
 *  {@link #change} applied to what is on disk at that moment ({@link VaultFile}).
 *  <p>
 *  File: one JSON object, {@code {"v":1,"kdf":"Argon2id","memoryKiB":65536,"passes":3,"lanes":1,"salt","nonce","data"}}
 *  (older: {@code "kdf":"PBKDF2WithHmacSHA256","rounds":600000}),
 *  binary fields base64, {@code data} the encrypted {@link VaultData} JSON. */
public final class Vault {

    public static final String FILE = "vault.cfv";
    static final int SALT = 16, NONCE = 12;
    static final byte[] AAD = "cfucli-vault-v1".getBytes(StandardCharsets.UTF_8), AAD_TEST = "cfucli-vault-v1|test".getBytes(StandardCharsets.UTF_8);
    static final ObjectMapper JSON = new ObjectMapper();

    final byte[] key, salt;
    final VaultKdf kdf;
    VaultData data;
    String nonce;
    FileTime seen;
    /** The highest revision this process has seen or written (audit L1): an older copy of the file put back is refused. */
    long highest;
    static final String REVISION = "vault-revision";
    /** The test mark (PRP 001C): {"test":true} in the file header, in the clear so a cfucli can refuse a real vault BEFORE it
     *  asks a passphrase or derives a key, and authenticated: it is bound into the AEAD's associated data (AAD_TEST), so a mark
     *  forged onto a real vault, or removed from a marked one, fails the tag. Set only by {@link #markTest} (passphrase proved
     *  by the node) or at creation, and written by every later write of this vault. An earlier cfucli reads the file with the
     *  plain AAD, so a marked file fails its tag there: it refuses, with its "wrong passphrase" message. */
    volatile boolean test;

    Vault(byte[] key, byte[] salt, VaultKdf kdf, VaultData data) {
        this.key = key;
        this.salt = salt;
        this.kdf = kdf;
        this.data = data;
        this.highest = revisionOf(data);
    }

    public static Path path() {
        return Home.file(FILE);
    }

    public static boolean exists() {
        return Files.exists(path());
    }

    static final String MADE = "vault.made";

    /** Whether a vault was ever made in this home (audit C1): the file itself, one a reset put aside, or the mark left
     *  when one was made or opened. Only a home with none of them is new, where nobody has a passphrase to prove. */
    public static boolean everMade() {
        if (exists() || Files.exists(Home.file(MADE))) return true;
        try (var files = Files.list(Home.dir())) {
            return files.map(f -> f.getFileName().toString()).anyMatch(n -> n.startsWith(FILE + ".") && n.endsWith(".old"));
        } catch (IOException e) {
            return true;
        }
    }

    static void markMade() {
        try {
            var mark = Home.file(MADE);
            if (!Files.exists(mark)) Files.writeString(mark, "a cfucli vault was made in this home\n");
        } catch (IOException | RuntimeException ignored) {
        }
    }

    /** Shortest passphrase accepted for a NEW vault or a changed passphrase (audit M7, 2026-12-11; user 2026-12-13: back to 6, ten was too long to type:
     *  6 was within reach of an offline attack on a stolen vault file). A vault made earlier with a
     *  shorter one keeps opening: this is checked only when a passphrase is chosen. */
    public static final int MIN_LENGTH = 6;

    /** The rule for a new passphrase (user, 2026-12-05; length raised 2026-12-11): at least
     *  {@link #MIN_LENGTH} characters and not too easy to guess (littlejlib-weakpass: not blank, no
     *  repeats, runs, keyboard walks or common passwords); no composition rules, so a few ordinary
     *  words are enough. */
    public static void checkNew(char[] passphrase) {
        littlejlib.weakpass.WeakPass.problem(new String(passphrase), MIN_LENGTH, "cfucli").ifPresent(p -> {
            throw new IllegalArgumentException(p);
        });
    }

    public static Vault create(char[] passphrase) {
        return create(passphrase, false);
    }

    /** {@code test}: made as a test vault ({@link #isTest}), for scripts that start cfucli under a java agent. */
    public static Vault create(char[] passphrase, boolean test) {
        if (exists()) throw new IllegalStateException("a vault already exists: unlock it, or cfucli vault reset");
        checkNew(passphrase);
        return VaultFile.locked(() -> {
            if (exists()) throw new IllegalStateException("a vault already exists: unlock it, or cfucli vault reset");
            var salt = random(SALT);
            var v = new Vault(VaultKdf.ARGON2ID.derive(passphrase, salt), salt, VaultKdf.ARGON2ID, VaultData.fresh());
            v.test = test;
            v.save();
            return v;
        });
    }

    public static Vault open(char[] passphrase) {
        var v = read(passphrase);
        if (v.kdf.argon()) return v;
        // An older vault: the right passphrase is in hand, so move it to Argon2id now (once, even when
        // two processes open it together).
        return VaultFile.locked(() -> {
            var again = read(passphrase);
            if (again.kdf.argon()) return again;
            var fresh = random(SALT);
            var moved = new Vault(VaultKdf.ARGON2ID.derive(passphrase, fresh), fresh, VaultKdf.ARGON2ID, again.data);
            moved.test = again.test;
            moved.save();
            return moved;
        });
    }

    static Vault read(char[] passphrase) {
        try {
            var n = VaultFile.read();
            var salt = VaultFile.salt(n);
            var kdf = VaultKdf.read(n);
            return loaded(kdf.derive(passphrase, salt), salt, kdf, n);
        } catch (AEADBadTagException e) {
            throw new SecurityException("wrong passphrase");
        } catch (NoSuchFileException e) {
            throw new IllegalStateException("no vault yet: cfucli unlock creates one");
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("cannot read " + path() + ": " + e.getMessage(), e);
        }
    }

    static Vault loaded(byte[] key, byte[] salt, VaultKdf kdf, JsonNode n) throws IOException, GeneralSecurityException {
        var v = new Vault(key, salt, kdf, VaultFile.decrypt(n, key));
        v.test = VaultFile.test(n);
        v.nonce = VaultFile.nonce(n);
        markMade();
        return v;
    }

    /** Opens the vault with the key another cfucli process holds it open with, handed over after the
     *  human approved that in the window (PRP 000W): this process then needs no passphrase. */
    public static Vault openWithKey(byte[] key) {
        try {
            var n = VaultFile.read();
            return loaded(key.clone(), VaultFile.salt(n), VaultKdf.read(n), n);
        } catch (AEADBadTagException e) {
            throw new SecurityException("the key handed over does not open this vault");
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("cannot read " + path() + ": " + e.getMessage(), e);
        }
    }

    /** Whether this is a test vault: the one kind a java agent may sit in the process of (JvmAgents in the node). */
    public boolean isTest() {
        return test;
    }

    /** Whether the vault file's header carries the test mark: read without a passphrase or a key, to refuse a real vault
     *  in an agent JVM before anything is asked. Not proof (the tag is): a forged mark fails to open. */
    public static boolean headerTest() {
        try {
            return VaultFile.test(VaultFile.read());
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** Marks this vault as a test vault for good (there is no way back). The caller has proved the passphrase. */
    public void markTest() {
        VaultFile.locked(() -> {
            var sealed = bumped(current());
            test = true;
            hold(sealed, VaultFile.write(key, salt, kdf, sealed, true));
            return null;
        });
    }

    /** The key this vault is open with, to hand to another cfucli process the human approved. */
    public byte[] handoverKey() {
        return key.clone();
    }

    /** Moves the old vault aside (never deletes it) and leaves none, so the next unlock creates one. */
    public static Path reset() {
        return VaultFile.locked(() -> {
            var aside = path().resolveSibling(FILE + "." + Instant.now().toString().replace(':', '-') + ".old");
            Files.move(path(), aside);
            return aside;
        });
    }

    /** Every change to the vault made through the node asks the passphrase again: a shell running as
     *  this user can reach the node, but does not know it. */
    public void require(char[] passphrase) {
        if (!MessageDigest.isEqual(key, kdf.derive(passphrase, salt))) throw new SecurityException("wrong passphrase");
    }

    /** A new key under a new salt; the contents stay, as they are on disk now. */
    public Vault changePassphrase(char[] old, char[] fresh) {
        require(old);
        checkNew(fresh);
        return VaultFile.locked(() -> {
            var s = random(SALT);
            var v = new Vault(VaultKdf.ARGON2ID.derive(fresh, s), s, VaultKdf.ARGON2ID, current());
            v.test = test;
            v.save();
            return v;
        });
    }

    /** The contents, re-read when another cfucli process changed the file since. A file this key no
     *  longer opens (the passphrase changed elsewhere, or the vault was reset) leaves the copy in hand:
     *  the next {@link #change} says why. */
    public synchronized VaultData data() {
        try {
            var t = Files.getLastModifiedTime(path());
            if (!t.equals(seen)) {
                var n = VaultFile.read();
                seen = t;
                if (!VaultFile.nonce(n).equals(nonce) && MessageDigest.isEqual(VaultFile.salt(n), salt)) {
                    var read = VaultFile.decrypt(n, key);
                    if (revisionOf(read) < highest) return data; // an older copy of the file was put back (audit L1): keep the newer one in hand
                    data = read;
                    highest = Math.max(highest, revisionOf(read));
                    nonce = VaultFile.nonce(n);
                    Secrets.changed();
                }
            }
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            // keep the copy in hand
        }
        return data;
    }

    /** Applies {@code f} to the vault as it is on disk now and writes the result, all under the lock
     *  every cfucli process takes: a change made meanwhile by another process is kept, never
     *  overwritten. Refused when the file is no longer under this key (another cfucli process changed
     *  the passphrase): writing anyway would put the vault back under the old passphrase. */
    public void change(UnaryOperator<VaultData> f) {
        VaultFile.locked(() -> {
            var next = f.apply(current());
            var sealed = bumped(next);
            hold(sealed, VaultFile.write(key, salt, kdf, sealed, test));
            return null;
        });
    }

    VaultData current() throws IOException, GeneralSecurityException {
        var n = VaultFile.read();
        if (!MessageDigest.isEqual(VaultFile.salt(n), salt))
            throw new IllegalStateException("the passphrase was changed by another cfucli on this machine: unlock this one again");
        var d = VaultFile.decrypt(n, key);
        test |= VaultFile.test(n);
        if (revisionOf(d) < highest)
            throw new IllegalStateException("the vault file on disk is older than one this cfucli has already seen (a backup or sync put an old copy back?): restart cfucli to accept it");
        return d;
    }

    /** A counter kept inside the sealed contents, one more at every write (audit L1). It sits in the secrets map, which
     *  an older cfucli preserves, so a vault written by this version still opens in an earlier one. */
    static long revisionOf(VaultData d) {
        try {
            return Long.parseLong(d.secrets().getOrDefault(REVISION, Map.of()).getOrDefault("n", "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static VaultData bumped(VaultData d) {
        return d.withSecret(REVISION, Map.of("n", Long.toString(revisionOf(d) + 1)));
    }

    synchronized void hold(VaultData d, String sealedWith) {
        highest = Math.max(highest, revisionOf(d));
        data = d;
        nonce = sealedWith;
        seen = null;
    }

    public MachineKey machineKey() {
        return MachineKey.of(data());
    }

    void save() {
        try {
            data = bumped(data);
            hold(data, VaultFile.write(key, salt, kdf, data, test));
            markMade();
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("cannot write " + path() + ": " + e.getMessage(), e);
        }
    }

    static Cipher cipher(int mode, byte[] key, byte[] nonce, boolean test) throws GeneralSecurityException {
        var c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        c.updateAAD(test ? AAD_TEST : AAD);
        return c;
    }

    static byte[] random(int n) {
        var b = new byte[n];
        new SecureRandom().nextBytes(b);
        return b;
    }
}
