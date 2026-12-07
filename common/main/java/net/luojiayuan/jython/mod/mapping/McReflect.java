package net.luojiayuan.jython.mod.mapping;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.luojiayuan.jython.mod.platform.PlatformHooks;

public class McReflect {

    /**
     * Level-1 caches: class lookup, hierarchy walk and runtime -> named class
     * mapping. These never change for the lifetime of the game, so they are
     * filled once and reused.
     */
    private static final Map<String, Class<?>> CLASS_CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<Class<?>>> HIERARCHY_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, String> NAMED_CLASS_CACHE = new ConcurrentHashMap<>();

    /**
     * Level-2 caches: resolved members keyed by runtime class + named member +
     * normalized argument signature (+ mapping mode). Polyglot arguments are
     * normalized to a placeholder so equivalent script calls share an entry.
     */
    private static final Map<String, Method> METHOD_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Field> FIELD_CACHE = new ConcurrentHashMap<>();

    /**
     * Returns the runtime class name for a given Yarn class name.
     * Used by GraalPy: java.type() requires a string class name.
     */
    public static String getClassName(String yarnClass) throws Exception {
        if (usesDirectNames()) {
            return yarnClass;
        }
        String className = resolveMappedClassName(yarnClass);
        if (className == null) {
            throw new RuntimeException("Mapping not found: " + yarnClass);
        }
        return className;
    }

    /**
     * Resolves the runtime (intermediary) class name for a Yarn class name,
     * handling inner classes written with '.' (Item.Properties -> Item$Properties).
     *
     * @return the intermediary class name, or {@code null} when unmapped
     */
    private static String resolveMappedClassName(String yarnClass) {
        String className = MappingBridge.getObfClass(yarnClass);
        if (className == null && yarnClass.contains(".")) {
            // Inner classes may be written with '.' in Python (Item.Properties)
            // while mappings use '$' (Item$Properties). Try right-to-left.
            String candidate = yarnClass;
            int idx = candidate.lastIndexOf('.');
            while (idx > 0) {
                candidate = candidate.substring(0, idx) + '$' + candidate.substring(idx + 1);
                className = MappingBridge.getObfClass(candidate);
                if (className != null) {
                    break;
                }
                idx = candidate.lastIndexOf('.');
            }
        }
        return className;
    }

    /**
     * Resolves a field by its Yarn name. In production Fabric the runtime
     * field name is intermediary (field_xxx), so the Yarn name is translated
     * via the mapping bridge; dev / NeoForge compare directly.
     */
    private static Field findField(String yarnClass, Class<?> clazz, String yarnFieldName)
            throws NoSuchFieldException {
        String runtimeFieldName;
        if (usesDirectNames()) {
            runtimeFieldName = yarnFieldName;
        } else {
            runtimeFieldName = MappingBridge.getObfField(yarnClass, yarnFieldName);
            if (runtimeFieldName == null) {
                runtimeFieldName = yarnFieldName;
            }
        }
        return clazz.getField(runtimeFieldName);
    }

    /**
     * Whether runtime class names can be used directly without mapping.
     * True in dev environments (Yarn names) and on NeoForge production
     * (official Mojang names, which match the Yarn names on 1.21.11).
     */
    private static boolean usesDirectNames() {
        return PlatformHooks.get().isDevelopmentEnvironment()
                || PlatformHooks.get().usesOfficialMappings();
    }

    /**
     * Returns the Java Class object for a given Yarn class name.
     */
    public static Class<?> getClass(String yarnClass) throws Exception {
        String className = getClassName(yarnClass);
        return classForName(className);
    }

    private static Class<?> classForName(String runtimeClassName) throws ClassNotFoundException {
        Class<?> cached = CLASS_CACHE.get(runtimeClassName);
        if (cached != null) {
            return cached;
        }
        Class<?> cls = Class.forName(runtimeClassName);
        CLASS_CACHE.putIfAbsent(runtimeClassName, cls);
        return cls;
    }

    /**
     * Runtime class name of a live object (used by the Python object proxy to
     * decide whether the object needs wrapping).
     */
    public static String runtimeClassName(Object target) {
        return target == null ? "" : target.getClass().getName();
    }

