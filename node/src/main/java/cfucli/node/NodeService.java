package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.record.*;
import cfucli.relay.*;

/** Everything the cli can ask for, in one dispatch. The node holds the relay connection and the
 *  recording store; the cli holds neither, which is what keeps a per-call process cheap and keeps
 *  one writer per recording store. */
public final class NodeService implements AutoCloseable {

    final String node;
    final Settings settings;
    final RecordDb store;
    final Housekeeping housekeeping;
    final PresenceBeat presenceBeat;
    final DirectoryLink directory;
    final DirectoryVerbs dirVerbs;
    final RequestFlow requests = new RequestFlow(this);
    final NodeVault vault = new NodeVault();
    final NodeContacts contacts = new NodeContacts(vault);
    final NodeApprovals approvals = new NodeApprovals(vault);
    final NodeKnocks knocks = new NodeKnocks(this);
    final NodeAccount account = new NodeAccount(vault);
    final NodeVideo video = new NodeVideo(this);
    final NodeGate gate = new NodeGate(vault::state, pass -> {
        if (vault.prove(pass)) unlocked(vault.status());
    });

    volatile TransportChoice transport, viewerTransport;
    volatile HostSession host;
    volatile ViewerSession viewer;
    volatile Runnable shutdownHook;
    volatile ConsentGate consent = ConsentGate.PASSWORD_IS_CONSENT;
    volatile WindowControl window;
    volatile Runnable sessionWatcher;

    public NodeService(String node, Settings settings) {
        this.node = node;
        this.settings = settings;
        gate.share(node, () -> vault.open);
        FirewallCheck.spareStandardUserThePrompt(settings);
        this.store = RecordDb.open(node);
        this.housekeeping = Housekeeping.start(this::sweep);
        this.presenceBeat = PresenceBeat.start(settings, node, this::relay);
        this.directory = DirectoryLink.start(settings, node);
        this.dirVerbs = new DirectoryVerbs(this, directory);
    }

    /** What the timer runs. Whatever is live here is excluded by name rather than by age, because a
     *  node up for longer than the retention window would otherwise delete the recording it is
     *  still writing. */
    String sweep() {
        var days = settings.logRetentionDays() == null ? 14 : settings.logRetentionDays();
        if (days <= 0) return null;
        var removed = Retention.forgetOlderThan(store.db(), days, liveSessions());
        return removed == 0 ? null : "dropped " + removed + " recording(s) older than " + days + " days";
    }

    Set<String> liveSessions() {
        var live = new LinkedHashSet<String>();
        var h = host;
        var v = viewer;
        if (h != null) live.add(h.sessionId());
        if (v != null) live.add(v.sessionId());
        return live;
    }

    public void onShutdown(Runnable r) {
        shutdownHook = r;
    }

    /** Adds to the hook rather than replacing it. The server sets the first one - close the socket,
     *  remove the port file - and a window adds its own on top, because a node stopped by the cli
     *  must take its window with it. A window left behind by a dead node looks live and is not. */
    public void alsoOnShutdown(Runnable r) {
        var first = shutdownHook;
        shutdownHook = first == null ? r : () -> {
            try {
                first.run();
            } finally {
                r.run();
            }
        };
    }

    /** The window supplies a real prompt; headless nodes keep the default, where holding the
     *  one-time password is the consent. */
    public void consent(ConsentGate gate) {
        consent = gate == null ? ConsentGate.PASSWORD_IS_CONSENT : gate;
    }

    public void window(WindowControl w) {
        window = w;
    }

    /** Fired after a session starts or ends by any route, so a window that is already open lights
     *  up when the agent runs join against the same node. */
    public void onSessionChange(Runnable r) {
        sessionWatcher = r;
    }

    public HostSession host() {
        return host;
    }

    public ViewerSession viewer() {
        return viewer;
    }

    public Settings settings() {
        return settings;
    }

    /** The app that holds this node in its own process: the exact process (pid and start time) is trusted as a window
     *  of this node, so it can name the windows it starts and hand them the vault (VaultHandover). Not its children: a
     *  hosted shell is gated like any other caller, and so is an agent running in it. */
    public void trustOwnProcess() {
        gate.windows.add(ownPeer());
    }

    /** Whether the app's own process is trusted now: it proved the passphrase (typed in the app, accepted), and nothing
     *  ended that since ({@code leases clear} does). The window reads this as "let in". */
    public boolean ownProcessTrusted() {
        return gate.trustedWindow(ownPeer());
    }

    /** No vault was ever made: there is no passphrase to prove, and the gate lets everything in, as it does on the pipe. */
    public boolean noVaultYet() {
        return vault.state() == VaultState.NONE_YET;
    }

    volatile leasegate.core.win.PeerIdentity ownPeer;

    leasegate.core.win.PeerIdentity ownPeer() {
        var p = ownPeer;
        if (p == null) ownPeer = p = leasegate.core.win.PeerIdentity.resolve(ProcessHandle.current().pid());
        return p;
    }

    public NodeGate gate() {
        return gate;
    }

    public String nodeName() {
        return node;
    }

    void sessionChanged() {
        video.sessionChanged();
        var r = sessionWatcher;
        if (r != null) try {
            r.run();
        } catch (RuntimeException ignored) {
        }
    }

