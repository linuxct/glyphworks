package space.linuxct.glyphworks.toyengine.ui

import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.toyengine.editor.*
import space.linuxct.glyphworks.ui.design.DemoTarget

internal enum class ToyLesson(
    val caption: Int,
    val target: DemoTarget? = null,
    val index: Int? = null,
    val tapLabel: Int? = null,
) {
    START(R.string.toy_demo_start, DemoTarget.TOY_HOOK, Hook.START.ordinal, R.string.toy_add_action),
    SHAPE(R.string.toy_demo_shape, DemoTarget.TOY_ACTION, Action.CREATE_POLY.ordinal, R.string.toy_act_create),
    DRAW(R.string.toy_demo_draw, DemoTarget.TOY_POINT, tapLabel = R.string.toy_add_point),
    BUTTON(R.string.toy_demo_button, DemoTarget.TOY_HOOK, Hook.PRESS.ordinal, R.string.toy_add_action),
    MOVE(R.string.toy_demo_move, DemoTarget.TOY_ACTION, Action.MOVE_POLY.ordinal, R.string.toy_act_move),
    DIRECTION(R.string.toy_demo_direction, DemoTarget.TOY_MOVE),
    OPEN(R.string.toy_demo_open, DemoTarget.LIVE_PREVIEW, 0, R.string.toy_preview_expand),
    FLY(R.string.toy_demo_fly),
}

// The first point is the editor's default. Trace both wings and return to the nose.
internal val shipOutline = listOf(Pt(6, 6), Pt(3, 11), Pt(6, 9), Pt(9, 11), Pt(6, 6))

/** Rebuild the small scratch document on Back or recreation. No store or autosave callback. */
internal fun lessonEditor(lesson: ToyLesson, points: Int = shipOutline.size): EditorHolder {
    val holder = EditorHolder(ToyEditorState(Toy()))
    val state = holder.state
    val start = Slot.Root(Hook.START)
    val press = Slot.Root(Hook.PRESS)
    if (lesson >= ToyLesson.DRAW) {
        val polygon = state.starter(Action.CREATE_POLY).first as TSet
        val corners = shipOutline.take(points).map { Point(IntLit(it.x.toLong()), IntLit(it.y.toLong())) }
        holder.add(start, TSet(polygon.id, polygon.target, Call("poly", corners)))
    }
    if (lesson >= ToyLesson.DIRECTION) {
        val move = state.starter(Action.MOVE_POLY).first as TDo
        val call = move.call as MethodCall
        holder.add(press, TDo(move.id, call.copy(args = listOf(IntLit(0), IntLit(-1)))))
    }
    holder.selection = when (lesson) {
        ToyLesson.SHAPE -> Selection.AddAt(start)
        ToyLesson.MOVE -> Selection.AddAt(press)
        ToyLesson.DRAW, ToyLesson.DIRECTION -> holder.selection
        else -> Selection.None
    }
    return holder
}
