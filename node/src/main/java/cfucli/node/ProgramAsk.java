package cfucli.node;

/** The words of the question put to the person when the far end sends a program or script. */
final class ProgramAsk {

    static String detail(String name, String target, long size) {
        return "sends the program or script \"" + name + "\" (" + FileRoute.human(size) + "), to be saved as " + target;
    }

    /** A visitor who may run commands in this session can make the same file with one exec, so a program put is let through (and
     *  logged by the caller); only a visitor who may not (view only, locked) needs the person's yes, and with nobody to ask the
     *  answer is no. */
    static boolean decide(boolean visitorMayRunCommands, java.util.function.BooleanSupplier askThePerson) {
        return visitorMayRunCommands || askThePerson.getAsBoolean();
    }

    private ProgramAsk() {}
}
