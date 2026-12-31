package space.linuxct.glyphworks.toyengine

/** Injectable monotonic clock. Android supplies `SystemClock.elapsedRealtime()`; tests drive their own. */
fun interface ToyClock { fun nowMs(): Long }

/** Stable IDs for the editor. Only explicit switches belong to a node; inherited state
 * is derived by walking its parents, never written back into the children. */
sealed class TNode {
    abstract val id: Int
    abstract val disabled: Boolean

    internal fun withDisabled(value: Boolean): TNode = if (value == disabled) this else when (this) {
        is TSet -> copy(disabled = value)
        is TDo -> copy(disabled = value)
        is TIf -> copy(disabled = value)
        is TFor -> copy(disabled = value)
        is TWhile -> copy(disabled = value)
    }
}

data class TSet(override val id: Int, val target: Expr, val value: Expr, override val disabled: Boolean = false) : TNode()
data class TDo(override val id: Int, val call: Expr, override val disabled: Boolean = false) : TNode()
data class TBranch(val cond: Expr, val body: List<TNode>, val disabled: Boolean = false)
data class TIf(
    override val id: Int, val branches: List<TBranch>, val orelse: List<TNode>?,
    override val disabled: Boolean = false, val elseDisabled: Boolean = false,
) : TNode()
data class TFor(override val id: Int, val v: String, val tag: String?, val body: List<TNode>, override val disabled: Boolean = false) : TNode()
data class TWhile(
    override val id: Int, val cond: Expr, val every: Double, val mode: LoopMode, val body: List<TNode>,
    override val disabled: Boolean = false,
) : TNode()

data class ToyTree(
    val start: List<TNode>, val press: List<TNode>, val tick: List<TNode>,
    val disabledHooks: Set<String> = emptySet(),
) {
    fun toProgram() = ToyProgram(start.map(::stmt), press.map(::stmt), tick.map(::stmt), disabledHooks)

    private fun stmt(n: TNode): Stmt = when (n) {
        is TSet -> Assign(n.target, n.value, n.disabled)
        is TDo -> ExprStmt(n.call, n.disabled)
        is TIf -> If(
            n.branches.map { it.cond to it.body.map(::stmt) }, n.orelse?.map(::stmt), n.disabled,
            n.branches.indices.filterTo(mutableSetOf()) { n.branches[it].disabled }, n.elseDisabled,
        )
        is TFor -> ForEach(n.v, n.tag, n.body.map(::stmt), n.disabled)
        is TWhile -> While(n.cond, n.every, n.mode, n.body.map(::stmt), n.disabled)
    }

    companion object {
        fun from(p: ToyProgram): ToyTree {
            var next = 1
            fun node(s: Stmt): TNode {
                val id = next++
                return when (s) {
                    is Assign -> TSet(id, s.target, s.value, s.disabled)
                    is ExprStmt -> TDo(id, s.e, s.disabled)
                    is If -> TIf(id, s.branches.mapIndexed { i, b ->
                        TBranch(b.first, b.second.map(::node), i in s.disabledElifs)
                    }, s.orelse?.map(::node), s.disabled, s.elseDisabled)
                    is ForEach -> TFor(id, s.v, s.tag, s.body.map(::node), s.disabled)
                    is While -> TWhile(id, s.cond, s.every, s.mode, s.body.map(::node), s.disabled)
                }
            }
            return ToyTree(p.onStart.map(::node), p.onPress.map(::node), p.onTick.map(::node), p.disabledHooks)
        }
    }
}
