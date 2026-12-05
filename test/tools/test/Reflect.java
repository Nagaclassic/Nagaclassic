// Credits: NagasakiGG
package tools.test;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Test-only access to package-private builders and private value constructors.
 */
public final class Reflect {

    private Reflect() {
    }

    public static Class<?> type(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException(missing);
        }
    }

    public static Object call(String owner, String method, Class<?>[] types, Object... args) throws Exception {
        Method target = type(owner).getDeclaredMethod(method, types);
        target.setAccessible(true);
        try {
            return target.invoke(null, args);
        } catch (InvocationTargetException failure) {
            throw unwrap(failure);
        }
    }

    public static byte[] bytes(String owner, String method, Class<?>[] types, Object... args) throws Exception {
        return (byte[]) call(owner, method, types, args);
    }

    public static Object make(String owner, Class<?>[] types, Object... args) throws Exception {
        Constructor<?> target = type(owner).getDeclaredConstructor(types);
        target.setAccessible(true);
        try {
            return target.newInstance(args);
        } catch (InvocationTargetException failure) {
            throw unwrap(failure);
        }
    }

    static Object field(Object owner, String name) throws Exception {
        java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    /** A received frame as a handler gets it: the opcode is already read. */
    static tools.data.input.SeekableLittleEndianAccessor slea(byte[] packet) {
        tools.data.input.SeekableLittleEndianAccessor slea = new tools.data.input.GenericSeekableLittleEndianAccessor(new tools.data.input.ByteArrayByteStream(packet));
        slea.readShort();
        return slea;
    }

    private static Exception unwrap(InvocationTargetException failure) {
        Throwable cause = failure.getCause();
        if (cause instanceof Exception) {
            return (Exception) cause;
        }
        throw new IllegalStateException(cause);
    }

    public static Class<?>[] t(Class<?>... types) {
        return types;
    }
}
