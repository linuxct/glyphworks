package space.linuxct.glyphworks.toyengine

import android.content.Context
import java.io.File

/** Where the app keeps toys: device-protected like designs, so they are backed up the same way. */
fun ToyStore.Companion.forApp(context: Context): ToyStore =
    ToyStore(File(context.createDeviceProtectedStorageContext().filesDir, "toys"))
