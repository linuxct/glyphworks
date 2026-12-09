package space.linuxct.glyphworks.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.design.DesignCodec
import space.linuxct.glyphworks.core.design.DesignFrame
import space.linuxct.glyphworks.core.design.DesignVariant
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyDocument
import space.linuxct.glyphworks.toyengine.ToyFrame
import space.linuxct.glyphworks.toyengine.ToyStore

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LibraryShareTest {
    @Test fun sameNamedToyAndDesignShareSeparateReadableExportSnapshots() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val id = "0123456789abcdef0123456789abcdef"
        val name = "../../Night Light"
        val toy = ToyStore.Entry(id, name, Toy(author = "Maker", framedata = mapOf("star" to ToyFrame(listOf(42))),
            code = "def on_start():\n show_frame(\"star\")"))
        val design = Design(id = id, name = name, modifiedAt = "2026-07-30T12:00:00Z",
            variants = mapOf("bellsprout" to DesignVariant(listOf(DesignFrame(cells = "2".repeat(169))))))
        val resolver = activity.contentResolver
        val uris = mutableListOf<Uri>()
        try {
            for (item in listOf(LibraryItem.Interactive(toy), LibraryItem.Animation(design))) {
                val uri = requireNotNull(writeShareCopy(activity, item))
                uris.add(uri)
                assertEquals("content", uri.scheme)
                assertEquals("${activity.packageName}.fileprovider", uri.authority)
                assertTrue(startShare(activity, uri, item.name, "Share"))
                val chooser = shadowOf(activity).nextStartedActivity
                assertEquals(Intent.ACTION_CHOOSER, chooser.action)
                val send = requireNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
                assertEquals(Intent.ACTION_SEND, send.action)
                assertEquals("application/json", send.type)
                assertEquals(name, send.getStringExtra(Intent.EXTRA_TITLE))
                assertEquals(uri, send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
                for (intent in listOf(chooser, send)) {
                    assertEquals(1, intent.clipData!!.itemCount)
                    assertEquals(uri, intent.clipData!!.getItemAt(0).uri)
                    assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                    assertEquals(0, intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                requireNotNull(resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)).use {
                    assertTrue(it.moveToFirst())
                    assertEquals("Night-Light.json", it.getString(0))
                }
            }
            // Read only after both shares: the second must not replace the first receiver's file.
            assertNotEquals(uris[0], uris[1])
            val expected = listOf(ToyDocument.encode(toy), DesignCodec.encode(design))
            for ((uri, json) in uris.zip(expected)) {
                val bytes = requireNotNull(resolver.openInputStream(uri)).use { it.readBytes() }
                assertArrayEquals(json.toByteArray(Charsets.UTF_8), bytes)
            }
        } finally {
            uris.forEach { resolver.delete(it, null, null) }
            controller.pause().stop().destroy()
        }
    }
}
