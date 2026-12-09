package cfucli.node;

import cfucli.relay.Contact;

/** A key checked against the pinned contacts: its state, and the contact it is (VERIFIED, UNVERIFIED) or the contact
 *  pinned for the same person under another key (OTHER); null on a first meeting. */
record Pinned(PinState state, Contact contact) {}
