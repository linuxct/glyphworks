package space.linuxct.glyphworks.toyengine.ui

import androidx.annotation.StringRes
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.toyengine.editor.Action
import space.linuxct.glyphworks.toyengine.editor.ExprKind
import space.linuxct.glyphworks.toyengine.editor.ExprKinds

/** Which action chip a node came from, or null for a step the chips cannot make (shown as "Run"). */
fun actionOf(n: TNode): Action? = when (n) {
    is TIf -> Action.IF
    is TWhile -> Action.WHILE
    is TFor -> Action.FOR_EACH
    is TSet -> if ((n.value as? Call)?.fn == "poly") Action.CREATE_POLY else Action.SET_VAR
    is TDo -> when (val c = n.call) {
        is MethodCall -> if (c.name in setOf("move", "set_pos", "destroy")) Action.MOVE_POLY else null
        is Call -> when (c.fn) {
            "show_frame" -> Action.SHOW_FRAME
            "show_number" -> Action.SHOW_NUMBER
            "show_text" -> Action.SHOW_TEXT
            "play_anim" -> Action.PLAY_ANIM
            "stop" -> Action.STOP
            "wait" -> Action.WAIT
            "game_mode" -> Action.GAME_MODE
            else -> null
        }
        else -> null
    }
}

@StringRes
fun titleRes(a: Action?): Int = when (a) {
    Action.IF -> R.string.toy_act_if
    Action.WHILE -> R.string.toy_act_while
    Action.SET_VAR -> R.string.toy_act_set
    Action.CREATE_POLY -> R.string.toy_act_create
    Action.MOVE_POLY -> R.string.toy_act_move
    Action.FOR_EACH -> R.string.toy_act_for
    Action.SHOW_FRAME -> R.string.toy_act_show
    Action.SHOW_NUMBER -> R.string.toy_act_show_number
    Action.SHOW_TEXT -> R.string.toy_act_show_text
    Action.PLAY_ANIM -> R.string.toy_act_play
    Action.STOP -> R.string.toy_act_stop
    Action.WAIT -> R.string.toy_act_wait
    Action.GAME_MODE -> R.string.toy_act_game
    null -> R.string.toy_act_run
}

@StringRes
fun kindRes(k: ExprKind): Int = when (k) {
    ExprKind.NUMBER -> R.string.toy_k_number
    ExprKind.TEXT -> R.string.toy_k_text
    ExprKind.BOOL -> R.string.toy_k_bool
    ExprKind.VARIABLE -> R.string.toy_k_var
    ExprKind.POLY_PROP -> R.string.toy_k_prop
    ExprKind.RANDOM -> R.string.toy_k_random
    ExprKind.MATH -> R.string.toy_k_math
    ExprKind.COMPARE -> R.string.toy_k_compare
    ExprKind.LOGIC -> R.string.toy_k_logic
    ExprKind.NOT -> R.string.toy_k_not
    ExprKind.TOUCHING -> R.string.toy_k_touch
    ExprKind.ANIM_DONE -> R.string.toy_k_animdone
    ExprKind.SENSOR -> R.string.toy_k_sensor
    ExprKind.SYSTEM_READ -> R.string.toy_k_system
    ExprKind.WEB_JSON -> R.string.toy_k_web
}

/** Show the useful part of a data read first; the editor has the full URL and fallback. */
internal fun expressionSummary(e: Expr): String = when {
    e is Call && e.fn == "system_read" -> {
        val key = (e.args[0] as StrLit).v
        phoneReadings[key]?.title ?: key.removePrefix("android.").removePrefix("java.time.")
    }
    e is Call && e.fn == "web_json" -> {
        val host = (e.args[0] as StrLit).v.substringAfter("://").substringBefore('/').substringBefore('?')
        "${(e.args[1] as StrLit).v} · $host"
    }
    else -> ExprKinds.pretty(e)
}

/** The second line of a node row: what it does, in words and spaced maths, never minified code. */
fun detailOf(n: TNode): String = when (n) {
    is TIf -> expressionSummary(n.branches.first().cond)
    is TWhile -> "${ToySerializer.num(n.every)} s · " + expressionSummary(n.cond) + if (n.mode == LoopMode.ASYNC) " · async" else ""
    is TFor -> (n.tag?.takeIf { it.isNotEmpty() } ?: "*") + " → " + n.v
    is TSet -> when (val v = n.value) {
        is Call -> if (v.fn == "poly") {
            val pts = v.args.count { it is Point }
            val tag = (v.kwargs.firstOrNull { it.first == "tag" }?.second as? StrLit)?.v
            ExprKinds.pretty(n.target) + " · $pts pt" + (if (pts == 1) "" else "s") + (tag?.let { " · $it" } ?: "")
        } else ExprKinds.pretty(n.target) + " = " + expressionSummary(v)
        else -> ExprKinds.pretty(n.target) + " = " + ExprKinds.pretty(v)
    }
    is TDo -> when (val c = n.call) {
        is MethodCall -> when (c.name) {
            "move" -> ExprKinds.pretty(c.obj) + " by (" + c.args.joinToString(", ") { ExprKinds.pretty(it) } + ")"
            "set_pos" -> ExprKinds.pretty(c.obj) + " to (" + c.args.joinToString(", ") { ExprKinds.pretty(it) } + ")"
            else -> ExprKinds.pretty(c.obj)
        }
        is Call -> when (c.fn) {
            "stop" -> ""
            "show_number", "show_text" -> expressionSummary(c.args[0])
            "system_read", "web_json" -> expressionSummary(c)
            "wait" -> (c.args.firstOrNull()?.let { ExprKinds.pretty(it) } ?: "") + " s"
            "game_mode" -> if ((c.args.firstOrNull() as? BoolLit)?.v == false) "off" else "on"
            else -> c.args.joinToString(", ") { ExprKinds.pretty(it) }
        }
        else -> ExprKinds.pretty(c)
    }
}

fun sensorRes(fn: String): Int = when (fn) {
    "shaken" -> R.string.toy_s_shaken
    "tilt_x" -> R.string.toy_s_tilt_x
    "tilt_y" -> R.string.toy_s_tilt_y
    "tilt_z" -> R.string.toy_s_tilt_z
    "heading" -> R.string.toy_s_heading
    "light" -> R.string.toy_s_light
    "battery" -> R.string.toy_s_battery
    "charging" -> R.string.toy_s_charging
    "now_hour" -> R.string.toy_s_hour
    "now_minute" -> R.string.toy_s_minute
    "now_second" -> R.string.toy_s_second
    else -> R.string.toy_s_elapsed
}
