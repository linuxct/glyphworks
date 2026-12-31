package space.linuxct.glyphworks.toyengine

import android.content.Context
import android.os.BatteryManager
import android.os.IBinder
import android.os.IInterface
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * A fixed, public framework read path. Resolve it once, including all return types, before
 * invoking anything. No app class loader, accessibility overrides, constructors, callbacks,
 * arbitrary static calls, object parameters or object references in the script interpreter.
 */
internal class AndroidToyRead private constructor(private val steps: List<(Any?) -> Any?>) {
    fun snapshot(): Any? = platformRead { invoke() }

    private fun invoke(): Any? {
        var result: Any? = null
        for (step in steps) result = step(result) ?: return null
        return when (val value = result) {
            is Boolean -> value
            is String -> value.takeIf { it.length <= 128 }
            is Float, is Double -> (value as Number).toDouble().takeIf(Double::isFinite)
            is Number -> value.toLong()
            else -> null
        }
    }

    /** Metadata only. An integer argument or another getter may still be needed. */
    class Member(val key: String, val type: String, val takesInt: Boolean, val continues: Boolean) {
        val signature get() = if (takesInt) "$key(int)" else key
    }

    companion object {
        private fun scalar(type: Class<*>) = type == String::class.java ||
            (type.isPrimitive && type != Void.TYPE && type != Char::class.javaPrimitiveType)

        private fun traversable(type: Class<*>): Boolean {
            val name = type.name
            return (name.startsWith("android.") || name.startsWith("java.time.")) &&
                !name.contains("Contact", ignoreCase = true) && !name.startsWith("android.provider.") &&
                !name.startsWith("android.database.") && !name.startsWith("android.system.") &&
                !name.startsWith("android.webkit.") && !name.startsWith("android.os.storage.") &&
                !Context::class.java.isAssignableFrom(type) && !IBinder::class.java.isAssignableFrom(type) &&
                !IInterface::class.java.isAssignableFrom(type) && !AutoCloseable::class.java.isAssignableFrom(type)
        }

        private fun readableClass(owner: String) = Class.forName(owner, false, Context::class.java.classLoader)
            .takeIf { traversable(it) && Modifier.isPublic(it.modifiers) }

        private fun readable(field: Field) = Modifier.isStatic(field.modifiers) && scalar(field.type) &&
            traversable(field.declaringClass) && !field.isSynthetic

        private fun readable(method: Method, static: Boolean) = Modifier.isStatic(method.modifiers) == static &&
            traversable(method.declaringClass) && !method.isSynthetic

        private fun argument(part: String) = part.substringAfter('(', "").removeSuffix(")").toIntOrNull()

        private fun getter(type: Class<*>, part: String, arg: Int?, static: Boolean): Method? {
            val name = part.substringBefore('(')
            val method = if (arg == null) type.getMethod(name) else type.getMethod(name, Integer.TYPE)
            return method.takeIf { readable(it, static) }
        }

        /**
         * Browse a class or the return type of a getter chain. The service registry supplies
         * only a name: never obtain the service, read a field or invoke a getter here.
         */
        fun members(context: Context, prefix: String): List<Member> = platformRead {
            if (prefix.length > 192) return@platformRead null
            val owner = ToySources.owner(prefix) ?: return@platformRead null
            val calendar = owner.startsWith("java.time.")
            val path = if (calendar && prefix == owner) "$owner.now" else prefix
            if (path != owner && !(calendar && path == "$owner.now") && !ToySources.validKey(path)) {
                return@platformRead null
            }
            var type = readableClass(owner) ?: return@platformRead null
            val service = !calendar && context.getSystemServiceName(type) != null
            if (path != owner) {
                if (!calendar && !service) return@platformRead null
                for ((i, part) in path.substring(owner.length + 1).split('.').withIndex()) {
                    val method = getter(type, part, argument(part), calendar && i == 0) ?: return@platformRead null
                    type = method.returnType
                    if (!traversable(type)) return@platformRead null
                }
            }
            buildList<Member> {
                if (path == owner) for (field in type.fields) {
                    if (!field.name.first().isUpperCase() || !readable(field)) continue
                    val key = "$path.${field.name}"
                    if (ToySources.validKey(key)) add(Member(key, field.type.simpleName, false, false))
                }
                if (service || calendar) for (method in type.methods) {
                    if (!method.name.first().isLowerCase() || !readable(method, static = false)) continue
                    val takesInt = when (method.parameterCount) {
                        0 -> false
                        1 -> if (method.parameterTypes[0] == Integer.TYPE) true else continue
                        else -> continue
                    }
                    val result = method.returnType
                    val continues = !scalar(result)
                    if (continues && !traversable(result)) continue
                    val key = "$path.${method.name}"
                    // Check the shortest possible argument and continuation against the same
                    // length, depth and getter rules as a hand-written key.
                    val candidate = if (takesInt) "$key(0)" else key
                    if (ToySources.validKey(if (continues) "$candidate.isX" else candidate)) {
                        add(Member(key, result.simpleName, takesInt, continues))
                    }
                }
                sortWith(compareBy<Member> { it.key[path.length + 1].isUpperCase() }.thenBy { it.key })
            }
        }.orEmpty()

        /** Match a syntax-checked key to its overload, preserving arguments on earlier steps. */
        fun match(key: String, members: List<Member>): Member? {
            val name = if (key.endsWith(')')) key.substringBeforeLast('(') else key
            val takesInt = name != key && !key.endsWith("()")
            return members.firstOrNull { it.key == name && it.takesInt == takesInt }
        }

        fun resolve(context: Context, key: String): AndroidToyRead? = platformRead { bind(context, key) }

        /** Explicit user action only. Never called by discovery, parsing or model tools. */
        fun preview(context: Context, key: String): ReadingSample =
            platformRead<ReadingSample>(denied = ReadingSample.Denied) {
                bind(context, key)?.invoke()?.let { ReadingSample.Value(it) }
            } ?: ReadingSample.Unavailable

        private fun bind(context: Context, key: String): AndroidToyRead? {
            if (!ToySources.validKey(key)) return null
            val owner = ToySources.owner(key) ?: return null
            val root = readableClass(owner) ?: return null
            val parts = key.substring(owner.length + 1).split('.')
            if (parts.singleOrNull()?.first()?.isUpperCase() == true) {
                val field = root.getField(parts.first())
                if (!readable(field)) return null
                return AndroidToyRead(listOf({ field.get(null) }))
            }
            val steps = mutableListOf<(Any?) -> Any?>()
            var type = root
            val calendar = owner.startsWith("java.time.")
            if (!calendar) {
                val service = context.getSystemService(root) ?: return null
                steps.add { service }
            }
            for ((index, part) in parts.withIndex()) {
                val arg = argument(part)
                val method = getter(type, part, arg, calendar && index == 0) ?: return null
                type = method.returnType
                if (index == parts.lastIndex) {
                    if (!scalar(type)) return null
                } else if (!traversable(type)) return null
                // BatteryManager uses these sentinels for an unsupported property. Other
                // Android ints/longs (including constants) can legitimately have these values.
                val missing: Number? = if (method.declaringClass == BatteryManager::class.java) when (method.name) {
                    "getIntProperty" -> Int.MIN_VALUE
                    "getLongProperty" -> Long.MIN_VALUE
                    else -> null
                } else null
                steps.add { target ->
                    val value = if (arg == null) method.invoke(target) else method.invoke(target, arg)
                    if (missing != null && missing == value) null else value
                }
            }
            return AndroidToyRead(steps)
        }

        // Missing OEM services, API-level differences, a revoked permission or invalid stream ID
        // mean the caller gets its own fallback. Do not log the query or the returned data.
        private inline fun <T> platformRead(denied: T? = null, block: () -> T?): T? = try {
            block()
        } catch (e: InvocationTargetException) {
            if (e.cause is SecurityException) denied else null
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: SecurityException) {
            denied
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        } catch (_: LinkageError) {
            null
        }
    }
}
