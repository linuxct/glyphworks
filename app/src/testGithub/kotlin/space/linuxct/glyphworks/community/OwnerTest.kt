package space.linuxct.glyphworks.community

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.ToyStore
import java.io.File
import java.security.SecureRandom

class RecoveryCodeTest {
    @Test fun aCodeIsTwentyFourSymbolsFromAnAlphabetWithNothingEasyToMisread() {
        repeat(200) {
            val c = RecoveryCode.generate()
            assertEquals(24, c.length); assertTrue(c.all { it in "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" })
            assertFalse(c.any { it in "01OI" })
        }
    }

    @Test fun codesDoNotRepeat() { assertEquals(1000, (1..1000).map { RecoveryCode.generate() }.toSet().size) }

    @Test fun itIsShownInGroupsOfFourAndReadBackWhateverTheCapitalsOrSeparators() {
        val c = RecoveryCode.generate(); val shown = RecoveryCode.display(c)
        assertEquals(6, shown.split("-").size); assertTrue(shown.split("-").all { it.length == 4 })
        for (typed in listOf(shown, shown.lowercase(), shown.replace("-", " "), "  $shown\n", shown.replace("-", ""))) assertEquals(c, RecoveryCode.normalize(typed))
    }

    @Test fun thingsThatAreNotCodesAreNotAccepted() {
        for (bad in listOf("", "ABCD", "A".repeat(23), "A".repeat(25), "0".repeat(24), "I".repeat(24), "ABCD-EFGH-JKLM-NPQR-STUV-WXY!", "😀".repeat(12), "'; drop table owners;--"))
            assertNull(bad, RecoveryCode.normalize(bad))
    }

    @Test fun theRandomnessIsTheSystemsNotAGuessableSeed() { assertNotEquals(RecoveryCode.generate(SecureRandom()), RecoveryCode.generate(SecureRandom())) }
}

class OwnerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val http = FakeHttp()
    private val sessions = MemorySessionStore()
    private val owners = MemoryOwnerStore()
    private val auth = CommunityAuth(CONFIG, http, sessions) { 1_000L }
    private val client = testGalleryClient(CONFIG, http, auth, owners)
    private val OWNER = "33333333-3333-3333-3333-333333333333"
    private val CODE = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private var asked = 0
    private fun controller(code: String = CODE) = CommunityController(
        client, auth, ToyStore(File(tmp.root, "toys")), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, true,
        CaptchaProvider { asked++; TOKEN }, true, newCode = { code },
    )
    private fun failed(o: Outcome<*>) = (o as Outcome.Failed).kind
    private fun uuidJson(u: String) = "\"$u\""
    private fun shareRules(owner: String = OWNER) {
        http.on("/v1/owner/register", 200, uuidJson(owner))
        http.allowUpload(owner)
        http.on("/v1/toys?", 200, "[]")
    }

    // ---- the client -----------------------------------------------------------------------------

    @Test fun registeringSendsOnlyTheCodeAndReadsTheOwnerBack() {
        signedIn(sessions); http.on("/v1/owner/register", 200, uuidJson(OWNER))
        assertEquals(OWNER, (client.registerOwner(CODE) as Outcome.Ok).value)
        val r = http.requests.single()
        assertEquals("""{"code":"$CODE"}""", r.body); assertEquals("Bearer jwt", r.headers["Authorization"])
    }

    @Test fun shortCodesAndNoSignInNeverReachTheServer() {
        assertEquals(Failure.REJECTED, failed(client.registerOwner("SHORT")))
        assertEquals(Failure.SIGN_IN_REQUIRED, failed(client.registerOwner(CODE)))
        assertTrue(http.requests.isEmpty())
    }

    @Test fun claimingSaysApartAWrongCodeFromTooSoon() {
        signedIn(sessions)
        http.on("/v1/owner/claim", 400, """{"code":"bad_code"}""")
        assertEquals(Failure.BAD_CODE, failed(client.claimOwner(CODE)))
        http.on("/v1/owner/claim", 429, """{"code":"too_soon"}""")
        assertEquals(Failure.TOO_SOON, failed(client.claimOwner(CODE)))
        http.on("/v1/owner/claim", 404, "not found")
        assertEquals("a server without the API route", Failure.NOT_SET_UP, failed(client.claimOwner(CODE)))
    }

    @Test fun anUnreadableOrOddReplyIsAServerProblem() {
        signedIn(sessions)
        for (body in listOf("", "null", "{}", "[]", "\"not-a-uuid\"", "12")) {
            http.on("/v1/owner/register", 200, body)
            assertEquals(body, Failure.SERVER, failed(client.registerOwner(CODE)))
        }
    }

    @Test fun myOwnerIsNullWhenTheAccountIsNotLinked() {
        signedIn(sessions)
        http.on("/v1/owner", 200, "null"); assertNull((client.myOwner() as Outcome.Ok).value)
        http.on("/v1/owner", 200, uuidJson(OWNER.uppercase())); assertEquals(OWNER, (client.myOwner() as Outcome.Ok).value)
        for (body in listOf("{}", "[]", "\"not-an-owner\"", "not json")) {
            http.on("/v1/owner", 200, body)
            assertEquals(body, Failure.SERVER, failed(client.myOwner()))
        }
    }

    @Test fun sharingBelongsToTheOwnerNotTheAccount() {
        signedIn(sessions, USER); owners.record = OwnerRecord(CODE, OWNER); shareRules()
        val up = client.upload("Rain", space.linuxct.glyphworks.toyengine.Toy(), LOCAL_ID) as Outcome.Ok
        assertEquals(OWNER, up.value.userId)
        assertTrue(http.requests.none { it.url.contains(USER) })
    }

    @Test fun onlyTheOwnerCanReplaceAndTheAccountIdIsNotTheOwner() {
        signedIn(sessions, USER); owners.record = OwnerRecord(CODE, OWNER)
        val item = GalleryToy(idOf(1), USER, "Dino", "", "")      // listed under the account id, not the owner
        assertEquals(Failure.NOT_OWNER, failed(client.update(item, "x", SAMPLE_TOY, LOCAL_ID)))
        assertTrue(http.requests.isEmpty())
    }

    @Test fun anUnconfirmedRegistrationChecksTheServerRatherThanAssumingNoSubmissions() {
        signedIn(sessions); assertNull(client.ownerId())
        owners.record = OwnerRecord(CODE, null)
        http.on("/v1/owner", 503, "")
        assertEquals(Failure.SERVER, failed(client.mine()))
        http.on("/v1/owner", 200, uuidJson(OWNER))
        http.on("/v1/toys/mine", 200, "[${rowJson(user = OWNER, status = "pending", sourceId = LOCAL_ID)}]")
        assertEquals(LOCAL_ID, (client.mine() as Outcome.Ok).value.single().sourceId)
    }

    // ---- the controller -------------------------------------------------------------------------

    @Test fun theFirstShareMakesACodeKeepsItAndRegistersIt() {
        signedIn(sessions); shareRules()
        val c = controller(); c.shareToy("Rain", SAMPLE_TOY, LOCAL_ID)
        assertEquals(R.string.community_status_pending, c.message!!.res)
        assertEquals(OwnerRecord(CODE, OWNER), owners.record); assertEquals(CODE, c.recoveryCode); assertEquals(OWNER, c.ownerId)
        val order = http.requests.map { it.url.removePrefix(CONFIG.baseUrl) }
        assertTrue("registered before publishing: $order", order.indexOfFirst { it.contains("/owner/register") } < order.indexOfFirst { it.endsWith("/v1/toys") })
        c.shareToy("Rain 2", SAMPLE_TOY, "different")
        assertEquals("the code is made once", 1, http.requests.count { it.url.contains("/owner/register") })
    }

    @Test fun theCodeIsWrittenDownBeforeAskingSoALostReplyCanBeRetriedWithTheSameOne() {
        signedIn(sessions); http.offline = true
        val c = controller(); c.shareToy("Rain", SAMPLE_TOY, LOCAL_ID)
        assertEquals("the phone has it even though the server never answered", OwnerRecord(CODE, null), owners.record)
        assertNull("but it is not shown as an owner yet", c.ownerId)
        http.offline = false; shareRules(); var again = 0
        val c2 = CommunityController(client, auth, ToyStore(File(tmp.root, "t2")), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, true, CaptchaProvider { null }, true, newCode = { again++; "ZZZZZZZZZZZZZZZZZZZZZZZZ" })
        c2.shareToy("Rain", SAMPLE_TOY, LOCAL_ID)
        assertEquals(0, again); assertEquals(OwnerRecord(CODE, OWNER), owners.record)
        assertTrue(http.requests.any { it.body?.contains(CODE) == true && it.url.contains("/owner/register") })
    }

    @Test fun aServerWithoutOwnerRegistrationBlocksSharingAndSaysSo() {
        signedIn(sessions)
        http.on("/v1/owner/register", 404, "not found")
        val c = controller(); c.shareToy("Rain", SAMPLE_TOY, LOCAL_ID)
        assertEquals(R.string.community_err_not_set_up, c.message!!.res)
        assertTrue(http.requests.none { it.url.endsWith("/v1/toys") })
    }

    @Test fun reportingNeedsAnAccountButNotAnOwner() {
        signedIn(sessions); http.on("/reports", 204, "")
        val c = controller(); c.report(GalleryToy(idOf(1), OTHER, "x", "", ""), "spam")
        assertEquals(R.string.community_msg_reported, c.message!!.res)
        assertNull(owners.record); assertTrue(http.requests.none { it.url.contains("/owner/register") })
    }

    @Test fun restoringMovesYourSharesToThisPhone() {
        signedIn(sessions); http.on("/v1/owner/claim", 200, uuidJson(OWNER)); http.on("/v1/toys?", 200, "[]")
        http.on("/v1/profile", 200, """{"username":"Hari_7"}""")
        val c = controller(); var done = 0
        c.restore("abcd-efgh-jklm-npqr-stuv-wxyz") { done++ }
        assertEquals(1, done); assertEquals(R.string.community_msg_restored, c.message!!.res)
        assertEquals(OwnerRecord(CODE, OWNER), owners.record); assertEquals(OWNER, c.ownerId); assertEquals(CODE, c.recoveryCode); assertEquals("Hari_7", c.username)
        assertEquals("""{"code":"$CODE"}""", http.requests.first { it.url.contains("/owner/claim") }.body)
    }

    @Test fun aBadCodeChangesNothing() {
        signedIn(sessions); owners.record = OwnerRecord("KEEPKEEPKEEPKEEPKEEPKEEP", OWNER)
        val c = controller()
        c.restore("not a code"); assertEquals(R.string.community_err_code_shape, c.message!!.res); assertTrue(http.requests.isEmpty())
        http.on("/v1/owner/claim", 400, """{"code":"bad_code"}""")
        c.restore(RecoveryCode.display(CODE)); assertEquals(R.string.community_err_bad_code, c.message!!.res)
        http.on("/v1/owner/claim", 429, """{"code":"too_soon"}""")
        c.restore(CODE); assertEquals(R.string.community_err_too_soon, c.message!!.res)
        assertEquals("what the phone had is untouched", OwnerRecord("KEEPKEEPKEEPKEEPKEEPKEEP", OWNER), owners.record)
    }

    @Test fun aMissingOrDifferentLinkDoesNotDiscardOrReassignTheCode() {
        signedIn(sessions)
        for (reply in listOf("null", uuidJson(OTHER))) {
            owners.record = OwnerRecord(CODE, OWNER)
            http.on("/v1/owner", 200, reply)
            val c = controller(); c.refreshAccount()
            assertEquals(OwnerRecord(CODE, null, requiresRestore = true), owners.record)
            assertNull(c.ownerId); assertEquals(CODE, c.recoveryCode)
            c.shareToy("Rain", SAMPLE_TOY, LOCAL_ID)
            assertEquals(R.string.community_owner_restore_required, c.message?.res)
            assertTrue(http.requests.none { it.body.orEmpty().contains(CODE) || it.url.endsWith("/v1/toys") })
        }
    }

    @Test fun offlineDoesNotMakeThePhoneForgetItsOwner() {
        signedIn(sessions); owners.record = OwnerRecord(CODE, OWNER); http.offline = true
        val c = controller(); c.refreshAccount()
        assertEquals(OwnerRecord(CODE, OWNER), owners.record); assertEquals(OWNER, c.ownerId)
    }

    @Test fun yoursMeansTheOwnerMatches() {
        owners.record = OwnerRecord(CODE, OWNER)
        val c = controller()
        assertEquals(OWNER, c.ownerId)
        owners.record = null
        assertNull("a phone with no code has no owner", controller().ownerId)
    }
}
