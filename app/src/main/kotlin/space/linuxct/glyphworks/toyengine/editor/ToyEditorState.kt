package space.linuxct.glyphworks.toyengine.editor

import space.linuxct.glyphworks.toyengine.*

enum class Hook(val fn: String) { START("on_start"), PRESS("on_press"), TICK("on_tick") }

/** A place a node can be added: the end of a hook, or the inside of a branch or loop. */
sealed interface Slot {
    data class Root(val hook: Hook) : Slot
    data class Body(val nodeId: Int) : Slot
    data class Branch(val nodeId: Int, val index: Int) : Slot
    data class Else(val nodeId: Int) : Slot
}

enum class Action { IF, WHILE, WAIT, SET_VAR, CREATE_POLY, MOVE_POLY, FOR_EACH, SHOW_FRAME, PLAY_ANIM, GAME_MODE, STOP }

sealed interface EditResult {
    data object Applied : EditResult
    /** The 5 KB cap stopped it. */
    data class Blocked(val message: String) : EditResult
    /** The edit itself makes no sense (a frame that is still in use, an unknown node). */
    data class Rejected(val reason: String) : EditResult
}

/**
 * Everything the editor does to a toy, with no UI in it. [commit] re-serializes the tree,
 * measures the real bytes and lets [ToyBudget] decide. A refused edit leaves the toy and
 * its history exactly as they were.
 */
