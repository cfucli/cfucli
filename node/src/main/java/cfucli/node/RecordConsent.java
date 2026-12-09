package cfucli.node;

/** The answer of the person at the host when the far side asks to record their screen (audit M5, user: "Ask there
 *  every time"). Only YES records; each other answer is told to the viewer in its own words. */
public enum RecordConsent {
    YES("recording"),
    NO("the person there said no to recording their screen"),
    TIMEOUT("nobody answered on their screen in time, so it is not recorded"),
    NOBODY("no cfucli window on that machine can ask the person there, so their screen is not recorded");

    public final String told;

    RecordConsent(String told) {
        this.told = told;
    }

    public static RecordConsent of(String name) {
        try {
            return valueOf(name);
        } catch (RuntimeException e) {
            return NOBODY;
        }
    }
}
