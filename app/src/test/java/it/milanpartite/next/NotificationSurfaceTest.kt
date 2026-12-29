package it.milanpartite.next
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class NotificationSurfaceTest {
    private val context:Context get()=RuntimeEnvironment.getApplication()
    private val manager get()=context.getSystemService(NotificationManager::class.java)
    private fun fixture():Snapshot{
        val now=System.currentTimeMillis()
        return Snapshot(listOf(Match("test","Serie A",now-1000,"AC Milan","Como",2,1,"2H",73)),now)
    }
    @Test fun androidBuilderPrivacyFallbackAndUnpin(){
        val store=Store(context);Notifications.channels(context)
        val snapshot=fixture()
        val privateNote=Notifications.ongoing(context,snapshot)
        assertEquals(Notification.VISIBILITY_PRIVATE,privateNote.visibility)
        assertEquals("Diretta in corso",privateNote.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertFalse(privateNote.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("73"))
        assertEquals("Milan Partite",privateNote.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertNotNull(privateNote.deleteIntent)
        assertEquals("Rimuovi diretta",privateNote.actions[0].title.toString())
        store.lockScreenScore=true
        val publicNote=Notifications.ongoing(context,snapshot)
        assertEquals(Notification.VISIBILITY_PUBLIC,publicNote.visibility)
        assertTrue(publicNote.extras.getCharSequence(Notification.EXTRA_TITLE).toString().contains("2 – 1"))
        store.noSpoiler=true
        val hidden=Notifications.ongoing(context,snapshot)
        assertEquals(Notification.VISIBILITY_SECRET,hidden.visibility)
        assertFalse(hidden.extras.getCharSequence(Notification.EXTRA_TITLE).toString().contains("2 – 1"))
    }
    @Test fun goalChannelsAndRevocation(){
        val store=Store(context);Notifications.channels(context);store.lockScreenScore=true
        val m=fixture().active!!
        Notifications.event(context,m,Change.GOAL)
        val goal=manager.activeNotifications.single().notification
        assertEquals("goal_popup",goal.channelId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH,manager.getNotificationChannel("goal_popup").importance)
        assertEquals(Notification.VISIBILITY_PUBLIC,goal.visibility)
        store.lockScreenScore=false
        assertTrue(manager.activeNotifications.isEmpty())
        store.floatingGoals=false
        Notifications.event(context,m,Change.GOAL)
        assertEquals("goal_normal",manager.activeNotifications.single().notification.channelId)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT,manager.getNotificationChannel("goal_normal").importance)
        store.noSpoiler=true
        Notifications.event(context,m,Change.GOAL)
        assertTrue(manager.activeNotifications.isEmpty())
    }
}
