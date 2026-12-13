package space.linuxct.glyphworks.core.ai

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import space.linuxct.glyphworks.matrix.PanelMask
import space.linuxct.glyphworks.toyengine.*
import kotlin.random.Random

/** Check exactly the compact program and artwork the editor will store, without phone I/O. */
internal object ToyAiChecks {
    data class Checked(val toy: Toy, val preview: JsonObject)

    fun check(draft: Toy): Checked {
        val program = ToyCode.parse(draft.code)
        val candidate = draft.copy(code = ToyCode.serialize(program), modified = System.currentTimeMillis() / 1000)
        val bytes = ToyBudget.measure(candidate).bytes
        require(bytes <= ToyBudget.MAX_BYTES) { "Draft uses $bytes of 5120 bytes. Remove ${bytes - ToyBudget.MAX_BYTES} bytes." }
        val decoded = ToyJson.decode(ToyJson.encode(candidate))
        if (decoded is ToyJson.Result.Invalid) error(decoded.reason)
        val toy = (decoded as ToyJson.Result.Ok).toy
        val stored = ToyCode.parse(toy.code)
        checkStatements(stored.onStart + stored.onPress + stored.onTick, toy)
        return Checked(toy, preview(toy, stored))
    }

    // A missing frame in a rarely-taken branch won't necessarily show up in the simulation.
    private fun checkStatements(body: List<Stmt>, toy: Toy) {
        for (stmt in body) when (stmt) {
            is Assign -> checkExpr(stmt.value, toy)
            is ExprStmt -> checkExpr(stmt.e, toy)
            is ForEach -> checkStatements(stmt.body, toy)
            is While -> {
                checkExpr(stmt.cond, toy)
                checkStatements(stmt.body, toy)
            }
            is If -> {
                for ((condition, branch) in stmt.branches) {
                    checkExpr(condition, toy)
                    checkStatements(branch, toy)
                }
                checkStatements(stmt.orelse.orEmpty(), toy)
            }
        }
    }

    private fun checkExpr(expr: Expr, toy: Toy) {
        when (expr) {
            is Call -> {
                val n = expr.args.size
                val range = when (expr.fn) {
                    "play_anim" -> 1..3
                    "poly" -> 1..Int.MAX_VALUE
                    "show_frame", "wait", "game_mode", "abs" -> 1..1
                    "min", "max", "random" -> 2..2
                    else -> 0..0
                }
                require(n in range) { "${expr.fn} takes $range arguments, got $n." }
                val name = (expr.args.firstOrNull() as? StrLit)?.v
                when (expr.fn) {
                    "show_frame" -> require(name == null || name in toy.framedata) { "No frame named '$name'." }
                    "play_anim" -> require(name == null || name in toy.animation) { "No animation named '$name'." }
                    "poly" -> require(expr.args.all { it is Point }) { "poly needs (x,y) pairs." }
                }
                expr.args.forEach { checkExpr(it, toy) }
                expr.kwargs.forEach { checkExpr(it.second, toy) }
            }
            is MethodCall -> {
                val n = when (expr.name) {
                    "move", "set_pos" -> 2
                    "destroy" -> 0
                    "collided_with" -> 1
                    else -> error("Unknown method ${expr.name}.")
                }
                require(expr.args.size == n) { "${expr.name} takes $n arguments." }
                checkExpr(expr.obj, toy)
                expr.args.forEach { checkExpr(it, toy) }
            }
            is Attr -> {
                require(expr.name in setOf("x", "y", "tag", "collided")) { "Unknown property ${expr.name}." }
                checkExpr(expr.obj, toy)
            }
            is Point -> { checkExpr(expr.x, toy); checkExpr(expr.y, toy) }
            is Unary -> checkExpr(expr.e, toy)
            is Bin -> { checkExpr(expr.l, toy); checkExpr(expr.r, toy) }
            else -> Unit
        }
    }

    private fun preview(toy: Toy, program: ToyProgram): JsonObject = buildJsonObject {
        var time = 0L
        val clock = ToyClock { time }
        val runtime = ToyRuntime(toy, clock, program, random = Random(0), sensors = DemoSensors(clock))
        try {
            runtime.start()
            for (ms in 0L..1500L step 50L) {
                time = ms
                runtime.advance()
                if (time == 0L || time == 300L || time == 600L || time == 1500L) {
                    put("${ms}ms", picture(runtime.render()))
                }
                if (time == 300L && !runtime.stopped) {
                    runtime.press()
                    runtime.advance()
                    put("after_press", picture(runtime.render()))
                }
                require(runtime.errors.isEmpty()) { "At ${ms}ms: ${runtime.errors.first()}" }
                if (runtime.stopped) {
                    put("stopped_ms", ms)
                    break
                }
            }
        } finally {
            runtime.close()
        }
    }

    fun picture(cells: IntArray): String = (0 until GRID).joinToString("\n") { y ->
        buildString {
            for (x in 0 until GRID) append(when {
                !PanelMask.contains(x, y, GRID) -> ' '
                cells[cellId(x, y)] == 0 -> '.'
                cells[cellId(x, y)] < 75 -> '+'
                else -> '#'
            })
        }
    }
}
