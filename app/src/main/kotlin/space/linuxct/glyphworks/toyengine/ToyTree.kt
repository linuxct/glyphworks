package space.linuxct.glyphworks.toyengine

/** Injectable monotonic clock. Android supplies `SystemClock.elapsedRealtime()`; tests drive their own. */
fun interface ToyClock { fun nowMs(): Long }

/**
 * The editing view of a program: the same statements as the AST, but each node carries a stable id
 * for the UI. The conversion is lossless in both directions, so editing a tree and serializing it
 * can never drift from what the runtime runs.
 */
sealed class TNode { abstract val id: Int }
class TSet(override val id: Int, val target: Expr, val value: Expr) : TNode()
class TDo(override val id: Int, val call: Expr) : TNode()
class TBranch(val cond: Expr, val body: List<TNode>)
class TIf(override val id: Int, val branches: List<TBranch>, val orelse: List<TNode>?) : TNode()
class TFor(override val id: Int, val v: String, val tag: String?, val body: List<TNode>) : TNode()
class TWhile(override val id: Int, val cond: Expr, val every: Double, val mode: LoopMode, val body: List<TNode>) : TNode()

class ToyTree(val start: List<TNode>, val press: List<TNode>, val tick: List<TNode>) {
    fun toProgram() = ToyProgram(start.map(::stmt), press.map(::stmt), tick.map(::stmt))

    private fun stmt(n: TNode): Stmt = when (n) {
        is TSet -> Assign(n.target, n.value)
        is TDo -> ExprStmt(n.call)
        is TIf -> If(n.branches.map { it.cond to it.body.map(::stmt) }, n.orelse?.map(::stmt))
        is TFor -> ForEach(n.v, n.tag, n.body.map(::stmt))
        is TWhile -> While(n.cond, n.every, n.mode, n.body.map(::stmt))
    }

    companion object {
        fun from(p: ToyProgram): ToyTree {
            var next = 1
            fun node(s: Stmt): TNode {
                val id = next++
                return when (s) {
                    is Assign -> TSet(id, s.target, s.value)
                    is ExprStmt -> TDo(id, s.e)
                    is If -> TIf(id, s.branches.map { TBranch(it.first, it.second.map(::node)) }, s.orelse?.map(::node))
                    is ForEach -> TFor(id, s.v, s.tag, s.body.map(::node))
                    is While -> TWhile(id, s.cond, s.every, s.mode, s.body.map(::node))
                }
            }
            return ToyTree(p.onStart.map(::node), p.onPress.map(::node), p.onTick.map(::node))
        }
    }
}
