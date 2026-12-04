package cfucli.relay;

import module java.base;

/** warren's key for one viewer's visit, taken from that visit's session keys, which the one-time
 *  password already authenticated. Nobody without them can read or forge a mailbox message, so the
 *  wormhole code and its PAKE would add nothing. */
public final class WarrenKeys {

    static final byte[] SALT = "cfucli/warren/v1".getBytes(StandardCharsets.UTF_8);

    public static byte[] shared(SessionKeys keys) {
        var both = new ByteArrayOutputStream();
        both.writeBytes(keys.key(Direction.HOST_TO_VIEWER).getEncoded());
        both.writeBytes(keys.key(Direction.VIEWER_TO_HOST).getEncoded());
        return Hkdf.derive(both.toByteArray(), SALT, "shared".getBytes(StandardCharsets.UTF_8), 32);
    }

    /** Names the visit's mailbox streams without saying anything about the key. */
    public static String tag(byte[] shared) {
        return HexFormat.of().formatHex(Hkdf.derive(shared, SALT, "stream".getBytes(StandardCharsets.UTF_8), 6));
    }

    private WarrenKeys() {}
}
