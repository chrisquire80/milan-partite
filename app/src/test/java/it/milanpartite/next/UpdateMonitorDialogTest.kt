package it.milanpartite.next

import android.content.Context
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class UpdateMonitorDialogTest {
    private val context:Context get()=RuntimeEnvironment.getApplication()
    private val prefs get()=context.getSharedPreferences("milan_update_state",Context.MODE_PRIVATE)
    @Before fun reset(){prefs.edit().clear().commit()}
    @After fun clear(){prefs.edit().clear().commit()}
    private fun update(code:Long):AppUpdate {
        val minor=(code-20000)/100;val patch=(code-20000)%100;val version="2.$minor.$patch"
        val suffix=if(BuildConfig.APPLICATION_ID.endsWith(".test"))"-test" else ""
        val prefix="https://github.com/chrisquire80/milan-partite/releases/download/android-v$version$suffix/"
        return AppUpdate(version,code,prefix+"milan-partite-$version$suffix.apk","a".repeat(64),100,prefix+"SHA256SUMS.txt","b".repeat(64),96,"Novità")
    }
    private fun confirmed(u:AppUpdate){
        val now=System.currentTimeMillis()
        prefs.edit().putString("available",u.json().toString()).putLong("last_success",now).putLong("last_attempt",now-1)
            .putInt("checked_build",BuildConfig.VERSION_CODE).putBoolean("check_invalid",false).commit()
    }
    @Test fun skipAndLaterPersistWhileManualEntryStaysAvailable(){
        val u=update(BuildConfig.VERSION_CODE.toLong()+1);confirmed(u)
        assertTrue(UpdateMonitor.allowsAutomatic(context,u))
        UpdateMonitor.skip(context,u)
        assertFalse(UpdateMonitor.allowsAutomatic(context,u));assertEquals(u.identity,UpdateMonitor.cached(context)?.identity)
        val newer=update(u.code+1);confirmed(newer)
        assertTrue(UpdateMonitor.allowsAutomatic(context,newer))
        UpdateMonitor.later(context,newer)
        assertFalse(UpdateMonitor.allowsAutomatic(context,newer));assertEquals(newer.identity,UpdateMonitor.cached(context)?.identity)
        prefs.edit().putLong("snoozed_until",System.currentTimeMillis()-1).commit()
        assertTrue(UpdateMonitor.allowsAutomatic(context,newer))
    }
    @Test fun outdatedCandidateAndCorruptCacheDoNotOffer(){
        val u=update(BuildConfig.VERSION_CODE.toLong()+1);confirmed(u)
        val newer=update(u.code+1);confirmed(newer)
        assertFalse(UpdateMonitor.allowsAutomatic(context,u));assertFalse(UpdateMonitor.confirmed(context,u))
        prefs.edit().putString("available","corrupt").commit()
        assertFalse(UpdateMonitor.fresh(context));assertNull(UpdateMonitor.cached(context))
    }
    @Test fun failedOrInFlightCheckCannotTriggerPrompt(){
        val u=update(BuildConfig.VERSION_CODE.toLong()+1);confirmed(u)
        prefs.edit().putBoolean("check_invalid",true).commit()
        assertFalse(UpdateMonitor.allowsAutomatic(context,u));assertFalse(UpdateMonitor.confirmed(context,u));assertNull(UpdateMonitor.cached(context))
    }
    @Test fun failedFinalRecheckInvalidatesOnlyTheSameCachedOffer(){
        val u=update(BuildConfig.VERSION_CODE.toLong()+1);confirmed(u)
        UpdateMonitor.invalidateCandidate(context,u)
        assertFalse(UpdateMonitor.fresh(context));assertNull(UpdateMonitor.cached(context))
        val newer=update(u.code+1);confirmed(newer)
        UpdateMonitor.invalidateCandidate(context,u)
        assertEquals(newer.identity,UpdateMonitor.cached(context)?.identity)
    }
}