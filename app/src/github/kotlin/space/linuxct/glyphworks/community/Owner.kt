package space.linuxct.glyphworks.community

import android.content.Context
import java.security.SecureRandom

/**
 * Who owns what you shared. The anonymous account is only a login handle; the owner is what a toy
 * belongs to, and the [secret] (the recovery code) is what lets a new account become that owner again.
 * [ownerId] is null until the server has confirmed the registration.
 */
data class OwnerRecord(val secret: String, val ownerId: String?)

interface OwnerStore {
    fun load(): OwnerRecord?
    fun save(record: OwnerRecord)
    fun clear()
}

/** On this phone only, and not backed up: a copy of it elsewhere is what lets someone else take over. */
class PrefsOwnerStore(context: Context) : OwnerStore {
    private val sp = context.applicationContext.getSharedPreferences("community_owner", Context.MODE_PRIVATE)

    override fun load(): OwnerRecord? {
        val secret = sp.getString("secret", null) ?: return null
        return OwnerRecord(secret, sp.getString("owner", null))
    }

    @Suppress("ApplySharedPref")
    override fun save(record: OwnerRecord) {
        sp.edit().putString("secret", record.secret).apply { if (record.ownerId != null) putString("owner", record.ownerId) else remove("owner") }.commit()
    }

    @Suppress("ApplySharedPref")
    override fun clear() { sp.edit().clear().commit() }
}

/**
 * Before owners existed, the owner of everything you shared was your account. This is that, so a
 * client built without an owner store (and a project that has not run the owner migration) behaves as it did.
 */
class AccountOwner(private val auth: CommunityAuth) : OwnerStore {
    override fun load(): OwnerRecord? = auth.session()?.userId?.let { OwnerRecord("", it.lowercase()) }
    override fun save(record: OwnerRecord) = Unit
    override fun clear() = Unit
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
