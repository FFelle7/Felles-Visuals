package dev.felle.visuals.nativeshader;

/**
 * Iris owns the whole pipeline while a shader pack is active, so the native module steps aside. Without Iris there is
 * nothing to ask; if Iris cannot answer, the module stays out of the way.
 */
public final class ShaderPackGuard {
    @FunctionalInterface public interface Probe { boolean active() throws Throwable; }

    private final Probe probe;
    private boolean yielding, unknown;

    /** @param probe null when Iris is not installed */
    public ShaderPackGuard(Probe probe) { this.probe = probe; }

    /** Call once per tick. */
    public boolean update() {
        if (probe == null || unknown) return yielding;
        try {
            yielding = probe.active();
        } catch (Throwable unavailable) {
            if (unavailable instanceof VirtualMachineError fatal) throw fatal;
            unknown = yielding = true;
            java.util.logging.Logger.getLogger("FellesVisuals").log(java.util.logging.Level.WARNING,
                "FClient Shaders stay off: cannot read the Iris shader pack state", unavailable);
        }
        return yielding;
    }

    public boolean yielding() { return yielding; }
    public boolean unknown() { return unknown; }

    static ShaderPackGuard forIris(boolean installed) {
        if (!installed) return new ShaderPackGuard(null);
        return new ShaderPackGuard(new Probe() {
            private java.lang.invoke.MethodHandle active;
            @Override public boolean active() throws Throwable {
                if (active == null) {
                    var api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    var lookup = java.lang.invoke.MethodHandles.publicLookup();
                    Object instance = api.getMethod("getInstance").invoke(null);
                    active = lookup.unreflect(api.getMethod("isShaderPackInUse")).bindTo(instance)
                        .asType(java.lang.invoke.MethodType.methodType(boolean.class));
                }
                return (boolean) active.invokeExact();
            }
        });
    }
}