    /**
     * Whether {@code target} is an instance of the given named class.
     * Returns {@code false} when the class cannot be resolved (e.g. a
     * Minecraft class name on Paper).
     */
    public static boolean isInstance(Object target, String yarnClass) {
        if (target == null) {
            return false;
        }
        try {
            return getClass(yarnClass).isInstance(target);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Whether an object declares (or inherits) a method with the given named
     * name, regardless of parameter types. Used by the proxy to decide between
     * "method" and "field" semantics on attribute access.
     */
    public static boolean hasMethod(Object target, String yarnMethod) {
        if (target == null) {
            return false;
        }
        boolean direct = usesDirectNames();
        for (Class<?> clazz : hierarchyOf(target.getClass())) {
            String yarnClass = direct ? clazz.getName() : namedClassNameOrSelf(clazz);
            if (yarnClass == null) {
                continue;
            }
            for (Method m : clazz.getMethods()) {
                String named = direct ? m.getName() : namedMethodOf(clazz, m.getName());
                if (named == null) {
                    continue;
                }
                if (yarnMethod.equals(named)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether an object declares (or inherits) a field with the given named
     * name. Used by the proxy for attribute access.
     */
    public static boolean hasField(Object target, String yarnField) {
        return resolveField(target == null ? null : target.getClass(), yarnField) != null;
    }

    /**
     * Reads an instance field by its named name (walks the superclass chain).
     */
    public static Object getField(Object target, String yarnField) {
        Field field = resolveField(target == null ? null : target.getClass(), yarnField);
        if (field == null) {
            throw new RuntimeException("Field not found: " + yarnField);
        }
        try {
            field.setAccessible(true);
            return field.get(target);
        } catch (IllegalAccessException e) {
            throw new RuntimeException("Failed to read field: " + yarnField, e);
        }
    }

    /**
     * Writes an instance field by its named name (walks the superclass chain).
     */
    public static void setField(Object target, String yarnField, Object value) {
        Field field = resolveField(target == null ? null : target.getClass(), yarnField);
        if (field == null) {
            throw new RuntimeException("Field not found: " + yarnField);
        }
        try {
            field.setAccessible(true);
            field.set(target, narrowArg(value, field.getType()));
        } catch (IllegalAccessException e) {
            throw new RuntimeException("Failed to write field: " + yarnField, e);
        }
    }

    private static Field resolveField(Class<?> runtimeClass, String yarnField) {
        if (runtimeClass == null) {
            return null;
        }
        boolean direct = usesDirectNames();
        String key = runtimeClass.getName() + "#" + yarnField + "#" + (direct ? "d" : "m");
        Field cached = FIELD_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        for (Class<?> clazz : hierarchyOf(runtimeClass)) {
            String yarnClass = direct ? clazz.getName() : namedClassNameOrSelf(clazz);
            if (yarnClass == null) {
                continue;
            }
            String runtimeField;
            if (direct) {
                runtimeField = yarnField;
            } else {
                runtimeField = MappingBridge.getObfField(yarnClass, yarnField);
                if (runtimeField == null) {
                    // Unmapped class (JDK / library): field names are identical.
                    runtimeField = MappingBridge.hasClass(clazz.getName()) ? null : yarnField;
                }
            }
            if (runtimeField == null) {
                continue;
            }
            try {
                Field field = clazz.getDeclaredField(runtimeField);
                FIELD_CACHE.putIfAbsent(key, field);
                return field;
            } catch (NoSuchFieldException ignored) {
                // keep walking the hierarchy
            }
        }
        return null;
    }

    private static List<Class<?>> hierarchyOf(Class<?> runtimeClass) {
        return HIERARCHY_CACHE.computeIfAbsent(runtimeClass, clazz -> {
            Set<Class<?>> out = new LinkedHashSet<>();
            collectHierarchy(clazz, out);
            return Collections.unmodifiableList(new ArrayList<>(out));
        });
    }

    private static String namedClassName(String runtimeClassName) {
        String cached = NAMED_CLASS_CACHE.get(runtimeClassName);
        if (cached != null) {
            return cached;
        }
        String named = MappingBridge.getNamedClass(runtimeClassName);
        if (named != null) {
            NAMED_CLASS_CACHE.putIfAbsent(runtimeClassName, named);
        }
        return named;
    }

    /**
     * Named class name for hierarchy walking. Mapped Minecraft classes use the
     * mapping bridge; unmapped classes (JDK / libraries) keep their own name
     * because member names are identical in every namespace. Returns
     * {@code null} for a Minecraft class that is missing from the mapping.
     */
    private static String namedClassNameOrSelf(Class<?> clazz) {
        String named = namedClassName(clazz.getName());
        if (named != null) {
            return named;
        }
        return MappingBridge.hasClass(clazz.getName()) ? null : clazz.getName();
    }

    /**
     * Named method name for a runtime method on the given class. Unmapped
     * Minecraft methods return {@code null} (skipped); methods inherited from
     * unmapped JDK / library classes keep their name.
     */
    private static String namedMethodOf(Class<?> clazz, String runtimeMethod) {
        String named = MappingBridge.getNamedMethod(clazz.getName(), runtimeMethod);
        if (named != null) {
            return named;
        }
        return MappingBridge.hasClass(clazz.getName()) ? null : runtimeMethod;
    }

    private static String argSignature(Object[] args) {
        if (args == null || args.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Object arg : args) {
            sb.append('|');
            if (arg == null) {
                sb.append("null");
                continue;
            }
            String name = arg.getClass().getName();
            if (name.contains("polyglot") || name.contains("truffle")) {
                sb.append("poly");
            } else {
                sb.append(name);
            }
        }
        return sb.toString();
    }

    /**
     * Resolves a method by named name and argument types, walking the
     * superclass/interface hierarchy. Results are cached by runtime class,
     * named name and normalized argument signature.
     */
    private static Method resolveMethod(Class<?> runtimeClass, String yarnMethod, Object[] args) {
        boolean direct = usesDirectNames();
        String key = runtimeClass.getName() + "#" + yarnMethod + "#" + argSignature(args)
                + "#" + (direct ? "d" : "m");
        Method cached = METHOD_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        for (Class<?> clazz : hierarchyOf(runtimeClass)) {
            String yarnClass = direct ? clazz.getName() : namedClassNameOrSelf(clazz);
            if (yarnClass == null) {
                continue;
            }
            Method matched = null;
            for (Method m : clazz.getMethods()) {
                String named = direct ? m.getName() : namedMethodOf(clazz, m.getName());
                if (named == null || !yarnMethod.equals(named)) {
                    continue;
                }
                if (!isArgsMatch(m.getParameterTypes(), args)) {
                    continue;
                }
                if (matched == null || isMoreSpecific(m.getParameterTypes(), matched.getParameterTypes())) {
                    matched = m;
                }
            }
            if (matched != null) {
                METHOD_CACHE.putIfAbsent(key, matched);
                return matched;
            }
        }
        return null;
    }

    public static Object call(
            String yarnClass,
            String yarnMethod,
            Object instance,
            Object... args
    ) throws Exception {

        boolean devEnv = usesDirectNames();

        String className;
        if (devEnv) {
            className = yarnClass;
        } else {
            className = resolveMappedClassName(yarnClass);
        }


        if (className == null) {
            throw new RuntimeException("找不到映射: " + yarnClass);
        }
        Class<?> clazz = classForName(className);

        // Handle constructors
        if ("<init>".equals(yarnMethod)) {
            Constructor<?> matched = null;
            for (Constructor<?> c : clazz.getConstructors()) {
                if (isArgsMatch(c.getParameterTypes(), args)) {
                    if (matched != null) {
                        if (isMoreSpecific(c.getParameterTypes(), matched.getParameterTypes())) {
                            matched = c;
                        } else if (!isMoreSpecific(matched.getParameterTypes(), c.getParameterTypes())) {
                            throw new RuntimeException("Constructor overload conflict: " + yarnClass);
                        }
                    } else {
                        matched = c;
                    }
                }
            }
            if (matched == null) {
                throw new RuntimeException("Constructor not found: " + yarnClass);
            }
            matched.setAccessible(true);
            Class<?>[] paramTypes = matched.getParameterTypes();
            Object[] unpackedArgs = new Object[args.length];
            for (int i = 0; i < args.length; i++) {
                unpackedArgs[i] = narrowArg(unpackPolyglotValue(args[i], paramTypes[i]), paramTypes[i]);
            }
            return matched.newInstance(unpackedArgs);
        }

        // Try field access (static fields, no args)
        if (instance == null && (args == null || args.length == 0)) {
            try {
                Field field = findField(yarnClass, clazz, yarnMethod);
                if (field != null) {
                    return field.get(null);
                }
            } catch (NoSuchFieldException | IllegalAccessException e) {
                // Not a field, continue to look for methods
            }
        }

        Method matched = null;

        // Runtime method names differ by platform:
        //  - dev / NeoForge: Yarn (named) names, compare directly
        //  - Fabric production: intermediary names, reverse-map to Yarn first
        boolean directNames = usesDirectNames();
        for (Method m : clazz.getMethods()) {
            String methodName = m.getName();
            if (!directNames) {
                String named = namedMethodOf(clazz, methodName);
                if (named == null || !named.equals(yarnMethod)) {
                    continue;
                }
            } else if (!methodName.equals(yarnMethod)) {
                continue;
            }

            if (isArgsMatch(m.getParameterTypes(), args)) {
                if (matched != null) {
                    if (isMoreSpecific(m.getParameterTypes(), matched.getParameterTypes())) {
                        matched = m;
                    } else if (!isMoreSpecific(matched.getParameterTypes(), m.getParameterTypes())) {
                        throw new RuntimeException("Method overload conflict: " + yarnMethod);
                    }
                } else {
                    matched = m;
                }
            }
        }

        if (matched == null) {
            throw new RuntimeException("Method not found: " + yarnMethod);
        }

        matched.setAccessible(true);
        
        // Unpack GraalPy Value objects and narrow numeric types
        Object unpackedInstance = unpackPolyglotValue(instance, clazz);
        Class<?>[] paramTypes = matched.getParameterTypes();
        Object[] unpackedArgs = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            unpackedArgs[i] = narrowArg(unpackPolyglotValue(args[i], paramTypes[i]), paramTypes[i]);
        }
        
        try {
            return matched.invoke(unpackedInstance, unpackedArgs);
        } catch (Exception e) {
            StringBuilder sb = new StringBuilder();
            sb.append("invoke failed: ").append(clazz.getName()).append(".").append(matched.getName()).append("(");
            for (int i = 0; i < paramTypes.length; i++) {
                if (i > 0) sb.append(", ");
                sb.append(paramTypes[i].getSimpleName());
            }
            sb.append(") with args [");
            for (int i = 0; i < unpackedArgs.length; i++) {
                if (i > 0) sb.append(", ");
                sb.append(unpackedArgs[i] == null ? "null" : unpackedArgs[i].getClass().getName());
            }
            sb.append("]");
            throw new RuntimeException(sb.toString(), e);
        }
    }
    

    /**
     * Mapping-aware invocation without requiring the caller to know the
     * declaring class. It walks the target's superclasses and interfaces,
     * reverse-maps each runtime method name to its Yarn name, and invokes the
     * first matching overload. When no method matches and no arguments were
     * given, an instance field with the same name is read instead.
     *
     * <p>This is the missing piece that lets Python write
     * {@code McReflect.invoke(player, "getInventory")} instead of having to
     * know that {@code getInventory} is declared on {@code Player} and named
     * {@code method_...} at runtime.</p>
     */
    public static Object invoke(Object target, String yarnMethod, Object... args) throws Exception {
        if (target == null) {
            throw new IllegalArgumentException("target is null");
        }
        Method matched = resolveMethod(target.getClass(), yarnMethod, args);
        if (matched != null) {
            matched.setAccessible(true);
            Class<?>[] paramTypes = matched.getParameterTypes();
            Object[] unpackedArgs = new Object[args.length];
            for (int i = 0; i < args.length; i++) {
                unpackedArgs[i] = narrowArg(unpackPolyglotValue(args[i], paramTypes[i]), paramTypes[i]);
            }
            try {
                return matched.invoke(target, unpackedArgs);
            } catch (Exception e) {
                throw new RuntimeException("invoke failed: " + target.getClass().getName()
                        + "." + yarnMethod, e);
            }
        }
        // Field fallback: obj.field is equivalent to McReflect.invoke(obj, "field").
        if (args == null || args.length == 0) {
            Field field = resolveField(target.getClass(), yarnMethod);
            if (field != null) {
                field.setAccessible(true);
                return field.get(target);
            }
        }
        throw new RuntimeException("Method not found: " + yarnMethod + " on " + target.getClass().getName());
    }

    private static void collectHierarchy(Class<?> clazz, Set<Class<?>> out) {
        if (clazz == null || !out.add(clazz)) {
            return;
        }
        collectHierarchy(clazz.getSuperclass(), out);
        for (Class<?> iface : clazz.getInterfaces()) {
            collectHierarchy(iface, out);
        }
    }

    private static Object unpackPolyglotValue(Object obj, Class<?> targetType) {
        if (obj == null) return null;
        Class<?> cls = obj.getClass();
        String name = cls.getName();
        if (name.contains("polyglot") || name.contains("truffle")) {
            try {
                // 1. Try asHostObject (Java object proxy)
                try {
                    Method asHost = cls.getMethod("asHostObject");
                    Object host = asHost.invoke(obj);
                    if (host != null) return host;
                } catch (Exception ignored) {}
                
                // 2. Direct numeric / boolean / char conversion
                if (targetType == float.class || targetType == Float.class) {
                    return cls.getMethod("asFloat").invoke(obj);
                }
                if (targetType == double.class || targetType == Double.class) {
                    return cls.getMethod("asDouble").invoke(obj);
                }
                if (targetType == int.class || targetType == Integer.class) {
                    return cls.getMethod("asInt").invoke(obj);
                }
                if (targetType == long.class || targetType == Long.class) {
                    return cls.getMethod("asLong").invoke(obj);
                }
                if (targetType == boolean.class || targetType == Boolean.class) {
                    return cls.getMethod("asBoolean").invoke(obj);
                }
                if (targetType == char.class || targetType == Character.class) {
                    try {
                        return (char) (int) cls.getMethod("asInt").invoke(obj);
                    } catch (Exception ignored) {}
                    try {
                        return cls.getMethod("asString").invoke(obj);
                    } catch (Exception ignored) {}
                }
                
                // 3. Generic as conversion (boxed types)
                Class<?> boxed = targetType;
                if (targetType == float.class) boxed = Float.class;
                else if (targetType == double.class) boxed = Double.class;
                else if (targetType == int.class) boxed = Integer.class;
                else if (targetType == long.class) boxed = Long.class;
                else if (targetType == boolean.class) boxed = Boolean.class;
                else if (targetType == byte.class) boxed = Byte.class;
                else if (targetType == short.class) boxed = Short.class;
                else if (targetType == char.class) boxed = Character.class;
                return cls.getMethod("as", Class.class).invoke(obj, boxed);
            } catch (Exception e) {
                // Unpack failed, keep original
            }
        }
        return obj;
    }

    private static String getDescriptor(Class<?>[] params, Class<?> ret) {
        StringBuilder sb = new StringBuilder();
        sb.append('(');
        for (Class<?> p : params) {
            sb.append(getTypeDesc(p));
        }
        sb.append(')');
        sb.append(getTypeDesc(ret));
        return sb.toString();
    }

    private static String getTypeDesc(Class<?> cls) {
        if (cls == void.class) return "V";
        if (cls == boolean.class) return "Z";
        if (cls == byte.class) return "B";
        if (cls == char.class) return "C";
        if (cls == short.class) return "S";
        if (cls == int.class) return "I";
        if (cls == long.class) return "J";
        if (cls == float.class) return "F";
        if (cls == double.class) return "D";
        if (cls.isArray()) return "[" + getTypeDesc(cls.getComponentType());
        return "L" + cls.getName().replace('.', '/') + ";";
    }

    private static boolean isArgsMatch(Class<?>[] paramTypes, Object[] args) {
        if (args == null) return paramTypes.length == 0;
        if (paramTypes.length != args.length) return false;
        for (int i = 0; i < paramTypes.length; i++) {
            if (args[i] == null) continue;
            if (!isAssignable(paramTypes[i], args[i].getClass())) return false;
        }
        return true;
    }

    private static Object narrowArg(Object arg, Class<?> targetType) {
        if (arg == null) return null;
        if (targetType == char.class) {
            if (arg instanceof Number) return (char) ((Number) arg).intValue();
            if (arg instanceof Character) return ((Character) arg).charValue();
            if (arg instanceof String) {
                String s = (String) arg;
                if (s.length() != 1) {
                    throw new IllegalArgumentException("Expected single character but got string of length " + s.length());
                }
                return s.charAt(0);
            }
            return arg;
        }
        if (arg instanceof Number) {
            Number n = (Number) arg;
            if (targetType == float.class) return n.floatValue();
            if (targetType == double.class) return n.doubleValue();
            if (targetType == int.class) return n.intValue();
            if (targetType == long.class) return n.longValue();
            if (targetType == short.class) return n.shortValue();
            if (targetType == byte.class) return n.byteValue();
        }
        return arg;
    }

    private static Class<?> primitiveOf(Class<?> cls) {
        if (cls == Boolean.class) return boolean.class;
        if (cls == Byte.class) return byte.class;
        if (cls == Character.class) return char.class;
        if (cls == Short.class) return short.class;
        if (cls == Integer.class) return int.class;
        if (cls == Long.class) return long.class;
        if (cls == Float.class) return float.class;
        if (cls == Double.class) return double.class;
        return cls;
    }

    private static boolean isWideningPrimitive(Class<?> target, Class<?> source) {
        if (target == source) return true;
        if (target == short.class) return source == byte.class;
        if (target == int.class) return source == byte.class || source == short.class || source == char.class;
        if (target == long.class) return source == byte.class || source == short.class || source == char.class || source == int.class;
        if (target == float.class) return source == byte.class || source == short.class || source == char.class || source == int.class || source == long.class;
        if (target == double.class) return source == byte.class || source == short.class || source == char.class || source == int.class || source == long.class || source == float.class;
        return false;
    }

    private static boolean isMoreSpecific(Class<?>[] candidate, Class<?>[] reference) {
        if (candidate.length != reference.length) return false;
        boolean strictlyNarrower = false;
        for (int i = 0; i < candidate.length; i++) {
            if (candidate[i] == reference[i]) continue;
            Class<?> candPrim = primitiveOf(candidate[i]);
            Class<?> refPrim = primitiveOf(reference[i]);
            if (candPrim.isPrimitive() && refPrim.isPrimitive()) {
                if (candPrim == refPrim) continue;
                if (!isWideningPrimitive(refPrim, candPrim)) return false;
                strictlyNarrower = true;
            } else if (candPrim != refPrim) {
                if (!reference[i].isAssignableFrom(candidate[i])) return false;
                strictlyNarrower = true;
            }
        }
        return strictlyNarrower;
    }

    private static boolean isAssignable(Class<?> param, Class<?> arg) {
        String argName = arg.getName();
        if (argName.contains("polyglot") || argName.contains("truffle")) return true;
        if (Number.class.isAssignableFrom(arg)) {
            // Python ints/floats are Number subclasses; accept any numeric primitive target
            return param.isPrimitive() && param != boolean.class;
        }
        if (param.isPrimitive()) {
            if (param == boolean.class) return arg == Boolean.class;
            if (param == char.class) return arg == Character.class || arg == String.class;
            // Character can be widened to any numeric primitive
            return arg == Character.class;
        }
        return param.isAssignableFrom(arg);
    }
}