class ToyEditorState(
    initial: Toy,
    private val nowSec: () -> Long = { System.currentTimeMillis() / 1000 },
) {
    var toy: Toy = initial
        private set
    var tree: ToyTree = ToyTree.from(runCatching { ToyCode.parse(initial.code) }.getOrDefault(ToyProgram()))
        private set
    var reading: ToyBudget.Reading = ToyBudget.measure(initial)
        private set

    private var nextId = 1 + maxId(tree)
    private data class Snapshot(val toy: Toy, val tree: ToyTree, val reading: ToyBudget.Reading)

    private var lastKey: String? = null
    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()

    internal val undoTarget: Toy? get() = undoStack.lastOrNull()?.toy
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val code: String get() = toy.code

    private fun maxId(t: ToyTree): Int {
        var m = 0
        fun walk(l: List<TNode>) { for (n in l) { m = maxOf(m, n.id); walk(children(n)) } }
        walk(t.start); walk(t.press); walk(t.tick)
        return m
    }

    fun newId(): Int = nextId++

    // ---- reading ----------------------------------------------------------------------------

    fun context(): EditorContext {
        val vars = LinkedHashSet<String>(); val polys = LinkedHashSet<String>(); val tags = LinkedHashSet<String>()
        fun expr(e: Expr) {
            when (e) {
                is Call -> { if (e.fn == "poly") e.kwargs.firstOrNull { it.first == "tag" }?.second.let { t -> if (t is StrLit && t.v.isNotEmpty()) tags.add(t.v) }; e.args.forEach { expr(it) }; e.kwargs.forEach { expr(it.second) } }
                is MethodCall -> { expr(e.obj); e.args.forEach { expr(it) } }
                is Bin -> { expr(e.l); expr(e.r) }
                is Unary -> expr(e.e)
                is Attr -> expr(e.obj)
                is Point -> { expr(e.x); expr(e.y) }
                else -> {}
            }
        }
        fun walk(l: List<TNode>) {
            for (n in l) {
                when (n) {
                    is TSet -> { (n.target as? Name)?.let { vars.add(it.id); if (isPolyCall(n.value)) polys.add(it.id) }; expr(n.value) }
                    is TDo -> expr(n.call)
                    is TIf -> n.branches.forEach { expr(it.cond) }
                    is TFor -> { polys.add(n.v); n.tag?.let { if (it.isNotEmpty()) tags.add(it) } }
                    is TWhile -> expr(n.cond)
                }
                walk(children(n))
            }
        }
        walk(tree.start); walk(tree.press); walk(tree.tick)
        // a poly variable is also a variable, but keep plain-number variables first for chips
        val plain = vars.filter { it !in polys }
        return EditorContext(plain + polys, polys.toList(), tags.toList(), toy.framedata.keys.toList(), toy.animation.keys.toList())
    }

    private fun isPolyCall(e: Expr) = e is Call && e.fn == "poly"

    fun find(id: Int): TNode? {
        fun look(l: List<TNode>): TNode? { for (n in l) { if (n.id == id) return n; look(children(n))?.let { return it } }; return null }
        return look(tree.start) ?: look(tree.press) ?: look(tree.tick)
    }

    fun nodeCount(): Int {
        fun count(l: List<TNode>): Int = l.sumOf { 1 + count(children(it)) }
        return count(tree.start) + count(tree.press) + count(tree.tick)
    }

    // ---- editing the logic tree ---------------------------------------------------------------

    /** A starter node for [action], built from what already exists, or null with the reason it cannot be made. */
    fun starter(action: Action): Pair<TNode?, String?> {
        val c = context()
        val id = nextId
        return when (action) {
            Action.IF -> TIf(id, listOf(TBranch(BoolLit(true), emptyList())), null) to null
            Action.WHILE -> TWhile(id, BoolLit(true), 0.5, LoopMode.HOLD, emptyList()) to null
            Action.SET_VAR -> TSet(id, Name(freshName("x", c.vars.toSet())), IntLit(0)) to null
            Action.CREATE_POLY -> TSet(id, Name(freshName("p", c.vars.toSet())), Call("poly", listOf(Point(IntLit(6), IntLit(6))))) to null
            Action.MOVE_POLY ->
                if (c.polyVars.isEmpty()) null to "Create a polygon first."
                else TDo(id, MethodCall(Name(c.polyVars.first()), "move", listOf(IntLit(1), IntLit(0)))) to null
            Action.FOR_EACH -> TFor(id, freshName("o", c.vars.toSet()), c.tags.firstOrNull(), emptyList()) to null
            Action.SHOW_FRAME ->
                if (c.frames.isEmpty()) null to "Add a frame first."
                else TDo(id, Call("show_frame", listOf(StrLit(c.frames.first())))) to null
            Action.PLAY_ANIM ->
                if (c.animations.isEmpty()) null to "Add an animation first."
                else TDo(id, Call("play_anim", listOf(StrLit(c.animations.first())))) to null
            Action.WAIT -> TDo(id, Call("wait", listOf(FloatLit(1.0)))) to null
            Action.GAME_MODE -> TDo(id, Call("game_mode", listOf(BoolLit(true)))) to null
            Action.STOP -> TDo(id, Call("stop", emptyList())) to null
        }
    }

    private fun freshName(base: String, taken: Set<String>): String {
        if (base !in taken) return base
        var i = 2
        while ("$base$i" in taken) i++
        return "$base$i"
    }

    fun insert(slot: Slot, node: TNode, index: Int = -1): EditResult {
        if (node.id >= nextId) nextId = node.id + 1
        val t = modifySlot(tree, slot) { l -> l.toMutableList().also { it.add(if (index < 0) l.size else index.coerceIn(0, l.size), node) } }
            ?: return EditResult.Rejected("That spot no longer exists.")
        return commit(tree = t)
    }

    /** Replaces the node with the same id; its children come along unless [node] brings its own. */
    fun replace(node: TNode, coalesce: Boolean = false): EditResult {
        val t = modifyContainerOf(tree, node.id) { l, i -> l.toMutableList().also { it[i] = node } }
            ?: return EditResult.Rejected("That step no longer exists.")
        // Typing into one field is many replaces of one node; they share a single undo step.
        return commit(tree = t, key = "node:${node.id}", coalesce = coalesce)
    }

    fun delete(id: Int): EditResult {
        val t = modifyContainerOf(tree, id) { l, i -> l.toMutableList().also { it.removeAt(i) } }
            ?: return EditResult.Rejected("That step no longer exists.")
        return commit(tree = t)
    }

    fun duplicate(id: Int): EditResult {
        val n = find(id) ?: return EditResult.Rejected("That step no longer exists.")
        val copy = reId(n)
        val t = modifyContainerOf(tree, id) { l, i -> l.toMutableList().also { it.add(i + 1, copy) } }!!
        return commit(tree = t)
    }

    fun move(id: Int, delta: Int): EditResult {
        var moved = false
        val t = modifyContainerOf(tree, id) { l, i ->
            val j = i + delta
            if (j !in l.indices || i == j) l else {
                moved = true
                l.toMutableList().also { m -> val n = m.removeAt(i); m.add(j, n) }
            }
        } ?: return EditResult.Rejected("That step no longer exists.")
        return if (moved) commit(tree = t) else EditResult.Applied
    }

    fun canMove(id: Int, delta: Int): Boolean {
        var ok = false
        modifyContainerOf(tree, id) { l, i -> ok = (i + delta) in l.indices; l }
        return ok
    }

    private fun reId(n: TNode): TNode = when (n) {
        is TSet -> TSet(newId(), n.target, n.value)
        is TDo -> TDo(newId(), n.call)
        is TIf -> { val id = newId(); TIf(id, n.branches.map { TBranch(it.cond, it.body.map(::reId)) }, n.orelse?.map(::reId)) }
        is TFor -> { val id = newId(); TFor(id, n.v, n.tag, n.body.map(::reId)) }
        is TWhile -> { val id = newId(); TWhile(id, n.cond, n.every, n.mode, n.body.map(::reId)) }
    }

    // ---- editing frames and animations ------------------------------------------------------------

    fun setFrame(name: String, frame: ToyFrame, coalesce: Boolean = false): EditResult {
        if (!ToyJson.isValidName(name)) return EditResult.Rejected("Names use letters, digits, _ and -, up to ${ToyJson.MAX_NAME} characters.")
        if (name !in toy.framedata && toy.framedata.size >= ToyJson.MAX_FRAMES) return EditResult.Rejected("A toy can hold ${ToyJson.MAX_FRAMES} frames.")
        return commit(toy = toy.copy(framedata = toy.framedata + (name to frame)), key = "frame:$name", coalesce = coalesce)
    }

    /** Adds or replaces several frames as one undo step; all of them go in or none do. */
    fun setFrames(frames: Map<String, ToyFrame>): EditResult {
        if (frames.keys.any { !ToyJson.isValidName(it) }) return EditResult.Rejected("Names use letters, digits, _ and -, up to ${ToyJson.MAX_NAME} characters.")
        val merged = toy.framedata + frames
        if (merged.size > ToyJson.MAX_FRAMES) return EditResult.Rejected("A toy can hold ${ToyJson.MAX_FRAMES} frames.")
        return commit(toy = toy.copy(framedata = merged))
    }

    fun deleteFrame(name: String): EditResult {
        usageOfFrame(name)?.let { return EditResult.Rejected("'$name' is still used by $it.") }
        return commit(toy = toy.copy(framedata = toy.framedata - name))
    }

    fun setAnimation(name: String, anim: ToyAnimation, coalesce: Boolean = false): EditResult {
        if (!ToyJson.isValidName(name)) return EditResult.Rejected("Names use letters, digits, _ and -, up to ${ToyJson.MAX_NAME} characters.")
        if (name !in toy.animation && toy.animation.size >= ToyJson.MAX_ANIMATIONS) return EditResult.Rejected("A toy can hold ${ToyJson.MAX_ANIMATIONS} animations.")
        if (anim.frames.any { it !in toy.framedata }) return EditResult.Rejected("An animation can only use frames that exist.")
        if (!(anim.dif > 0 && anim.dif <= 3600)) return EditResult.Rejected("The step delay must be above 0 seconds.")
        return commit(toy = toy.copy(animation = toy.animation + (name to anim)), key = "anim:$name", coalesce = coalesce)
    }

    fun deleteAnimation(name: String): EditResult {
        usageOfAnimation(name)?.let { return EditResult.Rejected("'$name' is still used by $it.") }
        return commit(toy = toy.copy(animation = toy.animation - name))
    }

    private fun usageOfFrame(name: String): String? {
        toy.animation.entries.firstOrNull { name in it.value.frames }?.let { return "animation '${it.key}'" }
        return callUsing("show_frame", name)?.let { "a Show Frame step" }
    }

    private fun usageOfAnimation(name: String): String? = callUsing("play_anim", name)?.let { "a Play Anim step" }

    private fun callUsing(fn: String, name: String): TNode? {
        var found: TNode? = null
        fun walk(l: List<TNode>) { for (n in l) { if (n is TDo && n.call is Call && n.call.fn == fn && (n.call.args.firstOrNull() as? StrLit)?.v == name) found = n; walk(children(n)) } }
        walk(tree.start); walk(tree.press); walk(tree.tick)
        return found
    }

    /**
     * Puts the result of a frame-editor session in: [frames] are added or replaced, [removed] are
     * dropped if nothing still needs them, and animation [name] becomes [anim]. One undo step, and
     * the 5 KB rule applies to the whole change, so it all goes in or none of it does.
     */
    fun setArtwork(name: String, frames: Map<String, ToyFrame>, anim: ToyAnimation, removed: Set<String> = emptySet()): EditResult {
        if (!ToyJson.isValidName(name)) return EditResult.Rejected("Names use letters, digits, _ and -, up to ${ToyJson.MAX_NAME} characters.")
        if (frames.keys.any { !ToyJson.isValidName(it) }) return EditResult.Rejected("A frame name is not allowed.")
        if (name !in toy.animation && toy.animation.size >= ToyJson.MAX_ANIMATIONS) return EditResult.Rejected("A toy can hold ${ToyJson.MAX_ANIMATIONS} animations.")
        val kept = toy.framedata + frames
        val usedElsewhere = removed.filter { f -> toy.animation.any { (n, a) -> n != name && f in a.frames } || callUsing("show_frame", f) != null }
        val framedata = kept.filterKeys { it !in removed || it in usedElsewhere }
        if (framedata.size > ToyJson.MAX_FRAMES) return EditResult.Rejected("A toy can hold ${ToyJson.MAX_FRAMES} frames.")
        val animations = toy.animation + (name to anim)
        return commit(toy = toy.copy(framedata = framedata, animation = animations))
    }

    /**
     * Replaces the toy's logic with [source], the code a person typed. It must parse, and like every
     * edit it goes through the 5 KB rule, as one undo step. Nothing changes if it does not.
     */
    fun setCode(source: String): EditResult = replaceContent(source, toy.framedata, toy.animation)

    /** Replace logic and artwork in one history entry, keeping the open toy's metadata. */
    fun replaceContent(
        source: String,
        frames: Map<String, ToyFrame>,
        animations: Map<String, ToyAnimation>,
    ): EditResult {
        val program = try { ToyCode.parse(source) } catch (e: ToyParseException) {
            return EditResult.Rejected(e.message ?: "That code could not be read.")
        }
        val candidate = toy.copy(code = ToyCode.serialize(program), framedata = frames, animation = animations)
        if (candidate == toy) return EditResult.Applied
        if (frames != toy.framedata || animations != toy.animation) {
            val check = ToyJson.decode(ToyJson.encode(candidate))
            if (check is ToyJson.Result.Invalid) return EditResult.Rejected(check.reason)
        }
        val newTree = ToyTree.from(program)
        val result = commit(tree = newTree, toy = candidate)
        // History can restore a larger or older tree; editing code must keep the allocator above it.
        if (result == EditResult.Applied) nextId = maxOf(nextId, 1 + maxId(newTree))
        return result
    }

    fun setAuthor(author: String): EditResult =
        if (author.length > ToyJson.MAX_AUTHOR) EditResult.Rejected("The author name is too long.") else commit(toy = toy.copy(author = author))

    // ---- history and replacing the whole toy -------------------------------------------------------

    fun undo(): Boolean = restore(from = undoStack, to = redoStack)

    fun redo(): Boolean = restore(from = redoStack, to = undoStack)

    private fun snapshot() = Snapshot(toy, tree, reading)

    private fun restore(from: ArrayDeque<Snapshot>, to: ArrayDeque<Snapshot>): Boolean {
        val previous = from.removeLastOrNull() ?: return false
        to.addLast(snapshot())
        lastKey = null
        toy = previous.toy
        tree = previous.tree
        reading = previous.reading
        return true
    }

    /** Swaps in a different toy (an import, an install). Undo and redo history are cleared. */
    fun load(newToy: Toy) {
        toy = newToy
        tree = ToyTree.from(runCatching { ToyCode.parse(newToy.code) }.getOrDefault(ToyProgram()))
        nextId = 1 + maxId(tree)
        undoStack.clear()
        redoStack.clear()
        lastKey = null
        reading = ToyBudget.measure(newToy)
    }

    // ---- commit ----------------------------------------------------------------------------------------

    private fun commit(
        tree: ToyTree = this.tree,
        toy: Toy = this.toy,
        key: String? = null,
        coalesce: Boolean = false,
    ): EditResult {
        val code = ToyCode.serialize(tree.toProgram())
        if (tree === this.tree && toy == this.toy && code == toy.code) return EditResult.Applied
        val proposed = toy.copy(code = code, modified = nowSec())
        return when (val v = ToyBudget.judge(this.toy, proposed)) {
            is ToyBudget.Verdict.Blocked -> EditResult.Blocked(v.message)
            is ToyBudget.Verdict.Allowed -> {
                if (!coalesce || key != lastKey) {
                    undoStack.addLast(snapshot())
                    if (undoStack.size > HISTORY_LIMIT) undoStack.removeFirst()
                }
                redoStack.clear()
                lastKey = key
                this.toy = proposed; this.tree = tree; reading = v.reading
                EditResult.Applied
            }
        }
    }

    companion object {
        private const val HISTORY_LIMIT = 50

        fun children(n: TNode): List<TNode> = when (n) {
            is TIf -> n.branches.flatMap { it.body } + n.orelse.orEmpty()
            is TFor -> n.body
            is TWhile -> n.body
            else -> emptyList()
        }


        /** Applies [f] to the node list that [slot] names; null when the slot does not exist. */
        internal fun modifySlot(t: ToyTree, slot: Slot, f: (List<TNode>) -> List<TNode>): ToyTree? {
            if (slot is Slot.Root) return when (slot.hook) {
                Hook.START -> ToyTree(f(t.start), t.press, t.tick)
                Hook.PRESS -> ToyTree(t.start, f(t.press), t.tick)
                Hook.TICK -> ToyTree(t.start, t.press, f(t.tick))
            }
            var hit = false
            fun walk(l: List<TNode>): List<TNode> = l.map { n ->
                val id = when (slot) { is Slot.Body -> slot.nodeId; is Slot.Branch -> slot.nodeId; is Slot.Else -> slot.nodeId; is Slot.Root -> -1 }
                when (n) {
                    is TIf -> if (n.id == id && slot is Slot.Branch && slot.index in n.branches.indices) {
                        hit = true
                        TIf(n.id, n.branches.mapIndexed { i, b -> if (i == slot.index) TBranch(b.cond, f(b.body)) else b }, n.orelse)
                    } else if (n.id == id && slot is Slot.Else && n.orelse != null) {
                        hit = true; TIf(n.id, n.branches, f(n.orelse))
                    } else TIf(n.id, n.branches.map { TBranch(it.cond, walk(it.body)) }, n.orelse?.let(::walk))
                    is TFor -> if (n.id == id && slot is Slot.Body) { hit = true; TFor(n.id, n.v, n.tag, f(n.body)) } else TFor(n.id, n.v, n.tag, walk(n.body))
                    is TWhile -> if (n.id == id && slot is Slot.Body) { hit = true; TWhile(n.id, n.cond, n.every, n.mode, f(n.body)) } else TWhile(n.id, n.cond, n.every, n.mode, walk(n.body))
                    else -> n
                }
            }
            val out = ToyTree(walk(t.start), walk(t.press), walk(t.tick))
            return if (hit) out else null
        }

        /** Applies [f] to the list holding node [id] and that node's index; null when [id] is nowhere. */
        internal fun modifyContainerOf(t: ToyTree, id: Int, f: (List<TNode>, Int) -> List<TNode>): ToyTree? {
            var hit = false
            fun walk(l: List<TNode>): List<TNode> {
                val i = l.indexOfFirst { it.id == id }
                if (i >= 0) { hit = true; return f(l, i) }
                return l.map { n ->
                    when (n) {
                        is TIf -> TIf(n.id, n.branches.map { TBranch(it.cond, walk(it.body)) }, n.orelse?.let(::walk))
                        is TFor -> TFor(n.id, n.v, n.tag, walk(n.body))
                        is TWhile -> TWhile(n.id, n.cond, n.every, n.mode, walk(n.body))
                        else -> n
                    }
                }
            }
            val out = ToyTree(walk(t.start), walk(t.press), walk(t.tick))
            return if (hit) out else null
        }
    }
}
