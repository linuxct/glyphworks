package space.linuxct.glyphworks.ui

import kotlinx.serialization.json.JsonPrimitive
import space.linuxct.glyphworks.core.design.DesignCodec
import space.linuxct.glyphworks.core.design.nowIsoUtc
import space.linuxct.glyphworks.designs.DesignStore
import space.linuxct.glyphworks.toyengine.ToyDocument
import space.linuxct.glyphworks.toyengine.ToyStore
import java.io.InputStream

/** Dispatch by declared format, never by falling back after validation of a known format fails. */
internal fun importLibraryDocument(
    stream: InputStream,
    panelSize: Int,
    designs: DesignStore,
    toys: ToyStore,
    saveFailed: String,
): ImportOutcome = DesignCodec.readDocument(stream, ImportOutcome::Failed) { root ->
    val toy = when {
        root["format"] == JsonPrimitive(ToyDocument.FORMAT) -> ToyDocument.decode(root)
        ToyDocument.isRawPayload(root) -> ToyDocument.decodeRaw(root)
        else -> null
    }
    when (toy) {
        is ToyDocument.Result.Invalid -> ImportOutcome.Failed(toy.reason)
        is ToyDocument.Result.Ok -> if (toys.save(ToyStore.newId(), toy.name, toy.toy)) {
            ImportOutcome.Ok(toy.name)
        } else ImportOutcome.Failed(saveFailed)
        null -> when (val r = DesignCodec.decodeObject(root, panelSize)) {
            is DesignCodec.Result.Invalid -> ImportOutcome.Failed(r.reason)
            is DesignCodec.Result.Ok -> {
                val design = importedDesign(r.design, designs.allocateId(), nowIsoUtc())
                if (designs.save(design)) ImportOutcome.Ok(design.name) else ImportOutcome.Failed(saveFailed)
            }
        }
    }
}
