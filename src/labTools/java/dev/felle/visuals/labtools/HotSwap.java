package dev.felle.visuals.labtools;

import com.sun.jdi.Bootstrap;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.connect.AttachingConnector;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Development only ({@code ./gradlew cosmeticsHotswap}): pushes classes compiled since the last swap into the running
 * Cosmetics Lab over JDWP, and queues a resource reload when shaders or other resources changed. The JVM accepts
 * changed method bodies; added or removed methods, fields or lambdas need a lab restart.
 *
 * <p>Arguments: host, port, resources directory, lab directory, then one or more class output directories.
 */
public final class HotSwap {
    private HotSwap() {}

    public static void main(String[] args) throws Exception {
        String host = args[0], port = args[1];
        Path resources = Path.of(args[2]), lab = Path.of(args[3]);
        Path stamp = lab.resolve("hotswap.stamp");
        if (!Files.isRegularFile(stamp)) fail("No Cosmetics Lab has started (missing " + stamp + "). Run ./gradlew runCosmeticsLabClient first.");
        FileTime since = Files.getLastModifiedTime(stamp);
        FileTime now = FileTime.fromMillis(System.currentTimeMillis());
        Map<Path, Path> changedClasses = new HashMap<>();
        for (int i = 4; i < args.length; i++) {
            Path root = Path.of(args[i]);
            for (Path file : changedSince(root, since, ".class")) changedClasses.put(file, root);
        }
        boolean resourcesChanged = !changedSince(resources, since, "").isEmpty();
        if (!changedClasses.isEmpty()) swap(host, port, changedClasses);
        if (resourcesChanged) {
            Files.writeString(lab.resolve("commands.txt"), "reload" + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            System.out.println("Resources changed: queued a resource reload in the lab.");
        }
        if (changedClasses.isEmpty() && !resourcesChanged) System.out.println("Nothing changed since the last swap.");
        Files.setLastModifiedTime(stamp, now);
    }

    /** @param changed each changed class file mapped to the output directory it sits in */
    private static void swap(String host, String port, Map<Path, Path> changed) throws Exception {
        AttachingConnector connector = Bootstrap.virtualMachineManager().attachingConnectors().stream()
            .filter(c -> "dt_socket".equals(c.transport().name())).findFirst()
            .orElseThrow(() -> new IllegalStateException("No socket debugger connector in this JDK"));
        var arguments = connector.defaultArguments();
        arguments.get("hostname").setValue(host);
        arguments.get("port").setValue(port);
        VirtualMachine vm;
        try { vm = connector.attach(arguments); }
        catch (IOException error) { fail("Could not reach the lab on " + host + ":" + port + " (is it running?): " + error.getMessage()); return; }
        try {
            Map<ReferenceType, byte[]> redefine = new HashMap<>();
            List<String> swapped = new ArrayList<>(), notLoaded = new ArrayList<>(), skipped = new ArrayList<>();
            for (var entry : changed.entrySet()) {
                Path file = entry.getKey();
                String name = entry.getValue().relativize(file).toString().replace(File.separatorChar, '.').replaceAll("\\.class$", "");
                // Mixin classes are applied into other classes at load time; their own bytes are never what runs.
                if (name.startsWith("dev.felle.visuals.mixin.") || name.contains(".mixin.")) { skipped.add(name); continue; }
                List<ReferenceType> types = vm.classesByName(name);
                if (types.isEmpty()) { notLoaded.add(name); continue; }
                byte[] bytes = Files.readAllBytes(file);
                for (ReferenceType type : types) redefine.put(type, bytes);
                swapped.add(name);
            }
            List<String> refused = new ArrayList<>();
            if (!redefine.isEmpty()) {
                try { vm.redefineClasses(redefine); }
                catch (UnsupportedOperationException | LinkageError error) {
                    // One class with an added or removed member refuses the whole batch (nothing is applied), so
                    // the rest go in one at a time: another session's structural edit must not block body edits.
                    swapped.clear();
                    for (var entry : redefine.entrySet()) {
                        try {
                            vm.redefineClasses(Map.of(entry.getKey(), entry.getValue()));
                            swapped.add(entry.getKey().name());
                        } catch (UnsupportedOperationException | LinkageError refusal) {
                            refused.add(entry.getKey().name());
                        }
                    }
                }
            }
            System.out.println("Hot-swapped " + swapped.size() + " class(es): " + swapped);
            if (!refused.isEmpty()) System.out.println("Refused, a method, field or lambda was added or removed (restart the lab to apply): " + refused);
            if (!notLoaded.isEmpty()) System.out.println("Not loaded yet (will load fresh): " + notLoaded);
            if (!skipped.isEmpty()) System.out.println("Skipped mixins (restart to apply): " + skipped);
        } finally {
            vm.dispose();
        }
    }

    private static List<Path> changedSince(Path root, FileTime since, String suffix) throws IOException {
        if (!Files.isDirectory(root)) return List.of();
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(suffix))
                .filter(p -> modified(p).compareTo(since) > 0).toList();
        }
    }

    private static FileTime modified(Path file) {
        try { return Files.getLastModifiedTime(file); }
        catch (IOException error) { return FileTime.fromMillis(0); }
    }

    private static void fail(String message) {
        System.err.println(message);
        System.exit(1);
    }
}
