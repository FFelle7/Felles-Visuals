package dev.felle.visuals.music.media.windows;

import com.sun.jna.Function;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.ptr.DoubleByReference;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.LongByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/**
 * Minimal Windows Runtime interop over JNA (bundled with Minecraft). Interface pointers are called
 * through their vtables; slot numbers include the 6 IUnknown/IInspectable slots. All IIDs and slot
 * orders were checked against the OS WinRT metadata (Windows.Media.winmd).
 */
final class WinRt {
    static final int RO_INIT_MULTITHREADED = 1;
    static final int RPC_E_CHANGED_MODE = 0x80010106;
    static final long TICKS_PER_MS = 10_000L;
    /** 100ns ticks between 1601-01-01 (WinRT DateTime epoch) and 1970-01-01. */
    static final long UNIX_EPOCH_TICKS = 116_444_736_000_000_000L;

    static final Guid.IID IID_IASYNC_INFO = new Guid.IID("{00000036-0000-0000-C000-000000000046}");
    static final Guid.IID IID_ISTREAM = new Guid.IID("{0000000C-0000-0000-C000-000000000046}");

    private WinRt() {}

    interface Combase extends StdCallLibrary {
        Combase INSTANCE = Native.load("combase", Combase.class);
        int RoInitialize(int initType);
        void RoUninitialize();
        int RoGetActivationFactory(Pointer activatableClassId, Guid.REFIID iid, PointerByReference factory);
        int WindowsCreateString(WString source, int length, PointerByReference string);
        int WindowsDeleteString(Pointer string);
        Pointer WindowsGetStringRawBuffer(Pointer string, IntByReference length);
    }

    interface Shcore extends StdCallLibrary {
        Shcore INSTANCE = Native.load("shcore", Shcore.class);
        int CreateStreamOverRandomAccessStream(Pointer randomAccessStream, Guid.REFIID iid, PointerByReference stream);
    }

    static void check(int hresult, String operation) {
        if (hresult < 0) throw new WinRtException(operation, hresult);
    }

    static ComObject activationFactory(String runtimeClass, Guid.IID iid) {
        PointerByReference hstring = new PointerByReference();
        check(Combase.INSTANCE.WindowsCreateString(new WString(runtimeClass), runtimeClass.length(), hstring), "WindowsCreateString");
        try {
            PointerByReference factory = new PointerByReference();
            check(Combase.INSTANCE.RoGetActivationFactory(hstring.getValue(), new Guid.REFIID(iid), factory), "RoGetActivationFactory " + runtimeClass);
            return new ComObject(factory.getValue());
        } finally {
            Combase.INSTANCE.WindowsDeleteString(hstring.getValue());
        }
    }

    /** Converts and frees an HSTRING. A null HSTRING is the empty string. */
    static String takeString(Pointer hstring) {
        if (hstring == null) return "";
        try {
            IntByReference length = new IntByReference();
            Pointer buffer = Combase.INSTANCE.WindowsGetStringRawBuffer(hstring, length);
            return buffer == null || length.getValue() == 0 ? "" : new String(buffer.getCharArray(0, length.getValue()));
        } finally {
            Combase.INSTANCE.WindowsDeleteString(hstring);
        }
    }

    static long ticksToMillis(long ticks) { return ticks / TICKS_PER_MS; }
    static long dateTimeToEpochMillis(long ticks) { return ticks <= 0 ? 0 : (ticks - UNIX_EPOCH_TICKS) / TICKS_PER_MS; }

    /**
     * Waits for an {@code IAsyncOperation<T>} by polling {@code IAsyncInfo.Status}; avoids implementing a
     * COM completion delegate. Returns the result object (may be null) and releases nothing but the info.
     */
    static ComObject await(ComObject operation, long timeoutMs, String what) {
        try (ComObject info = operation.queryInterface(IID_IASYNC_INFO)) {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
            long sleepNanos = 200_000L;
            while (true) {
                int status = info.getInt(7);
                switch (status) {
                    case 1 -> { // Completed
                        ComObject result = operation.getObject(8);
                        info.invoke(10); // Close
                        return result;
                    }
                    case 2 -> throw new WinRtException(what + " was cancelled", 0x800704C7);
                    case 3 -> throw new WinRtException(what + " failed", info.getInt(8));
                    default -> {
                        if (System.nanoTime() > deadline) {
                            info.invoke(9); // Cancel
                            throw new WinRtException(what + " timed out", 0x800705B4);
                        }
                        LockSupport.parkNanos(sleepNanos);
                        sleepNanos = Math.min(sleepNanos * 2, 8_000_000L);
                    }
                }
            }
        }
    }

    /** Owned reference to a COM/WinRT interface pointer; {@link #close()} releases it once. */
    static final class ComObject implements AutoCloseable {
        final Pointer pointer;
        private boolean released;

        ComObject(Pointer pointer) {
            if (pointer == null) throw new IllegalArgumentException("null interface pointer");
            this.pointer = pointer;
        }

        int invoke(int slot, Object... args) {
            if (released) throw new IllegalStateException("COM object already released");
            Pointer function = pointer.getPointer(0).getPointer((long) slot * Native.POINTER_SIZE);
            Object[] full = new Object[args.length + 1];
            full[0] = pointer;
            System.arraycopy(args, 0, full, 1, args.length);
            return Function.getFunction(function, Function.ALT_CONVENTION).invokeInt(full);
        }

        ComObject queryInterface(Guid.IID iid) {
            PointerByReference out = new PointerByReference();
            check(invoke(0, new Guid.REFIID(iid), out), "QueryInterface " + iid);
            return new ComObject(out.getValue());
        }

        /** Calls a getter returning an interface; null when the getter returns a null pointer. */
        ComObject getObject(int slot, Object... leadingArgs) {
            PointerByReference out = new PointerByReference();
            Object[] args = new Object[leadingArgs.length + 1];
            System.arraycopy(leadingArgs, 0, args, 0, leadingArgs.length);
            args[leadingArgs.length] = out;
            check(invoke(slot, args), "vtable slot " + slot);
            Pointer value = out.getValue();
            return value == null ? null : new ComObject(value);
        }

        String getString(int slot) {
            PointerByReference out = new PointerByReference();
            check(invoke(slot, out), "string getter slot " + slot);
            return takeString(out.getValue());
        }

        int getInt(int slot) {
            IntByReference out = new IntByReference();
            check(invoke(slot, out), "int getter slot " + slot);
            return out.getValue();
        }

        long getLong(int slot) {
            LongByReference out = new LongByReference();
            check(invoke(slot, out), "long getter slot " + slot);
            return out.getValue();
        }

        double getDouble(int slot) {
            DoubleByReference out = new DoubleByReference();
            check(invoke(slot, out), "double getter slot " + slot);
            return out.getValue();
        }

        @Override public void close() {
            if (released) return;
            try { invoke(2); }
            finally { released = true; }
        }
    }

    static final class WinRtException extends RuntimeException {
        final int hresult;
        WinRtException(String operation, int hresult) {
            super(operation + " (HRESULT 0x" + Integer.toHexString(hresult).toUpperCase() + ")");
            this.hresult = hresult;
        }
    }
}
