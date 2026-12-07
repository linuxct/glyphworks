package space.linuxct.glyphworks.community

import android.content.Context

/** The one gallery client, built on first use from the configured gallery URL. */
object Community {
    @Volatile private var auth: CommunityAuth? = null
    @Volatile private var client: ToyGalleryClient? = null
    @Volatile private var owners: OwnerStore? = null
    val config: CommunityConfig by lazy { CommunityConfig.fromBuildConfig() }

    fun auth(context: Context): CommunityAuth = auth ?: synchronized(this) {
        auth ?: CommunityAuth(config, UrlConnectionTransport(), PrefsSessionStore(context, config)).also { auth = it }
    }

    fun owners(context: Context): OwnerStore = owners ?: synchronized(this) {
        owners ?: PrefsOwnerStore(context, config).also { owners = it }
    }

    fun client(context: Context): ToyGalleryClient = client ?: synchronized(this) {
        client ?: ToyGalleryClient(
            config, UrlConnectionTransport(), auth(context), owners(context),
        ).also { client = it }
    }
}
