package space.linuxct.glyphworks.ai

import android.content.Context
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.designs.DesignStore
import space.linuxct.glyphworks.toyengine.ToyStore

internal fun liveChatIds(designs: DesignStore, toys: ToyStore) =
    designs.storedIds() + toys.storedIds().map(FeedIds::toy)

object DesignChatCleanup {

    fun install(context: Context, designs: DesignStore, toys: ToyStore) {
        val app = context.applicationContext
        // Direct Boot: install runs from Core.init, so the store is only built once a
        // deletion arrives. A device-protected context has no chats to clean up.
        val chats = lazy {
            if (app.isDeviceProtectedStorage) null else ChatStore(app) { liveChatIds(designs, toys) }
        }
        toys.addDeletionListener { id -> chats.value?.delete(FeedIds.toy(id)) }
        designs.addDeletionListener { id -> chats.value?.delete(id) }
    }
}
