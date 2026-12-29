package it.milanpartite.next

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class WidgetRenderTest {
    private val context:Context get()=RuntimeEnvironment.getApplication()
    private val now=1_800_000_000_000L
    private val live=Match("live","Serie A",now-3600000,"AC Milan","Inter",2,1,"2H",67)
    private fun refresh()=PendingIntent.getBroadcast(context,45,Intent(context,WidgetRefreshReceiver::class.java),PendingIntent.FLAG_IMMUTABLE)
    @Test fun allScoreLayoutsHideScoresInNoSpoilerAndDoNotShowStaleProgress(){
        for((square,compact) in listOf(false to false,true to false,false to true)){
            fun render(s:Snapshot,hidden:Boolean)=matchWidgetViews(context,s,live,now,hidden,square,compact,refresh()).apply(context,FrameLayout(context))
            val fresh=render(Snapshot(listOf(live),now),false)
            assertEquals("2 – 1",fresh.findViewById<TextView>(R.id.widget_score).text.toString())
            if(square){
                assertEquals(View.GONE,fresh.findViewById<TextView>(R.id.widget_score).visibility)
                assertEquals("2",fresh.findViewById<TextView>(R.id.square_home_score).text.toString())
                assertEquals("1",fresh.findViewById<TextView>(R.id.square_away_score).text.toString())
            }
            if(!compact)assertEquals(67,fresh.findViewById<ProgressBar>(R.id.widget_progress).progress)
            val hidden=render(Snapshot(listOf(live),now),true)
            assertEquals("•• – ••",hidden.findViewById<TextView>(R.id.widget_score).text.toString())
            if(square){
                assertEquals("••",hidden.findViewById<TextView>(R.id.square_home_score).text.toString())
                assertEquals("••",hidden.findViewById<TextView>(R.id.square_away_score).text.toString())
            }
            assertEquals("NO SPOILER",hidden.findViewById<TextView>(R.id.widget_status).text.toString())
            if(!compact)assertEquals(View.GONE,hidden.findViewById<ProgressBar>(R.id.widget_progress).visibility)
            val stale=render(Snapshot(listOf(live),now-600000),false)
            assertTrue(stale.findViewById<TextView>(R.id.widget_status).text.toString().startsWith("ULT"))
            if(!compact)assertEquals(View.GONE,stale.findViewById<ProgressBar>(R.id.widget_progress).visibility)
        }
    }
    @Test fun calendarRendersThreeRowsOrFewerAndUsesDistinctDeepLinks(){
        val a=live.copy(id="a",kickoff=now+7200000,status="NS",homeGoals=null,awayGoals=null)
        val b=a.copy(id="b",kickoff=now+86400000,away="Roma")
        val c=b.copy(id="c",kickoff=now+172800000,away="Napoli")
        val all=listOf(a,b,c)
        val view=calendarWidgetViews(context,Snapshot(all,now),all,now,refresh()).apply(context,FrameLayout(context))
        assertEquals(View.VISIBLE,view.findViewById<View>(R.id.calendar_row_3).visibility)
        assertEquals("Roma",view.findViewById<TextView>(R.id.calendar_away_name_2).text.toString())
        assertEquals(View.GONE,view.findViewById<View>(R.id.calendar_empty).visibility)
        val small=calendarWidgetViews(context,Snapshot(listOf(a),now),listOf(a),now,refresh()).apply(context,FrameLayout(context))
        assertEquals(View.GONE,small.findViewById<View>(R.id.calendar_row_2).visibility)
        val empty=calendarWidgetViews(context,Snapshot(),emptyList(),now,refresh()).apply(context,FrameLayout(context))
        assertEquals(View.VISIBLE,empty.findViewById<View>(R.id.calendar_empty).visibility)
        val first=Notifications.open(context,a);val second=Notifications.open(context,b)
        assertNotEquals(first,second)
        assertEquals("match:a",shadowOf(first).savedIntent.getStringExtra("milan_target"))
        assertEquals("match:b",shadowOf(second).savedIntent.getStringExtra("milan_target"))
    }
}
