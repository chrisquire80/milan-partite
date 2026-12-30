package it.milanpartite.next

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UpdateDialogPolicyTest {
    private val digest="a".repeat(64)
    private val apk="milan-partite-2.0.22-test.apk"
    private val prefix="https://github.com/chrisquire80/milan-partite/releases/download/android-v2.0.22-test/"
    private fun release(sidecar:Boolean=true, notes:String="Release notes"):JSONArray {
        fun asset(name:String,size:Long,hash:String)=JSONObject().put("name",name).put("browser_download_url",prefix+name).put("digest","sha256:$hash").put("size",size)
        val assets=JSONArray().put(asset(apk,100,digest))
        if(sidecar) assets.put(asset("SHA256SUMS.txt",96,"b".repeat(64)))
        return JSONArray().put(JSONObject().put("tag_name","android-v2.0.22-test").put("prerelease",true).put("body",notes).put("assets",assets))
    }
    @Test fun missingOfficialSidecarIsRejected(){assertNull(UpdateCatalog.newest(release(false),20021,true))}
    @Test fun matchingTestReleaseAccepted(){assertEquals("2.0.22",UpdateCatalog.newest(release(),20021,true)?.version)}
    @Test fun releaseNotesAreBoundedPlainText(){
        val u=UpdateCatalog.newest(release(notes="A\u0000B\u202eC\n"+"x".repeat(9000)),20021,true)!!
        assertTrue(u.notes.startsWith("ABC\n"));assertTrue(u.notes.length<=6000)
        assertEquals("2.0.22-test",u.displayVersion)
        assertEquals("${prefix}SHA256SUMS.txt",u.sidecarUrl)
    }
    @Test fun sidecarRequiresExactHashAndFilename(){
        assertTrue(validUpdateSidecar("$digest  $apk\n",digest,apk))
        assertFalse(validUpdateSidecar("$digest  unrelated.apk\n",digest,apk))
        assertFalse(validUpdateSidecar("${"b".repeat(64)}  $apk\n",digest,apk))
        assertFalse(validUpdateSidecar("$digest  $apk\n$digest  $apk\n",digest,apk))
        assertFalse(validUpdateSidecar("$digest  ../$apk\n",digest,apk))
    }
    @Test fun freshestEligibleReleaseCodeIsKnownEvenIfMetadataInvalid(){
        assertEquals(20022L,UpdateCatalog.latestEligibleCode(release(false),20021,true))
    }
    @Test fun onlyFreshCheckCanBeUsed(){
        val t=1_000_000L
        assertTrue(freshUpdateCheck(t+1,t,t-1,20021,20021))
        assertFalse(freshUpdateCheck(t+1,t,t+1,20021,20021))
        assertFalse(freshUpdateCheck(t-1,t,t-1,20021,20021))
        assertFalse(freshUpdateCheck(t+UPDATE_FRESH_MS,t,t-1,20021,20021))
        assertFalse(freshUpdateCheck(t+1,t,t-1,20020,20021))
    }
    @Test fun skipAndSnoozeApplyOnlyToExactCodeAndManualBypasses(){
        val t=1000L
        val skipped=UpdateDismissals(skippedCode=20022)
        assertFalse(skipped.allows(20022,t,false));assertTrue(skipped.allows(20022,t,true));assertTrue(skipped.allows(20023,t,false))
        val later=UpdateDismissals(snoozedCode=20022,snoozedUntil=t+UPDATE_SNOOZE_MS)
        assertFalse(later.allows(20022,t,false));assertTrue(later.allows(20022,t,true));assertTrue(later.allows(20023,t,false));assertTrue(later.allows(20022,t+UPDATE_SNOOZE_MS,false))
    }
    @Test fun backgroundActiveWorkflowAndRepeatedForegroundNeverAutoOffer(){
        assertTrue(autoOfferUpdate(true,true,true,true,false))
        assertFalse(autoOfferUpdate(false,true,true,true,false))
        assertFalse(autoOfferUpdate(true,false,true,true,false))
        assertFalse(autoOfferUpdate(true,true,false,true,false))
        assertFalse(autoOfferUpdate(true,true,true,false,false))
        assertFalse(autoOfferUpdate(true,true,true,true,true))
    }
    @Test fun transferStagesPreventInstallUntilVerifiedAndIgnoreLateEvents(){
        val first=UpdateTransfer().start("a")
        assertFalse(first.canInstall("a"));assertEquals(first,first.start("b"))
        val halfway=first.advance(first.generation,38)
        assertEquals(38,halfway.progress);assertFalse(halfway.canInstall("a"))
        val cancelled=halfway.cancel();val second=cancelled.start("b")
        assertEquals(second,second.ready(first.generation))
        val ready=second.ready(second.generation);assertFalse(ready.canInstall("a"));assertTrue(ready.canInstall("b"));assertEquals(100,ready.progress)
        val installing=ready.installing();assertFalse(installing.canInstall("b"));assertEquals(installing,installing.start("c"))
        assertTrue(installing.returnToReady().canInstall("b"))
    }
    @Test fun errorsAndRetryDoNotProduceSuccess(){
        val first=UpdateTransfer().start("a");val error=first.fail(first.generation,"Errore")
        assertEquals(UpdateTransferStage.ERROR,error.stage);assertFalse(error.canInstall("a"))
        val retry=error.start("a");assertNotEquals(first.generation,retry.generation);assertEquals(retry,retry.advance(first.generation,80))
    }
    @Test fun installAuthorizationExpiresAndIsSingleUse(){
        val stamp=UpdateFileStamp(100,123,"inode-1")
        val auth=InstallAuthorization("a",stamp,1000L)
        assertFalse(auth.consume("b",stamp,1001L,true));assertFalse(auth.consume("a",stamp,1001L,true))
        assertFalse(InstallAuthorization("a",stamp,1000L).consume("a",stamp,1001L,false))
        assertFalse(InstallAuthorization("a",stamp,1000L).consume("a",stamp,17000L,true))
        assertFalse(InstallAuthorization("a",stamp,1000L).consume("a",stamp.copy(bytes=101),1001L,true))
        val fresh=InstallAuthorization("a",stamp,1000L)
        assertTrue(fresh.consume("a",stamp,1001L,true));assertFalse(fresh.consume("a",stamp,1002L,true))
    }
    @Test fun nullNotesAreNotInvented(){
        val rows=release();rows.getJSONObject(0).put("body",JSONObject.NULL)
        assertEquals("",UpdateCatalog.newest(rows,20021,true)!!.notes)
    }
    @Test fun cacheReconstructsOnlyExactReleaseMetadata(){
        val u=UpdateCatalog.newest(release(),20021,true)!!
        assertEquals(u.identity,UpdateCatalog.fromCache(u.json(),20021,true)?.identity)
        assertNull(UpdateCatalog.fromCache(u.json().put("code",20023),20021,true))
        assertNull(UpdateCatalog.fromCache(u.json().put("sidecar_url","https://other.invalid/checksum"),20021,true))
        assertNull(UpdateCatalog.fromCache(u.json(),20021,false))
        assertNull(UpdateCatalog.fromCache(u.json(),20022,true))
    }
}