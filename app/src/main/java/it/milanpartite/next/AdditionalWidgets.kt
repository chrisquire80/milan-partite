package it.milanpartite.next

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews

/** Separate picker entries, with the original panorama provider kept unchanged. */
class SquareMatchWidget:AppWidgetProvider(){
    override fun onUpdate(c:Context,manager:AppWidgetManager,ids:IntArray){MatchWidget.refresh(c);WidgetRefreshWorker.request(c)}
    override fun onAppWidgetOptionsChanged(c:Context,manager:AppWidgetManager,appWidgetId:Int,newOptions:Bundle){MatchWidget.refresh(c)}
}
class CalendarMatchWidget:AppWidgetProvider(){
    override fun onUpdate(c:Context,manager:AppWidgetManager,ids:IntArray){MatchWidget.refresh(c);WidgetRefreshWorker.request(c)}
    override fun onAppWidgetOptionsChanged(c:Context,manager:AppWidgetManager,appWidgetId:Int,newOptions:Bundle){MatchWidget.refresh(c)}
}

private data class CalendarRow(val root:Int,val homeLogo:Int,val homeFallback:Int,val homeName:Int,val awayLogo:Int,val awayFallback:Int,val awayName:Int,val date:Int)
private val calendarRows=listOf(
    CalendarRow(R.id.calendar_row_1,R.id.calendar_home_logo_1,R.id.calendar_home_fallback_1,R.id.calendar_home_name_1,R.id.calendar_away_logo_1,R.id.calendar_away_fallback_1,R.id.calendar_away_name_1,R.id.calendar_date_1),
    CalendarRow(R.id.calendar_row_2,R.id.calendar_home_logo_2,R.id.calendar_home_fallback_2,R.id.calendar_home_name_2,R.id.calendar_away_logo_2,R.id.calendar_away_fallback_2,R.id.calendar_away_name_2,R.id.calendar_date_2),
    CalendarRow(R.id.calendar_row_3,R.id.calendar_home_logo_3,R.id.calendar_home_fallback_3,R.id.calendar_home_name_3,R.id.calendar_away_logo_3,R.id.calendar_away_fallback_3,R.id.calendar_away_name_3,R.id.calendar_date_3)
)

internal fun calendarWidgetViews(c:Context,snapshot:Snapshot,fixtures:List<Match>,now:Long,refresh:PendingIntent):RemoteViews{
    val v=RemoteViews(c.packageName,R.layout.match_widget_calendar)
    v.setTextViewText(R.id.calendar_observed,(if(snapshot.stale)"Dati non aggiornati · " else "")+widgetLastUpdateLabel(snapshot.updated,now))
    v.setViewVisibility(R.id.calendar_empty,if(fixtures.isEmpty())View.VISIBLE else View.GONE)
    for((i,row) in calendarRows.withIndex()){
        val m=fixtures.getOrNull(i)
        v.setViewVisibility(row.root,if(m==null)View.GONE else View.VISIBLE)
        if(m==null)continue
        MatchWidget.badge(v,m.home,MatchWidget.crestId(m.home,m.homeLogoId),row.homeLogo,row.homeFallback,row.homeName)
        MatchWidget.badge(v,m.away,MatchWidget.crestId(m.away,m.awayLogoId),row.awayLogo,row.awayFallback,row.awayName)
        v.setTextViewText(row.date,formatDate(m.kickoff))
        v.setOnClickPendingIntent(row.root,Notifications.open(c,m))
    }
    v.setOnClickPendingIntent(R.id.calendar_root,Notifications.open(c))
    v.setOnClickPendingIntent(R.id.calendar_refresh,refresh)
    return v
}

/** Use existing official marks only; leave native large icon absent if either is uncached. */
internal fun liveCrestPair(m:Match):Bitmap?{
    val h=TeamCrests.cached(MatchWidget.crestId(m.home,m.homeLogoId))?:return null
    val a=TeamCrests.cached(MatchWidget.crestId(m.away,m.awayLogoId))?:return null
    val output=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(output);val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    for((i,b) in listOf(h,a).withIndex()){
        val scale=56f/maxOf(b.width,b.height)
        val w=b.width*scale;val height=b.height*scale
        val x=if(i==0)32f else 96f
        canvas.drawBitmap(b,null,RectF(x-w/2,64-height/2,x+w/2,64+height/2),paint)
    }
    return output
}