    static JsonNode checked(Callable<JsonNode> c) {
        try {
            return c.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted");
        } catch (Exception e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    public JsonNode dispatch(String verb, JsonNode a) {
        return switch (verb) {
            case "status" -> status(a);
            case "ping" -> Wire.obj().put("node", node);
            case "leases" -> gate.op(a);
            case "lease" -> gate.op(null);
            case "unlock" -> Wire.bool(a, "delegate", false) ? unlockFromAnother() : unlocked(vault.unlock(a));
            case "vault" -> VaultForget.op(this, a);
            case "contact" -> contacts.op(a);
            case "approvals" -> approvals.op(a);
            case "connect" -> video.afterJoin(a, knocks.connect(a));
            case "record" -> video.op(a);
            case "presence" -> knocks.presence();
            case "account" -> account.account(a);
            case "relayUsage" -> checked(account::relayUsage);
            case "drive" -> checked(() -> account.drive(a));
            case "host" -> startHost(a);
            case "join" -> video.afterJoin(a, join(a));
            case "available" -> directory.signedIn() ? dirVerbs.available(a) : setAvailable(a);
            case "online" -> directory.signedIn() ? dirVerbs.online() : online();
            case "request" -> directory.signedIn() ? dirVerbs.request(a) : request(a);
            case "requests" -> directory.signedIn() ? dirVerbs.requests() : pendingRequests();
            case "approve" -> directory.signedIn() ? dirVerbs.approve(a) : approve(a);
            case "decline" -> directory.signedIn() ? dirVerbs.decline(a) : decline(a);
            case "dir" -> dirVerbs.dir(a);
            case "keys" -> keys(a);
            case "exec" -> exec(a);
            case "wait" -> waitFor(a);
            case "cancel" -> cancel(a);
            case "screen" -> screen();
            case "put" -> put(a);
            case "get" -> get(a);
            case "locals" -> locals();
            case "lock" -> setLock(a);
            case "viewonly" -> setViewOnly(a);
            case "end" -> end();
            case "sessions" -> sessions(a);
            case "summary" -> summary(a);
            case "tail" -> tail(a);
            case "events" -> events(a);
            case "grep" -> grep(a);
            case "jobs" -> jobsList(a);
            case "job" -> job(a);
            case "forget" -> forget(a);
            case "scrub" -> scrub(a);
            case "retain" -> retain(a);
            case "show" -> window(true);
            case "hide" -> window(false);
            case "shutdown" -> shutdown();
            default -> throw new IllegalArgumentException("unknown verb '" + verb + "'");
        };
    }

    /** Stamp of the sign-in and vault when {@link #transport} was chosen. */
    volatile long transportStamp;

    /** The relay this node uses. It is chosen when first needed, and chosen again when the sign-in or
     *  the vault has changed since and nothing is running on it: a node that first needed a relay
     *  before the vault was unlocked had picked Upstash, and stayed on it after the sign-in became
     *  readable, while the people it talks to were on the shared relay (seen 2026-12-06). */
    RelayTransport relay() {
        var stamp = AccountStore.stamp();
        if (transport == null || (stamp != transportStamp && host == null && viewer == null)) {
            synchronized (this) {
                if (transport != null && stamp != transportStamp && host == null && viewer == null) {
                    var old = transport;
                    transport = null;
                    try {
                        old.transport().close();
                    } catch (RuntimeException ignored) {
                    }
                }
                if (transport == null) {
                    transport = TransportFactory.open(settings);
                    transportStamp = stamp;
                }
            }
        }
        return transport.transport();
    }

    /** Whether the relay in use is Upstash, which counts every command against a small daily allowance and carries no presence. */
    boolean relayIsUpstash() {
        var c = transport;
        return c != null && c.description().toLowerCase().contains("upstash");
    }

    String transportName() {
        if (transport != null) return transport.description();
        var h = host;
        return h != null && h.localOnly() ? "not opened - this session is local only" : "unopened";
    }

    JsonNode status(JsonNode a) {
        var n = Wire.obj();
        n.put("node", node);
        n.put("pid", ProcessHandle.current().pid());
        n.put("store", store.location().toString());
        n.put("transport", transportName());
        // The sign-in is kept in the vault: a node that has not opened it cannot say who is signed in, and says why.
        n.put("vaultOpen", vault.open != null);
        var acct = directory.account();
        if (acct != null) {
            n.put("signedInAs", acct.email());
            if (acct.picture() != null) n.put("picture", acct.picture());
            n.put("directoryConnected", directory.connected());
            if (directory.lastError() != null) n.put("directoryError", directory.lastError());
        }
        var w = window;
        n.put("hasWindow", w != null);
        if (w != null) n.put("windowVisible", w.visible());
        n.set("video", video.status());
        var hk = Wire.obj();
        hk.put("runs", housekeeping.runs());
        hk.put("lastRunAt", housekeeping.lastRunAt());
        hk.put("lastResult", housekeeping.lastResult());
        hk.put("retentionDays", settings.logRetentionDays() == null ? 14 : settings.logRetentionDays());
        n.set("housekeeping", hk);
        var choice = transport;
        if (choice != null && !choice.notes().isEmpty()) {
            var notes = Wire.JSON.createArrayNode();
            choice.notes().forEach(notes::add);
            n.set("transportNotes", notes);
        }
        var h = host;
        var v = viewer;
        if (h != null) {
            var hn = Wire.obj();
            hn.put("sessionId", h.sessionId());
            hn.put("prettyId", Ids.prettySessionId(h.sessionId()));
            hn.put("connected", h.connected());
            hn.put("locked", h.locked());
            hn.put("viewOnly", h.viewOnly());
            hn.put("shell", h.pty().command());
            hn.put("shellAlive", h.pty().alive());
            hn.put("columns", h.columns());
            hn.put("rows", h.rows());
            hn.put("localOnly", h.localOnly());
            hn.put("localPort", h.localPort());
            hn.put("idleSeconds", Duration.between(h.lastActivity(), Instant.now()).toSeconds());
            hn.put("busy", h.busy());
            if (h.expiryNote() == null) hn.putNull("expires"); else hn.put("expires", h.expiryNote());
            hn.put("sharedExchange", FileStage.available(settings));
            hn.put("linkTransport", h.linkTransportName() == null ? "none" : h.linkTransportName());
            hn.put("directLink", h.directLink());
            // Only when asked for. It is the host's own machine and their own password, but it
            // should never land in a transcript just because someone ran status.
            if (h.keyed()) hn.put("keyed", true);
            else if (Wire.bool(a, "showPassword", false)) {
                hn.put("password", h.password());
                hn.put("prettyPassword", Ids.prettyPassword(h.password()));
            }
            n.set("host", hn);
        } else {
            n.putNull("host");
        }
        if (v != null) {
            var vn = Json.status(v.statusNow());
            vn.put("sessionId", v.sessionId());
            vn.put("path", v.path());
            vn.put("pathAnswering", v.pathAnswering());
            vn.put("quietSeconds", v.quietSeconds());
            if (v.remote().recording() != null) vn.put("farRecording", v.remote().recording());
            var vt = viewerTransport;
            if (vt != null) {
                vn.put("transport", vt.description());
                vn.put("local", vt.transport().local());
                vn.put("direct", vt.transport().direct());
            }
            if (v.peekRefusal() != null) vn.put("lastRefusal", v.peekRefusal());
            n.set("viewer", vn);
        } else {
            n.putNull("viewer");
        }
        return n;
    }

    /** {@code local} means this session is never announced anywhere off this machine: no relay
     *  connection, no credentials read, nothing metered. It is the shape for an agent's console -
     *  a shell in a window a human can watch, driven from the cli next door. */
    JsonNode unlocked(JsonNode status) {
        knocks.open();
        return status;
    }

    /** The one node this node may ask for the open vault (DelegatedUnlock): named on the command line of a window a
     *  trusted window started, or the node the window in this process is let in to. None: the passphrase. */
    volatile NodeInfo handoverFrom;

    public void handoverFrom(NodeInfo from) {
        handoverFrom = from;
    }

    /** Asks that node to hand over its open vault. Still locked afterwards (none named, refused) means: ask the
     *  passphrase. The windows that node trusts are trusted here too, once its key has opened the vault. */
    JsonNode unlockFromAnother() {
        return unlockFromAnother(w -> {});
    }

    public JsonNode unlockFromAnother(Consumer<String> waiting) {
        if (vault.open != null || !Vault.exists()) return vault.status();
        DelegatedUnlock.ask(node, handoverFrom, waiting).ifPresent(r -> {
            vault.openWith(Base64.getDecoder().decode(r.path("key").asText()));
            r.path("windows").forEach(w -> gate.windows.vouched(w.path("pid").asLong(), w.path("start").asText()));
            unlocked(vault.status());
        });
        return vault.status().put("delegated", vault.open != null);
    }

    JsonNode startHost(JsonNode a) {
        return startHost(a, hostConsent(), null);
    }

    /** Who says yes to a viewer joining a session the host verb started (D14). A node in a window's own process asks
     *  in that window. A node in its own process (the one a window starts, which the cli talks to) asks in the cfucli
     *  window linked to it, when one is: refused if nobody answers or the window goes. With no window at all, holding
     *  the one-time password is the consent, as it always was for a node nobody watches. Decided when the viewer
     *  arrives, so a window linked after the session started is asked too. */
    ConsentGate hostConsent() {
        return new ConsentGate() {
            public boolean allow(String sessionId, String detail) {
                var own = consent;
                if (own != ConsentGate.PASSWORD_IS_CONSENT) return own.allow(sessionId, detail);
                var window = gate.linked();
                return window == null || window.allow(sessionId, detail);
            }

            public RecordConsent record(String who, String detail) {
                return consent.record(who, detail);
            }

            public boolean allowProgram(String sessionId, String detail) {
                var own = consent;
                if (own != ConsentGate.PASSWORD_IS_CONSENT) return own.allowProgram(sessionId, detail);
                var window = gate.linked();
                return window != null && window.allowProgram(sessionId, detail);
            }
        };
    }

    /** Whatever let the visitor in, a program or script the visitor puts on this machine is asked of the person here, by this node's own
     *  gate and window (item 70): a leased visit, or the password alone, is not a yes to that. */
    ConsentGate withPrograms(ConsentGate joined) {
        var person = hostConsent();
        return new ConsentGate() {
            public boolean allow(String sessionId, String detail) {
                return joined.allow(sessionId, detail);
            }

            public RecordConsent record(String who, String detail) {
                return joined.record(who, detail);
            }

            public boolean allowProgram(String sessionId, String detail) {
                return person.allowProgram(sessionId, detail);
            }
        };
    }

    /** {@code gate} and {@code contactHideIp} come only from inside the node (a contact's approved
     *  knock), never from a request: a shell reaching the node must not be able to skip consent. */
    JsonNode startHost(JsonNode a, ConsentGate gate, Boolean contactHideIp) {
        return startHost(a, gate, contactHideIp, false);
    }

    /** {@code keyed}: for a machine whose knock is answered sealed (audit M4); the answer then carries the session's
     *  pairing and key instead of a password ({@link KnockAnswer}), and nothing returned here can open it by password. */
    JsonNode startHost(JsonNode a, ConsentGate gate, Boolean contactHideIp, boolean keyed) {
        if (host != null) throw new IllegalStateException("this node is already hosting session " + host.sessionId());
        hostContact = null;
        var shell = Wire.str(a, "shell", settings.defaultShell());
        var cwd = Wire.str(a, "cwd", null);
        var localOnly = Wire.bool(a, "local", false) && !keyed;
        var relay = localOnly ? null : relay();
        host = HostSession.start(store.db(), node, shell, cwd == null ? null : Paths.get(cwd), relay,
                localOnly ? null : transportName(), HideIp.apply(settings, hideIp(a), contactHideIp), withPrograms(gate), keyed);
        host.onExpiry(why -> expired(why));
        host.onVideoRequest(video.far::handle, video::state);
        sessionChanged();
        var n = Wire.obj();
        n.put("sessionId", host.sessionId());
        n.put("prettyId", Ids.prettySessionId(host.sessionId()));
        if (keyed) {
            var p = host.pairing();
            var enc = Base64.getEncoder();
            n.put("pairing", enc.encodeToString(p.secret())).put("hostKey", enc.encodeToString(p.hostKey()));
        } else {
            n.put("password", host.password());
            n.put("prettyPassword", Ids.prettyPassword(host.password()));
        }
        n.put("shell", shell);
        n.put("local", localOnly);
        n.put("transport", HostSession.describe(localOnly ? null : transportName()));
        return n;
    }

    /** The per-connection hide-ip: absent means "not said here", so the contact or global setting decides. */
    static Boolean hideIp(JsonNode a) {
        var v = a.get("hideIp");
        return v == null || v.isNull() ? null : v.asBoolean();
    }

    JsonNode join(JsonNode a) {
        return join(a, null);
    }

    JsonNode join(JsonNode a, Boolean contactHideIp) {
        replaceSilentViewer();
        if (viewer != null) throw new IllegalStateException("this node is already viewing session " + viewer.sessionId());
        var sessionId = Ids.normalise(Wire.str(a, "sessionId", ""));
        if (!Ids.isSessionId(sessionId)) throw new IllegalArgumentException("session id must be nine digits");
        // a sealed answer's pairing (KnockAnswer), or the password a person read out
        var pairing = a.hasNonNull("pairing") ? Pairing.keyed(Wire.str(a, "pairing", ""), Wire.str(a, "hostKey", ""))
                : Pairing.password(Ids.normalise(Wire.str(a, "password", "")), sessionId);
        var s = HideIp.apply(settings, hideIp(a), contactHideIp);
        var choice = TransportFactory.forViewer(s, sessionId);
        viewerTransport = choice;
        try {
            viewer = ViewerSession.join(choice.transport(), store.db(), sessionId, pairing, choice.description(),
                    s);
        } catch (RuntimeException e) {
            closeViewerTransport();
            // Not signed in, this machine looked on Upstash; a host on the shared relay is invisible from there.
            if (choice.notes().contains(TransportFactory.SIGN_IN)) throw new IllegalStateException(e.getMessage()
                    + " - this machine is not signed in, so it looked on " + choice.description()
                    + " and not on the shared relay; if the host is on the shared relay, sign in first: cfucli login", e);
            throw e;
        }
        var joined = viewer;
        joined.onGiveUp(() -> viewerGaveUp(joined));
        sessionChanged();
        var n = Wire.obj();
        n.put("sessionId", sessionId);
        n.put("transport", choice.description());
        n.put("local", choice.transport().local());
        if (!choice.notes().isEmpty()) {
            var notes = Wire.JSON.createArrayNode();
            choice.notes().forEach(notes::add);
            n.set("transportNotes", notes);
        }
        n.set("status", Json.status(joined.statusNow()));
        return n;
    }

    /** Turns discoverability on or off and persists the choice, so it survives this node's own
     *  restart without anyone having to remember to say it again. Being available means "ask me" -
     *  it is not itself consent to any particular request; see {@link #approve}. */
    JsonNode setAvailable(JsonNode a) {
        var on = Wire.bool(a, "value", true);
        var as = Wire.str(a, "identity", null);
        if (as != null && !as.isBlank()) {
            var name = as.trim();
            settings.identityName(name);
            SettingsStore.update(s -> s.identityName(name));
        }
        var identity = requireIdentity();
        settings.presenceAvailable(on);
        SettingsStore.update(s -> s.presenceAvailable(on));
        // Don't make the caller wait out the beat's own thirty-second rhythm to become visible -
        // the beat thread keeps it fresh from here, but the FIRST one happens now.
        if (on) Presence.heartbeat(relay(), identity, node);
        return Wire.obj().put("available", on).put("identityName", identity);
    }

    /** Who is around right now, freshest name first is not needed - alphabetical is stable across
     *  repeated calls, which matters more for something a human reads and re-reads. */
    JsonNode online() {
        var list = Presence.list(relay());
        return Json.array(list.stream().map(e -> Wire.obj()
                .put("identity", e.identity())
                .put("node", e.node())
                .put("lastSeenSecondsAgo", Duration.between(e.lastSeen(), Instant.now()).toSeconds())
        ).toList());
    }

    /** Send a connect request instead of being handed a session id and password - and when it is
     *  accepted, join straight away, so this one call is the whole thing from the requester's
     *  side. Blocks until the far end answers or the wait runs out; a "no answer" is not the same
     *  as a decline, and says so. */
    JsonNode request(JsonNode a) {
        if (a.hasNonNull("ticket")) return requests.resume(a);
        var target = Wire.str(a, "identity", "");
        if (target.isBlank()) throw new IllegalArgumentException("request needs --identity <name> - see 'online'");
        var me = requireIdentity();
        var wait = Duration.ofMillis(Wire.l(a, "waitMs", Duration.ofSeconds(60).toMillis()));
        var v = vault.require();
        // No reply key is published any more: whoever holds the Upstash credentials could swap it (audit H5). The
        // answer is their machine key, and the session comes from a sealed knock on it (FirstContact).
        var requestId = Presence.sendRequest(relay(), target, me, node);
        var reply = Presence.awaitFields(relay(), me, requestId, wait);
        if (reply == null) throw new IllegalStateException(target + " did not answer within " + wait.toSeconds()
                + "s - they may be offline, or not available for requests right now");
        var card = reply.get("card");
        if (card == null && ("1".equals(reply.get("accepted")) || Presence.OLDER.equals(reply.get("reason"))))
            throw new IllegalStateException(FirstContact.olderPeer(target));
        if (card == null) throw new IllegalStateException(target + " declined"
                + (reply.get("reason") != null && !reply.get("reason").isBlank() ? ": " + reply.get("reason") : ""));
        return requests.afterCard(requestId, target, card, a);
    }

    /** Live, on demand - not cached, so there is nothing here that can go stale between one call
     *  and the next. A request left unanswered simply keeps showing up until it expires on the
     *  relay on its own. */
    JsonNode pendingRequests() {
        var me = requireIdentity();
        var list = Presence.pollRequests(relay(), me);
        return Json.array(list.stream().map(r -> Wire.obj()
                .put("requesterIdentity", r.requesterIdentity())
                .put("requestId", r.requestId())
                .put("fromNode", r.fromNode())
                .put("secondsAgo", Duration.between(r.at(), Instant.now()).toSeconds())
        ).toList());
    }

    /** The actual consent - being available only means "ask me", this is the yes. Starts hosting
     *  exactly as {@code host} would (never local-only: the whole point is a requester on another
     *  machine) and hands the fresh session id and password back to them over the relay, so
     *  neither side ever has to read either one aloud. */
    JsonNode approve(JsonNode a) {
        if (a.hasNonNull("ticket")) return requests.resume(a);
        var found = findPending(a);
        var who = found.requesterIdentity();
        var v = vault.require();
        var me = v.machineKey();
        var t = relay();
        var cursor = t.lastId(Knock.knocks(Knock.mailbox(me.publicKeyText())));
        // to a cfucli 0.8.6 requester this reads as a refusal that says to update; nothing is sealed to its reply key,
        // which anyone holding the Upstash credentials could have put there (audit H5)
        Presence.replyCard(t, who, found.requestId(), FirstContact.UPDATE, me.publicKeyText());
        return requests.afterCardSent(t, me, cursor, found.requestId(), who, a, ContactPins.of(v));
    }

    JsonNode decline(JsonNode a) {
        var found = findPending(a);
        Presence.reply(relay(), found.requesterIdentity(), found.requestId(),
                new Presence.Reply(false, Wire.str(a, "reason", null), null, null));
        return Wire.obj().put("declined", true).put("requesterIdentity", found.requesterIdentity());
    }

    Presence.IncomingRequest findPending(JsonNode a) {
        var requestId = Wire.str(a, "requestId", "");
        if (requestId.isBlank()) throw new IllegalArgumentException("needs --requestId <id> - see 'requests'");
        var me = requireIdentity();
        return Presence.pollRequests(relay(), me).stream().filter(r -> r.requestId().equals(requestId)).findFirst()
                .orElseThrow(() -> new NoSuchElementException("no pending request " + requestId
                        + " - it may already have been answered, or it expired; see 'requests'"));
    }

    String requireIdentity() {
        var identity = settings.identityName();
        if (identity == null || identity.isBlank()) throw new IllegalStateException("no name set yet - presence needs"
                + " a name to be known by. Set it once with:  cfucli available on --as <your-name>");
        return identity;
    }

    JsonNode keys(JsonNode a) {
        var text = Wire.str(a, "text", "");
        var v = viewer;
        var h = host;
        var n = Wire.obj();
        n.put("sent", text.length());
        if (v != null) {
            var refusal = v.sendKeys(text, Duration.ofMillis(Wire.l(a, "confirmMs", 500)));
            n.put("accepted", refusal == null);
            if (refusal != null) n.put("refused", refusal);
        } else if (h != null) {
            h.typeLocally(text.getBytes(StandardCharsets.UTF_8));
            n.put("accepted", true);
        } else {
            throw new IllegalStateException("no session on this node - run host, or join one");
        }
        return n;
    }

    /** A viewer runs it on the far machine; a host runs it here. Both give back the same shape -
     *  exact exit code, stdout and stderr apart - and both echo the transcript into the shared
     *  view, so the human watching the window sees what the agent did either way. */
    JsonNode exec(JsonNode a) {
        var command = Wire.str(a, "command", "");
        if (command.isBlank()) throw new IllegalArgumentException("exec needs a command");
        var cwd = Wire.str(a, "cwd", null);
        var stdin = Wire.str(a, "stdin", null);
        var detach = Wire.bool(a, "detach", false);
        var timeout = Duration.ofMillis(Wire.l(a, "timeoutMs", ExecRunner.DEFAULT_TIMEOUT.toMillis()));
        var v = viewer;
        if (v != null) {
            if (detach) return Wire.obj().put("jobId", v.execDetached(command, cwd, timeout, stdin)).put("detached", true);
            var result = Json.exec(v.exec(command, cwd, timeout, stdin));
            var refusal = v.takeUnreportedRefusal();
            if (refusal != null) result.put("refused", refusal);
            return result;
        }
        var h = host;
        if (h == null) throw new IllegalStateException("no session on this node - start one with host, or join one");
        if (detach) {
            return Wire.obj().put("jobId", h.exec().submit(command, cwd, timeout, stdin, "agent"))
                    .put("detached", true).put("where", "host");
        }
        return Json.exec(h.exec().run(command, cwd, timeout, stdin, "agent")).put("where", "host");
    }

    /** Picks up a detached job wherever it was started. */
    JsonNode waitFor(JsonNode a) {
        var jobId = Wire.str(a, "jobId", "");
        if (jobId.isBlank()) throw new IllegalArgumentException("wait needs a job id");
        var wait = Duration.ofMillis(Wire.l(a, "waitMs", Duration.ofMinutes(5).toMillis()));
        var v = viewer;
        if (v != null && v.tracking(jobId)) return Json.exec(v.await(jobId, wait));
        var h = host;
        if (h != null) return Json.exec(h.exec().await(jobId, wait)).put("where", "host");
        throw new NoSuchElementException("no job " + jobId + " is being tracked on this node");
    }

    JsonNode cancel(JsonNode a) {
        var jobId = Wire.str(a, "jobId", "");
        var v = viewer;
        if (v != null) {
            v.cancel(jobId);
            return Wire.obj().put("cancelled", true);
        }
        var h = requireHost();
        return Wire.obj().put("cancelled", h.exec().cancel(jobId));
    }

    /** The screen as it is rendered right now, which is what an agent should look at before it
     *  reads a transcript. Only a window has an emulator, so a headless node says so. */
    JsonNode screen() {
        var h = host;
        var v = viewer;
        var text = h != null ? h.screen() : v != null ? v.screen() : null;
        var n = Wire.obj();
        if (h == null && v == null) throw new IllegalStateException("no session on this node");
        if (text == null) {
            n.put("hasScreen", false);
            n.put("detail", "node '" + node + "' is headless - there is no emulator here to render a screen. "
                            + "Use tail, or start the session in a window.");
            return n;
        }
        n.put("hasScreen", true);
        n.put("screen", text);
        if (h != null) {
            n.put("columns", h.columns());
            n.put("rows", h.rows());
        }
        return n;
    }

    /** Both are the viewer's verbs: a put pushes a file at the far machine, a get pulls one back.
     *  The route is chosen by size and by what both ends can reach, and the answer says which was
     *  taken - a transfer that quietly went the expensive way is worse than one that refused. */
    JsonNode put(JsonNode a) {
        var v = requireFarEnd("put");
        return v.files().put(Wire.str(a, "local", null), Wire.str(a, "remote", null), Wire.str(a, "via", null),
                Wire.bool(a, "force", false), waitOf(a));
    }

    JsonNode get(JsonNode a) {
        var v = requireFarEnd("get");
        return v.files().get(Wire.str(a, "remote", null), Wire.str(a, "local", null), Wire.str(a, "via", null),
                Wire.bool(a, "force", false), waitOf(a));
    }

    static Duration waitOf(JsonNode a) {
        return Duration.ofMillis(Wire.l(a, "waitMs", FileMover.DEFAULT_WAIT.toMillis()));
    }

    ViewerSession requireFarEnd(String verb) {
        var v = viewer;
        if (v != null) return v;
        if (host != null) {
            throw new IllegalStateException("this node hosts the session, so both of its ends are this machine -"
                    + " " + verb + " moves a file between two machines. Copy it here with exec, or run " + verb
                    + " on the node that joined.");
        }
        throw new IllegalStateException("no session on this node - join one first");
    }

    /** The idle or maximum-lifetime limit ran out. The session closes itself as far as it can and
     *  this clears it off the node, which the session cannot do for itself. */
    void expired(String why) {
        System.out.println("[node] " + node + ": " + why);
        try {
            end();
        } catch (RuntimeException ignored) {
        }
    }

    /** Sessions hosted on this machine right now, so a viewer can be pointed at one without
     *  anybody reading nine digits aloud. */
    JsonNode locals() {
        var out = Wire.JSON.createArrayNode();
        for (var e : LocalEndpoint.live()) {
            out.addObject().put("sessionId", e.sessionId()).put("prettyId", Ids.prettySessionId(e.sessionId()))
                    .put("node", e.node()).put("pid", e.pid()).put("port", e.port()).put("startedAt", e.startedAt());
        }
        return out;
    }

    JsonNode setLock(JsonNode a) {
        var h = requireHost();
        h.locked(Wire.bool(a, "value", true));
        return Wire.obj().put("locked", h.locked());
    }

    JsonNode setViewOnly(JsonNode a) {
        var h = requireHost();
        h.viewOnly(Wire.bool(a, "value", true));
        return Wire.obj().put("viewOnly", h.viewOnly());
    }

    JsonNode end() {
        var n = Wire.obj();
        var v = viewer;
        var h = host;
        if (v != null) {
            // Detached first and closed afterwards, on its own thread: closing a dead path can wait,
            // and the end must not. Taking the fields here (and not after the close) also means a
            // close that finishes late cannot clear a viewer that joined in the meantime.
            var vt = viewerTransport;
            viewer = null;
            viewerTransport = null;
            Thread.ofVirtual().name("viewer close").start(() -> closeViewer(v, vt));
            n.put("viewerClosed", true);
        }
        if (h != null) {
            h.close();
            host = null;
            hostContact = null;
            n.put("hostClosed", true);
        }
        // nothing to end is not a failure: a script that cleans up asks "end" without knowing (video agent's D8)
        if (n.isEmpty()) return n.put("ended", false).put("detail", "no session on this node: nothing to end");
        sessionChanged();
        return n.put("ended", true);
    }

    /** Ends the session this node hosts when nobody is connected to it, so an approved contact can have
     *  a fresh one (a contact whose viewer went away, or a window that was restarted, must not be shut
     *  out by the session it left behind). A session with a viewer in it is left alone. */
    boolean endIdleHost() {
        var h = host;
        if (h == null || h.connected()) return false;
        h.close();
        host = null;
        hostContact = null;
        sessionChanged();
        return true;
    }

    /** The public key of the contact the session this node hosts was opened for, when it was a knock. */
    volatile String hostContact;

    /** A contact coming back replaces the session this node opened for that same contact, whatever its
     *  link still says: their earlier viewer is gone (it came back), and a dead link can take hours to
     *  time out - which locked people out of machines whose session they had left behind. */
    boolean endHostFor(String contactKey) {
        var h = host;
        if (h == null || !Objects.equals(hostContact, contactKey)) return false;
        h.close();
        host = null;
        hostContact = null;
        sessionChanged();
        return true;
    }

    JsonNode sessions(JsonNode a) {
        var rows = SessionQueries.sessions(store.db(), Wire.i(a, "limit", 25));
        return Json.array(rows.stream().map(Json::session).toList());
    }

    JsonNode summary(JsonNode a) {
        return Json.summary(SessionQueries.summary(store.db(), sessionIdArg(a)));
    }

    /** Defaults to the shell's own streams. A transcript is read as one run of text, so mixing the
     *  tool's control lines into it puts the log back in the channel the window went to some
     *  trouble to keep it out of - "--streams all" asks for them explicitly. */
    JsonNode tail(JsonNode a) {
        var rows = SessionQueries.tail(store.db(), sessionIdArg(a),
                Streams.resolve(Wire.str(a, "streams", "shell")), Wire.i(a, "n", 40));
        return Json.array(rows.stream().map(Json::event).toList());
    }

    JsonNode events(JsonNode a) {
        var rows = SessionQueries.events(store.db(), sessionIdArg(a),
                Wire.boxedLong(a, "from"), Wire.boxedLong(a, "to"),
                Streams.resolve(Wire.str(a, "streams", null)), Wire.i(a, "limit", 500));
        return Json.array(rows.stream().map(Json::event).toList());
    }

    JsonNode grep(JsonNode a) {
        var matches = SessionGrep.grep(store.db(), sessionIdArg(a), Wire.str(a, "regex", "."),
                Streams.resolve(Wire.str(a, "streams", null)), Wire.i(a, "limit", 200),
                Wire.i(a, "context", 0), Wire.bool(a, "ignoreCase", false));
        return Json.array(matches.stream().map(Json::match).toList());
    }

    JsonNode jobsList(JsonNode a) {
        var id = sessionIdArg(a);
        var rows = Wire.bool(a, "failed", false)
                ? SessionQueries.failedJobs(store.db(), id, Wire.i(a, "limit", 200))
                : SessionQueries.jobs(store.db(), id, Wire.boxedInt(a, "exitCode"), Wire.i(a, "limit", 200));
        return Json.array(rows.stream().map(Json::job).toList());
    }

    JsonNode job(JsonNode a) {
        var jobId = Wire.str(a, "jobId", "");
        var row = SessionQueries.job(store.db(), jobId)
                .orElseThrow(() -> new NoSuchElementException("no job " + jobId + " in this node's store"));
        // A job id is unique across the store, so --session is a check rather than a lookup key.
        // It is accepted because "jobs --session X" is how the id was found, and a verb refusing
        // the flag its own index took is a papercut with no reason behind it.
        var scope = Ids.normalise(Wire.str(a, "sessionId", null));
        if (scope != null && !scope.isBlank() && !scope.equals(row.sessionId()))
            throw new NoSuchElementException("job " + jobId + " is in session " + row.sessionId()
                    + ", not " + scope);
        var n = Json.job(row);
        var events = SessionQueries.jobEvents(store.db(), jobId, Streams.resolve(Wire.str(a, "streams", null)),
                Wire.i(a, "limit", 2000));
        n.put("stdout", events.stream().filter(e -> Streams.EXEC_STDOUT.equals(e.stream()))
                .map(EventRow::text).collect(Collectors.joining()));
        n.put("stderr", events.stream().filter(e -> Streams.EXEC_STDERR.equals(e.stream()))
                .map(EventRow::text).collect(Collectors.joining()));
        return n;
    }

    JsonNode forget(JsonNode a) {
        return Wire.obj().put("eventsRemoved", Retention.forget(store.db(), sessionIdArg(a)));
    }

    JsonNode scrub(JsonNode a) {
        return Wire.obj().put("eventsScrubbed", Retention.scrub(store.db(), sessionIdArg(a)));
    }

    JsonNode retain(JsonNode a) {
        var days = Wire.i(a, "days", settings.logRetentionDays() == null ? 14 : settings.logRetentionDays());
        return Wire.obj().put("sessionsRemoved", Retention.forgetOlderThan(store.db(), days, liveSessions()))
                .put("days", days);
    }

    JsonNode window(boolean visible) {
        var w = window;
        if (w == null) return Wire.obj().put("window", false)
                .put("detail", "node '" + node + "' is headless - it was started without a window");
        if (visible) w.show(); else w.hide();
        return Wire.obj().put("window", true).put("visible", visible);
    }

    JsonNode shutdown() {
        var hook = shutdownHook;
        // Not a daemon: the JVM must not exit out from under the close, or the port file and the
        // local endpoint file are left behind for the next process to puzzle over.
        if (hook != null) Thread.ofPlatform().name("node-stop").start(() -> {
            HostSession.sleep(Duration.ofMillis(150));
            hook.run();
        });
        return Wire.obj().put("shuttingDown", true);
    }

    String sessionIdArg(JsonNode a) {
        var explicit = Ids.normalise(Wire.str(a, "sessionId", null));
        if (explicit != null && !explicit.isBlank()) return explicit;
        var v = viewer;
        if (v != null) return v.sessionId();
        var h = host;
        if (h != null) return h.sessionId();
        throw new IllegalStateException(noSession());
    }

    /** A dead end costs a round trip to escape, so the refusal carries the way out: the sessions
     *  this store actually holds. Reading a recording back after the session ended is the normal
     *  case, not an edge one - a node with no live session still has every byte of the old ones. */
    String noSession() {
        var recent = SessionQueries.sessions(store.db(), 5);
        if (recent.isEmpty()) return "no session on this node, and nothing is recorded here yet"
                + " - start one with: cfucli console";
        return "no session on this node. Pass --session with one of these, newest first:"
                + recent.stream().map(r -> System.lineSeparator() + "  " + r.sessionId()
                        + "  " + r.role() + "  " + (r.hostName() == null ? "" : r.hostName())
                        + (r.endedAt() == null ? "  live" : ""))
                        .collect(Collectors.joining());
    }

    ViewerSession requireViewer() {
        var v = viewer;
        if (v == null) throw new IllegalStateException("this node is not viewing a session - join one first");
        return v;
    }

    HostSession requireHost() {
        var h = host;
        if (h == null) throw new IllegalStateException("this node is not hosting a session");
        return h;
    }

    /** Only when it is the viewer's own - a local session opens one per join, where the relay is
     *  shared with the host and outlives any one viewer. */
    void closeViewerTransport() {
        var vt = viewerTransport;
        viewerTransport = null;
        closeViewerTransport(vt);
    }

    void closeViewer(ViewerSession v, TransportChoice vt) {
        try {
            v.close();
        } catch (RuntimeException e) {
            System.err.println("[node] closing the viewer failed: " + e);
        }
        closeViewerTransport(vt);
    }

    /** A viewer whose host has gone quiet is not a session worth protecting: a new join replaces it,
     *  so nobody has to run end first. */
    synchronized void replaceSilentViewer() {
        var v = viewer;
        // a viewer the host did not let in is replaced by a new join, like one whose host went silent (D14)
        if (v == null || v.pathAnswering() && !v.notLetIn()) return;
        var vt = viewerTransport;
        viewer = null;
        viewerTransport = null;
        Thread.ofVirtual().name("viewer close").start(() -> closeViewer(v, vt));
    }

    /** The host stayed silent, and the viewer closed itself: forget it, unless a newer one has taken its place. */
    synchronized void viewerGaveUp(ViewerSession v) {
        if (viewer != v) return;
        var vt = viewerTransport;
        viewer = null;
        viewerTransport = null;
        Thread.ofVirtual().name("viewer close").start(() -> closeViewer(v, vt));
        sessionChanged();
    }

    void closeViewerTransport(TransportChoice vt) {
        if (vt == null) return;
        if (transport != null && vt.transport() == transport.transport()) return;
        try {
            vt.transport().close();
        } catch (RuntimeException ignored) {
        }
    }

    /** Every step guarded, and the store closed whatever happened above it.
     *  <p>
     *  It was not, and a single throw on the way down cost a process: closing the exec pool raised
     *  NoClassDefFoundError - the jar had been rebuilt underneath a running node, so a class it had
     *  never happened to load was gone - and that skipped the store shutdown, which left the old ArcadeDB store's
     *  non-daemon threads running. The node printed "stopped" and stayed resident, holding the
     *  database it had just claimed to release. Shutdown is exactly where nothing may be skipped. */
    @Override
    public void close() {
        knocks.close();
        try {
            video.stop(null);
        } catch (Throwable t) {
            System.err.println("[node] finishing the recording failed: " + t);
        }
        try {
            housekeeping.close();
        } catch (Throwable t) {
            System.err.println("[node] stopping housekeeping failed: " + t);
        }
        try {
            presenceBeat.close();
        } catch (Throwable t) {
            System.err.println("[node] stopping the presence beat failed: " + t);
        }
        try {
            directory.close();
        } catch (Throwable t) {
            System.err.println("[node] closing the directory link failed: " + t);
        }
        try {
            var v = viewer;
            if (v != null) v.close();
        } catch (Throwable t) {
            System.err.println("[node] closing the viewer failed: " + t);
        }
        try {
            closeViewerTransport();
        } catch (Throwable t) {
            System.err.println("[node] closing the viewer transport failed: " + t);
        }
        try {
            var h = host;
            if (h != null) h.close();
        } catch (Throwable t) {
            System.err.println("[node] closing the host session failed: " + t);
        }
        try {
            if (transport != null) transport.transport().close();
        } catch (Throwable t) {
            System.err.println("[node] closing the relay failed: " + t);
        }
        RecordDb.shutdown();
    }
}
