package space.linuxct.glyphworks.community

import android.content.Context
import java.security.SecureRandom

/**
 * Who owns what you shared. The anonymous account is only a login handle; the owner is what a toy
 * belongs to, and the [secret] (the recovery code) is what lets a new account become that owner again.
 * A null [ownerId] is a pending registration unless [requiresRestore] is set: in that case the
 * login lost its link and the code may only be sent by an explicit restore.
 */
data class OwnerRecord(val secret: String, val ownerId: String?, val requiresRestore: Boolean = false)

interface OwnerStore {
    /** Display/copy only. Its project is unknown; never register it or claim it automatically. */
    val legacyRecoveryCode: String? get() = null
    fun load(): OwnerRecord?
    fun save(record: OwnerRecord)
}

/** On this phone only, and not backed up: a copy of it elsewhere is what lets someone else take over. */
class PrefsOwnerStore(context: Context, config: CommunityConfig) : OwnerStore {
    private val sp = config.preferences(context, "owner")
    private val sessions = PrefsSessionStore(context, config)
    private val legacy = context.applicationContext.getSharedPreferences("community_owner", Context.MODE_PRIVATE)

    override val legacyRecoveryCode: String?
        get() = legacy.getString("secret", null)?.let(RecoveryCode::normalize)

    override fun load(): OwnerRecord? {
        val secret = sp.getString("secret", null) ?: return null
        val account = sessions.userId
        if (account == null || account != sp.getString("account", null)) return OwnerRecord(secret, null, requiresRestore = true)
        return OwnerRecord(secret, sp.getString("owner", null))
    }

    @Suppress("ApplySharedPref")
    override fun save(record: OwnerRecord) {
        sp.edit().putString("secret", record.secret).putString("owner", record.ownerId)
            .putString("account", if (record.requiresRestore) null else sessions.userId).commit()
    }
}

/**
 * Before owners existed, the owner of everything you shared was your account. This is that, so a
 * client built without an owner store (and a project that has not run the owner migration) behaves as it did.
 */
class AccountOwner(private val auth: CommunityAuth) : OwnerStore {
    override fun load(): OwnerRecord? = auth.session()?.userId?.let { OwnerRecord("", it.lowercase()) }
    override fun save(record: OwnerRecord) = Unit
}

/**
 * The recovery code: 24 characters from an alphabet with nothing easy to misread (no 0/O, 1/I), shown in
 * groups of four. 120 bits from a [SecureRandom], so it cannot be guessed, only copied.
 */
object RecoveryCode {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"      // 32 symbols: 5 bits each
    const val LENGTH = 24

    fun generate(random: SecureRandom = SecureRandom()): String =
        (1..LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

    /** What gets stored and sent: capitals, no dashes or spaces. Null if it cannot be a code. */
    fun normalize(input: String): String? {
        val s = input.uppercase().filter { it.isLetterOrDigit() }
        return s.takeIf { it.length == LENGTH && it.all { c -> c in ALPHABET } }
    }

    /** `ABCD-EFGH-...` for showing a person. */
    fun display(code: String): String = code.chunked(4).joinToString("-")
}
