package cfucli.node;

/** The words of the question put to the person when the far end sends a program or script. */
final class ProgramAsk {

    static String detail(String name, String target, long size) {
        return "sends the program or script \"" + name + "\" (" + FileRoute.human(size) + "), to be saved as " + target;
    }

    private ProgramAsk() {}
}
