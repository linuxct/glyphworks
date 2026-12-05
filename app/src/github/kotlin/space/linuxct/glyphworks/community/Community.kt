package space.linuxct.glyphworks.community

import android.content.Context

/** The one gallery client, built on first use from the build's Supabase settings. */
object Community {
    @Volatile private var auth: CommunityAuth? = null
    @Volatile private var client: ToyGalleryClient? = null
    val config: CommunityConfig by lazy { CommunityConfig.fromBuildConfig() }

    fun auth(context: Context): CommunityAuth = auth ?: synchronized(this) {
        auth ?: CommunityAuth(config, UrlConnectionTransport(), PrefsSessionStore(context)).also { auth = it }
    }

    fun client(context: Context): ToyGalleryClient = client ?: synchronized(this) {
        client ?: ToyGalleryClient(config, UrlConnectionTransport(), auth(context)).also { client = it }
    }
}
