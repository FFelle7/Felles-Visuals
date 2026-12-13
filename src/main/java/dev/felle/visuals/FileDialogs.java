package dev.felle.visuals;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.*;
import org.lwjgl.system.MemoryUtil;

/** One owned SDL dialog at a time; copies results before releasing native callback storage. */
public final class FileDialogs {
    private static SDL_DialogFileCallback callback;
    private static SDL_DialogFileFilter.Buffer filter;
    private static ByteBuffer name, pattern;
    private FileDialogs() {}

    public static void open(String label, String extensions, Path folder, boolean multiple, Consumer<List<Path>> selected, Runnable unavailable) {
        if (callback != null) return;
        try {
            name = MemoryUtil.memUTF8(label); pattern = MemoryUtil.memUTF8(extensions);
            filter = SDL_DialogFileFilter.calloc(1); filter.get(0).name(name).pattern(pattern);
            callback = SDL_DialogFileCallback.create((userdata, files, choice) -> {
                List<Path> paths = new ArrayList<>();
                try {
                    if (files != 0) for (int i = 0; i < 256; i++) {
                        long address = MemoryUtil.memGetAddress(files + (long) i * org.lwjgl.system.Pointer.POINTER_SIZE);
                        if (address == 0) break;
                        paths.add(Path.of(MemoryUtil.memUTF8(address)));
                    }
                } catch (RuntimeException ignored) { paths.clear(); }
                // Always enqueue: execute() may run inline when SDL invokes us on the client
                // thread, which would free the native callback while it is still executing.
                Minecraft.getInstance().schedule(() -> { release(); if (!paths.isEmpty()) selected.accept(List.copyOf(paths)); });
            });
            SDLDialog.SDL_ShowOpenFileDialog(callback, 0L, Minecraft.getInstance().getWindow().handle(), filter, folder.toString(), multiple);
        } catch (RuntimeException | LinkageError ex) { release(); unavailable.run(); }
    }
    private static void release() {
        if (callback != null) callback.free();
        if (filter != null) filter.free();
        if (name != null) MemoryUtil.memFree(name);
        if (pattern != null) MemoryUtil.memFree(pattern);
        callback = null; filter = null; name = pattern = null;
    }
}
