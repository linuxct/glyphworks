package space.linuxct.glyphworks.community

import space.linuxct.glyphworks.toyengine.Toy

/**
 * Something the person asked to share: an interactive toy as it is, or an animation (a design turned
 * into a toy file). [note] says what had to be left out to make it fit.
 */
internal data class ShareRequest(
    val title: String,
    val toy: Toy,
    val sourceId: String,
    val note: String? = null,
    val kind: CommunityKind = CommunityKind.TOY,
)
