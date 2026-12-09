package cfucli.node;

/** What the gate knows of the vault (audit C1), from what the node holds and not from the file alone. NONE_YET: no vault
 *  was ever made in this home and this node never held one, so there is no passphrase to prove and every caller is let
 *  in, as before leases. GONE: the file is missing although this node held the vault or a former one left a trace (a
 *  reset copy, the mark of one made): nothing but the OPEN verbs until a new passphrase is chosen. PRESENT: the gate
 *  asks as usual (a node that holds the vault open stays PRESENT when the file disappears under it). */
enum VaultState {
    NONE_YET, GONE, PRESENT
}
