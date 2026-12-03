import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.io.File;
import java.lang.reflect.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Offline check of a built code mod against the REAL game jar (no game start needed):
 *   java -cp <asm jars>:build/tools CheckRefs <mod.jar> <game.jar> <EdenModLoader.jar>
 * 1. every field / method the mod uses on game, libGDX or loader classes must exist with the same type / signature
 *    (obfuscated names change with game updates: this catches a stale name before the game does);
 * 2. every mod class is loaded, linked and verified by the JVM with the game jar + loader as its parent,
 *    the same class loader layout the loader uses at runtime.
 */
public class CheckRefs {
    public static void main(String[] a) throws Exception {
        File mod = new File(a[0]);
        URLClassLoader parent = new URLClassLoader(new URL[]{new File(a[1]).toURI().toURL(), new File(a[2]).toURI().toURL()}, ClassLoader.getPlatformClassLoader());
        int refs = 0, bad = 0;
        List<String> names = new ArrayList<>();
        try (JarFile jar = new JarFile(mod)) {
            for (Enumeration<JarEntry> en = jar.entries(); en.hasMoreElements(); ) {
                JarEntry e = en.nextElement();
                if (!e.getName().endsWith(".class")) continue;
                ClassNode cn = new ClassNode();
                new ClassReader(jar.getInputStream(e)).accept(cn, 0);
                names.add(cn.name.replace('/', '.'));
                for (MethodNode m : cn.methods) for (AbstractInsnNode in : m.instructions) {
                    String owner = null, name = null, desc = null; boolean field = false;
                    if (in instanceof FieldInsnNode) { FieldInsnNode f = (FieldInsnNode) in; owner = f.owner; name = f.name; desc = f.desc; field = true; }
                    else if (in instanceof MethodInsnNode) { MethodInsnNode f = (MethodInsnNode) in; owner = f.owner; name = f.name; desc = f.desc; }
                    else if (in instanceof TypeInsnNode) { owner = ((TypeInsnNode) in).desc; }
                    if (owner == null || owner.startsWith("[") || !(owner.startsWith("net/osaris/") || owner.startsWith("com/badlogic/") || owner.startsWith("edenmod/"))) continue;
                    refs++;
                    String what = owner + (name == null ? "" : "." + name + " " + desc);
                    try {
                        Class<?> c = Class.forName(owner.replace('/', '.'), false, parent);
                        if (name == null) continue;
                        if (field) {
                            Field f = findField(c, name);
                            if (f == null || !Type.getDescriptor(f.getType()).equals(desc)) { bad++; System.out.println("MISSING field " + what + " (in " + cn.name + ")"); }
                        } else if (!hasMethod(c, name, desc)) { bad++; System.out.println("MISSING method " + what + " (in " + cn.name + ")"); }
                    } catch (ClassNotFoundException ex) { bad++; System.out.println("MISSING class " + what + " (in " + cn.name + ")"); }
                }
            }
        }
        URLClassLoader modLoader = new URLClassLoader(new URL[]{mod.toURI().toURL()}, parent);
        for (String n : names) {
            try { Class<?> c = Class.forName(n, true, modLoader); c.getDeclaredMethods(); System.out.println("JVM verify " + n + ": OK"); }
            catch (Throwable t) { bad++; System.out.println("JVM verify " + n + ": FAILED " + t); }
        }
        System.out.println(refs + " references to game / libGDX / loader classes checked, " + bad + " problem(s)");
        System.out.println(bad == 0 ? "RESULT: PASS" : "RESULT: FAIL");
        System.exit(bad == 0 ? 0 : 1);
    }
    static Field findField(Class<?> c, String n) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) if (f.getName().equals(n)) return f;
            for (Class<?> i : k.getInterfaces()) for (Field f : i.getFields()) if (f.getName().equals(n)) return f;
        }
        return null;
    }
    static boolean hasMethod(Class<?> c, String n, String desc) {
        Deque<Class<?>> todo = new ArrayDeque<>(); todo.add(c);
        while (!todo.isEmpty()) {
            Class<?> k = todo.poll();
            if (n.equals("<init>")) { for (Constructor<?> m : k.getDeclaredConstructors()) if (Type.getConstructorDescriptor(m).equals(desc)) return true; return false; }
            for (Method m : k.getDeclaredMethods()) if (m.getName().equals(n) && Type.getMethodDescriptor(m).equals(desc)) return true;
            if (k.getSuperclass() != null) todo.add(k.getSuperclass());
            todo.addAll(Arrays.asList(k.getInterfaces()));
        }
        return n.equals("<init>") ? false : (c.isInterface() && hasMethod(Object.class, n, desc));
    }
}
