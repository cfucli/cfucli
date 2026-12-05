package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Names unique ignoring case, a key pinned once, never our own, never something that is not a key. */
class ContactsTest {

    static String key() {
        return Base64.getEncoder().encodeToString(KeyExchange.newKeyPair().getPublic().getEncoded());
    }

    @Test
    void rules() {
        var d = VaultData.fresh();
        var k = key();
        d = Contacts.add(d, "Lab", k, "notes");
        final var d1 = d;
        assertThrows(IllegalArgumentException.class, () -> Contacts.add(d1, "lab", key(), ""));
        assertThrows(IllegalArgumentException.class, () -> Contacts.add(d1, "Other", k, ""));
        assertThrows(IllegalArgumentException.class, () -> Contacts.add(d1, "Me", d1.publicKey(), ""));
        assertThrows(IllegalArgumentException.class, () -> Contacts.add(d1, "Bad", "bm90IGEga2V5", ""));
        d = Contacts.hideIp(Contacts.rename(d, "LAB", "Desk"), "desk", false);
        var c = Contacts.get(d, "Desk");
        assertEquals(false, c.hideIp());
        assertEquals(c, Contacts.byKey(d, k).orElseThrow());
        assertEquals(24, c.fingerprint().length());
        assertTrue(Contacts.remove(d, "desk").contacts().isEmpty());
    }
}
