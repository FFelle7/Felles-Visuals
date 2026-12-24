package dev.felle.visuals;

/** Whether these tests run against FClient, whose build rewrites some of these sources, or against this project alone. */
public final class Combined {
    public static final boolean FCLIENT = Combined.class.getResource("/dev/felle/visuals/ui/FClient.class") != null;

    private Combined() {}
}
